"""LLM 改写模块：选题 → 并发改写 → 敏感词过滤 → 组装稿件（LLD 5.3 / 7.2 / 7.3 / 7.4）。

流程：
1. 从 SQLite material 表查询当日 pending 素材
2. 按热度（LLD 7.2）排序选 5-6 条
3. 并发改写（asyncio.gather），单条调用通义千问 API
4. 敏感词双层过滤（生成前 prompt 约束 + 生成后扫描，LLD 7.3）
5. 组装稿件（开场白 + 改写正文 + 结尾）
6. 存入 script 表
"""
import asyncio
import json
import re
import time
from collections import defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path

from openai import AsyncOpenAI
from loguru import logger
from tenacity import (
    retry,
    stop_after_attempt,
    wait_exponential,
    retry_if_exception_type,
)
from sqlalchemy import func, select, update

from app.workflow.text_clean import strip_markdown_residue
from app.config import get_settings
from app.core.ai_budget import check_budget, record_call
from app.database import AsyncSessionLocal
from app.models import Material, Script
from app.models.material import MaterialStatus
from app.models.script import ScriptStatus
from app.workflow.duration import resolve_channel_min_duration_sec
from app.workflow.llm import sensitive_filter
from app.workflow.llm.heat_score import heat_score
settings = get_settings()

# Prompt 模板与敏感词表路径（与模块同级目录）
PROMPT_TEMPLATE_PATH = Path(__file__).parent / "prompts" / "rewrite.txt"
SENSITIVE_WORDS_PATH = Path(__file__).parent / "sensitive_words.txt"
PROMPTS_DIR = Path(__file__).parent / "prompts"

# 素材未标注来源时的兜底课程名（多处共用，避免重复字面量）
_UNNAMED_COURSE = "未命名课程"

# 课程频道默认提示词文件名（业务范围扩展 T5：channel_type=course 且频道未显式覆盖时使用）
_COURSE_REWRITE_TEMPLATE = "rewrite_course.txt"
_COURSE_INTRO_FILE = "course_intro.txt"
_COURSE_OUTRO_FILE = "course_outro.txt"
# 课程/资料类频道类型集合（与 models/channel.py channel_type 取值保持一致）
_COURSE_CHANNEL_TYPES = frozenset({"course"})
# 有声读物单本讲书频道类型（T00914：用于注入书籍解读专项约束 + 书源隔离）
_AUDIOBOOK_CHANNEL_TYPES = frozenset({"audiobook"})

# 书籍解读专项约束（T00914 质量改善 B5/B6/C8/C9）：
# 注入每个 audiobook 段改写 prompt，规避反复出现的书外素材嫁接与新闻播报套话串味
_AUDIOBOOK_QUALITY_RULE = (
    "【书籍解读专项要求】1. 内容必须严格源自当前书籍章节素材，禁止引用或嫁接书外作品、"
    "新闻事件、产业动态、娱乐节目讯息。2. 禁止使用“视线转向产业资本动向”“从开发商动态来看”"
    "“另一款大作”“硬件之外软件也有看点”“顺带提一下一款新作”等新闻播报拼接套话。"
    "3. 若需提及作者、书名、出版信息，只能依据所选素材原文，不得臆造或张冠李戴；"
    "年份、日期、地点、人名等事实要素同样必须与素材原文保持一致，"
    "严禁改写或杜撰（如素材原文写“二〇一四年十一月”不得写成“二〇一七年”）。"
    "4. 段与段按书籍章节内在逻辑自然过渡，保持连贯，不打断、不跳章拼贴。"
    "5. 视角必须统一：若素材为作者第一人称自述，改写时一律转述为“作者回忆道”“作者写道”"
    "“作者提起”，禁止在解述中直接以“我”的口吻叙述，避免听众分不清讲述者是谁。"
    "6. 段首钩子句式必须多样化：不得用“你有没有想过”“你是否想过”这类套问开场，"
    "应从素材中的具体场景、悬念或反常识事实切入；抛出问题后须用一句点明本段讲到书中哪个部分，"
    "不得只抛问题不承上。"
    "7. 严禁未兑现的内容预告：不得写“待会再说”“后面会讲”“稍后再说”之类延后承诺，"
    "预告展开的例子必须在同一段内兑现，无把握兑现就不预告。"
)

# 复检残留的书外套话衔接短语 → 中性承接（T00914 复检发现 prompt 约束无法 100% 杜绝
# 这类新闻播报句式，故在改写结果落库前做程序化兜底清洗；值为空串表示直接删除该片段）
_BRIDGE_REPL = "回到书中，"
_AUDIOBOOK_BRIDGE_CLEANUP = {
    "视线转向产业资本动向": "",
    "从开发商动态来看": _BRIDGE_REPL,
    "从开发商": "",
    "从另一个平台来看，": _BRIDGE_REPL,
    "从另一个平台来看": _BRIDGE_REPL,
    "换个赛道来看": _BRIDGE_REPL,
    "换个赛道。": _BRIDGE_REPL,
    "换个赛道": _BRIDGE_REPL,
    "再来看一条订阅服务变化": "",
    "把镜头转向另一款大作": "",
    "另一款大作": "",
    "硬件之外，软件也有看点": "",
    "顺带提一下这种新作": "",
    # T01009 实测串味残留（style_hint 曾误注入游戏词库所致，兜底清洗防复发）：
    # “来看今天游戏圈的一条重磅消息”整体删除——删除后紧跟的“，”由下方标点规整收口，
    # 但其后对游戏的评述句无法短语级修复，根治依赖 style_hint 隔离后重跑
    "来看今天游戏圈的一条重磅消息": "",
    "把镜头切到下一条游戏资讯": "",
    "把视线转向另一个平台": _BRIDGE_REPL,
    # 游戏受众称呼 → 中性听众称呼；“3A大作”类比句保留句构、仅替换喻体
    "各位游戏爱好者": "各位听众",
    "主机玩家": "各位听众",
    "3A大作": "经典之作",
}


# 未兑现预告短语：稿件里“待会再说”多数源自原书文本被截断选材——原书承诺后文展开，
# 对应部分却没进素材，承诺就成了对听众的空头支票。清洗层无法判断是否兑现，
# 唯一安全策略是整句删除：少一句预告叙事更顺，留一个坑则破坏信任（T01010 兜底）
_PROMISE_PAT = re.compile(r"待会儿?再说|后面再[说讲]|后面会讲|稍后再说")


# 按段位置追加的专项条款（T01010 对标得到听书稿：开篇导论 + 收尾总结）。
# 为什么不能并入 _AUDIOBOOK_QUALITY_RULE：各段并发独立改写，单段 LLM 看不到其他段，
# 无法自行判断“我是全篇第几段”；style_seq 取自 selected 索引（并发下稳定，与
# style_hint 轮换同源），由 _rewrite_one_with_limit 逐段追加
def _append_audiobook_position_rule(rule: str | None, style_seq: int, total: int) -> str | None:
    """按段在整期中的位置追加导论/收尾条款，仅 audiobook 的 quality_rule 会被传入。"""
    if not rule:
        return rule
    if style_seq <= 1:
        return rule + (
            " 10. 本段是本期节目正文开篇段：开头必须交代作者身份与本书性质，"
            "作者身份只能使用素材原文或系统注入的作者姓名中出现的线索，素材未提供的严禁编造；"
            "若素材为作者第一人称自述，须在段内向听众声明“文中‘我’即作者本人”，"
            "让听众明白后续第一人称故事都是作者亲历。"
        )
    if style_seq >= total:
        return rule + (
            " 10. 本段是本期节目正文收尾段：结尾必须用三到五句收束本讲覆盖的内容，"
            "把本段故事接回书籍主线，并以一句连接听众生活的话收束，"
            "不得在故事中途戛然而止，也不要写“感谢收听”式告别语（结尾由系统统一播出）。"
        )
    return rule


# ===== 课程(course)频道内容连贯性（T05753） =====
# 课程是“体系化知识”，资讯流不是课程知识源。T05753 实测：course 频道
# “AI 通识课堂”180 条待选素材全部为 rss 新闻（竹节虫、北汽新车、V2EX 求推荐…），
# 按 outline 取前 10 条直接拼成一期“课程”——素材源错配是内容混乱的首要根因。
# 故课程频道只接受带完整正文的课程文档类素材；全为 rss 时快速失败并给出
# 可执行提示，避免继续把新闻拼成课程。
_COURSE_DOC_SOURCE_TYPES = frozenset({"list", "cos", "api", "qrcode", "manual"})

# 新闻播报腔与跨节空指代：LLM 在课程稿里仍可能残留，作为确定性审计的检出项
_COURSE_NEWS_TONE_PAT = re.compile(
    r"据悉|记者|本报讯|通讯员|本文|这篇文章|专访|报道称|记者从"
)
_COURSE_DANGLING_PAT = re.compile(
    r"上(?:一)?节(?:我们)?(?:讲过|讲到|说过|提过)|"
    r"下(?:一)?节(?:我们)?(?:再讲|再说|会讲)|"
    r"待会儿?再说|后面会讲|稍后再说|下回分解"
)
_COURSE_NON_BODY_TITLES = frozenset({"开场白", "结尾"})


def _is_course_doc_source(material: dict) -> bool:
    """素材是否为课程文档类（上传/录入/对象存储/接口/二维码）。"""
    return str(material.get("source_type") or "").lower() in _COURSE_DOC_SOURCE_TYPES


def _filter_course_materials_by_source_type(materials: list[dict]) -> list[dict]:
    """课程素材源守卫：只保留课程文档，纯资讯流快速失败（不再拼新闻课）。"""
    docs = [m for m in materials if _is_course_doc_source(m)]
    if not docs:
        raise LLMError(
            "课程频道素材源不匹配：当前素材全部来自资讯 RSS，没有课程文档。"
            "课程稿需要体系化讲义/教材，请先上传课程文档（PDF/DOCX/EPUB）"
            "或在频道素材中录入课程正文后重试，不要把新闻条目直接拼成课程。",
            non_retryable=True,
        )
    dropped = len(materials) - len(docs)
    if dropped:
        logger.warning(
            "[课程素材] 剔除 {} 条非课程文档素材（仅保留 list/cos/api/qrcode/manual），"
            "素材池 {} → {} 条",
            dropped, len(materials), len(docs),
        )
    return docs


def _filter_course_document_sources(
    materials: list[dict], min_segments: int = 3
) -> list[dict]:
    """课程单文档隔离：同一期只讲一门课程/一份讲义，避免多份文档混讲。

    与 audiobook 书源隔离同构：以出现章节最多的 source 作为“当前课程”锚，
    剔除外课程素材；锚不唯一或剔除后不足 min_segments 时降级保留（不阻断）。
    """
    if not materials:
        return materials
    counts: dict[str, int] = {}
    for m in materials:
        src = m.get("source") or _UNNAMED_COURSE
        counts[src] = counts.get(src, 0) + 1
    if len(counts) <= 1:
        return materials
    top = sorted(counts.items(), key=lambda kv: kv[1], reverse=True)
    if len(top) > 1 and top[0][1] == top[1][1]:
        logger.warning("[课程隔离] 课程文档锚不唯一 {}，降级保留全部素材", dict(top[:2]))
        return materials
    anchor = top[0][0]
    filtered = [
        m for m in materials if (m.get("source") or _UNNAMED_COURSE) == anchor
    ]
    if len(filtered) < min_segments:
        logger.warning(
            "[课程隔离] 锚定《{}》后仅剩 {}/<{} 段，降级保留原始素材池",
            anchor, len(filtered), min_segments,
        )
        return materials
    dropped = sorted({
        m.get("source") or _UNNAMED_COURSE for m in materials
        if (m.get("source") or _UNNAMED_COURSE) != anchor
    })
    logger.warning(
        "[课程隔离] 剔除非本课程素材 {} 条（锚定《{}》，剩余 {} 条）: {}",
        len(materials) - len(filtered), anchor, len(filtered), dropped[:5],
    )
    return filtered


def _order_course_materials(materials: list[dict], strategy: str) -> list[dict]:
    """课程段序：outline/manual 已按章节/指定顺序；heat 按同源文档聚合后 id 升序。

    heat 直接按品类热度打散会造成“第一章→第三章→第二章”的跳章；先按 source
    首次出现顺序聚合，再按 id（入库=章节）排序，保证同一份讲义的章节连续。
    """
    if strategy in ("outline", "manual"):
        return materials
    source_order: list[str] = []
    for m in materials:
        src = m.get("source") or _UNNAMED_COURSE
        if src not in source_order:
            source_order.append(src)
    return sorted(
        materials,
        key=lambda m: (
            source_order.index(m.get("source") or _UNNAMED_COURSE),
            int(m.get("id") or 0),
        ),
    )


def _extract_course_enumerations(content: str) -> str:
    """抽取素材中带数量的列举/定义段落（如“流程包括五步：…”）。

    LLM 在字数压力下容易把“五步”压成“四步/两步”，也容易把“三查”
    写成“贷款审查、贷款检查”等错误术语。把素材原句直接注入段级质量
    规则，比抽象要求“保留数量”更能约束模型逐项保留。

    覆盖两类高频结构：
    - 数量 + 步/类/层/部分/环节/指标/要素/权利/防线/阶段/原则/措施；
    - “三查”等以数量词开头的固定术语（后接“是指/包括/分为/：”等定义）。
    最多取两段、每段 240 字，避免提示词膨胀。
    """
    if not content:
        return ""
    quantity_pat = re.compile(
        r"[一二三四五六七八九十两]+"
        r"(?:步|类|层|部分|个(?:核心)?(?:环节|指标)|查|要素|权利|防线|阶段|"
        r"原则|措施|手段|工具|类型|方式|渠道|项)"
    )
    definition_pat = re.compile(r"(?:是指|包括|分为|即|：|:)")
    matches: list[str] = []
    for para in re.split(r"\n\s*\n", content):
        text = para.strip()
        if not text or not quantity_pat.search(text):
            continue
        # 只收带定义/列表的段落，避免把“第一讲”“下一步”等普通叙述收进来
        if not (definition_pat.search(text) or "、" in text):
            continue
        matches.append(text[:240])
        if len(matches) >= 2:
            break
    return "\n".join(matches)


def _build_course_context_map(selected: list[dict], course_title: str) -> dict[int, dict]:
    """为每个选中素材生成本节课在全课中的位置上下文（供段级质量约束）。"""
    outline = "；".join(
        f"{i + 1}.{(m.get('title') or '').strip()[:40]}"
        for i, m in enumerate(selected)
    )
    total = len(selected)
    ctx_map: dict[int, dict] = {}
    for i, m in enumerate(selected):
        ctx_map[m["id"]] = {
            "course_title": course_title or "本节课程",
            "lesson_title": (m.get("title") or "").strip(),
            "lesson_index": i + 1,
            "lesson_total": total,
            "course_outline": outline,
            "prev_title": (selected[i - 1].get("title") or "").strip() if i > 0 else "",
            "next_title": (
                (selected[i + 1].get("title") or "").strip()
                if i + 1 < total else ""
            ),
            "is_first": i == 0,
            "is_last": i == total - 1,
            "enumeration": _extract_course_enumerations(m.get("content") or ""),
        }
    return ctx_map


def _build_course_quality_rule(ctx: dict | None) -> str | None:
    """课程段级质量约束：全课大纲 + 本节位置 + 讲解结构 + 禁新闻腔/空指代。"""
    if not ctx:
        return None
    rule = (
        "【课程讲解专项要求】"
        f"1. 本期课程《{ctx['course_title']}》；本节是第 {ctx['lesson_index']}/"
        f"{ctx['lesson_total']} 讲《{ctx['lesson_title']}》。"
        f"2. 全课大纲：{ctx['course_outline']}。本节只讲本节对应的知识点，"
        "不得提前展开后续节内容，也不得重复前面节已讲过的内容。"
        "3. 结构按“概念或问题引入→定义与原理→具体例子→本节小结”展开，"
        "小结用一两句话收束，让听众带走一个明确结论。"
        "4. 每个术语首次出现时先用一句话解释，面向零基础听众；"
        "抽象概念必须配一个生活化类比或例子。"
        "5. 统一讲师口吻，禁止新闻播报腔：不得出现“据悉、记者、报道、本报讯、"
        "通讯员、本文、这篇文章、专访”等词。"
        "6. 本节必须自洽：除第 8/9 条明确要求的单句承接、单句引出外，"
        "禁止“上节讲过、下节再讲、待会再说、后面会讲”等依赖其它段落展开的空指代；"
        "承上只用一句话概括，不重复其内容。"
        "7. 不得编造素材外的事实、数字、人名、年份；例子与数据必须能在本节素材中找到依据。"
    )
    if ctx["prev_title"]:
        rule += f" 8. 上一讲是《{ctx['prev_title']}》，开头用一句话承接，不重复其内容。"
    else:
        rule += " 8. 本节是课程开篇：开头用两三句话交代课程目标与学习路径。"
    if ctx["next_title"]:
        rule += f" 9. 下一讲是《{ctx['next_title']}》，结尾用一句话引出，不提前展开其内容。"
    else:
        rule += " 9. 本节是课程收尾：结尾用三到五句话总结全课要点，形成完整闭环。"
    rule += (
        " 10. 列举保真：素材明确给出“几步/几类/几层/几个指标”的，必须保留原数量与顺序，"
        "不得合并、省略或改写成更少的步骤；例如素材写“五步”，不得写成“四步”。"
        " 11. 并列项保真：不得把标题或素材中的修饰词自行提炼成新的并列指标、分类或结论；"
        "所有并列项必须是素材原文明确列出的。"
        " 12. 开场句式：禁止使用“大家有没有想过/你是否想过/你有没有想过”等套问句开头；"
        "每段开头用陈述句、具体业务场景或本讲核心问题直接切入，且不得连续两段使用相同开场句式。"
        " 14. 术语定义保真：素材中以“是指/包括/分为/即/：”给出的定义和列表必须原样保留，"
        "不得改词、换序、合并或省略；例如“三查”必须写成“贷前调查、贷时审查、贷后检查”。"
        " 15. 限定词保真：素材中的“按规定、通常、一般、可以、以……为准”等限定必须保留，"
        "不得改成“必须、全部、一定”等绝对化表述。"
    )
    if ctx.get("enumeration"):
        rule += (
            f" 13. 本节素材明确列举：『{ctx['enumeration']}』。"
            "正文必须逐项保留其中的名称与数量，不得合并、省略、改写成更少步骤，"
            "也不得用素材未出现的术语重新解释。"
        )
    return rule


_COURSE_AUDIT_PATTERNS = (
    (_COURSE_NEWS_TONE_PAT, "news_tone", "改为讲师口吻，删除新闻播报套话"),
    (_COURSE_DANGLING_PAT, "dangling_reference", "改为本节自洽表述，或补一句承接"),
)


def _audit_segment(seg: dict) -> tuple[list[dict], str, str]:
    """单段审计：返回模式命中问题、标题归一化键、段首钩子键。"""
    content = seg.get("content") or ""
    seq = seg.get("seq")
    issues: list[dict] = []
    for pat, issue_type, suggestion in _COURSE_AUDIT_PATTERNS:
        match = pat.search(content)
        if match:
            issues.append({
                "seq": seq,
                "issue_type": issue_type,
                "evidence": match.group(0),
                "suggestion": suggestion,
            })
    title_key = re.sub(r"\W+", "", seg.get("title") or "")
    hook = re.sub(r"^[^\w\u4e00-\u9fff]+", "", content)[:10]
    return issues, title_key, hook


def _collect_duplicate_issues(
    seq_map: dict[str, list], issue_type: str, suggestion: str
) -> list[dict]:
    """把「同一键出现多次」的段落收敛成一条重复类问题。"""
    return [
        {"seq": seqs[0], "issue_type": issue_type, "evidence": key, "suggestion": suggestion}
        for key, seqs in seq_map.items()
        if len(seqs) > 1
    ]


def _audit_course_script(segments: list[dict]) -> list[dict]:
    """课程稿确定性审计：新闻腔、跨节空指代、重复钩子、重复主题。

    只做零 LLM 成本的枚举检查，用于落库前告警；不阻断 TTS（与质量审核
    服务“只告警不回退”的 P1 定位一致）。
    """
    body = [
        s for s in segments
        if (s.get("title") or "") not in _COURSE_NON_BODY_TITLES
    ]
    issues: list[dict] = []
    title_seqs: dict[str, list] = {}
    hook_seqs: dict[str, list] = {}
    for seg in body:
        seg_issues, title_key, hook = _audit_segment(seg)
        issues.extend(seg_issues)
        if title_key:
            title_seqs.setdefault(title_key, []).append(seg.get("seq"))
        if hook:
            hook_seqs.setdefault(hook, []).append(seg.get("seq"))
    issues.extend(_collect_duplicate_issues(
        title_seqs, "duplicate_topic", "合并重复主题或改写本节标题"
    ))
    issues.extend(_collect_duplicate_issues(
        hook_seqs, "hook_repeat", "段首钩子句式多样化，避免多段同一起手"
    ))
    return issues


def _summarize_course_audit(issues: list[dict]) -> dict:
    """把审计问题按类型计数，便于日志与接口观测。"""
    by_type: dict[str, int] = {}
    for issue in issues:
        by_type[issue["issue_type"]] = by_type.get(issue["issue_type"], 0) + 1
    return {"issue_count": len(issues), "by_type": by_type, "issues": issues}


# 超长段拆分的绝对字数下限：短节目档 words_per_segment 较小（可低至 500 字左右），
# 仅按 1.5 倍相对阈值会把正常段落也拆碎；低于该绝对下限的一律视为正常篇幅
_AUDIOBOOK_SPLIT_MIN_CHARS = 800


def _greedy_pack_paragraphs(paras: list[str], threshold: int) -> list[str]:
    """贪心装箱自然段：单段尽量多装且不超阈值，返回装箱后的文本块。"""
    chunks: list[str] = []
    cur = ""
    for p in paras:
        cand = f"{cur}\n\n{p}" if cur else p
        if cur and len(cand) > threshold:
            chunks.append(cur)
            cur = p
        else:
            cur = cand
    if cur:
        chunks.append(cur)
    return chunks


def _split_overlong_audiobook_segments(
    segments: list[dict], words_per_segment: int
) -> list[dict]:
    """audiobook 超长段程序化拆分（T01010 对标得到听书稿·工程层兜底）。

    为什么不靠 prompt 约束：单段字数已由 _rewrite_one_with_limit 的字数重试兜底，
    但 LLM 在单次返回里把多个自然段连写成一个超长块（实测 seg6 1304 字含 3 个
    自然段）时重试无法消除——自然段边界本来就存在，只是没被拆开。

    为什么按 \\n\\n 自然段边界拆而非按字数硬切：自然段边界本身是语义停顿点，
    沿边界拆分无损且确定（拆出的每段可直接独立播报）；按字数硬切会在句中
    截断，TTS 拼接处断句突兀。清洗层已把 \\r\\n 归一、单换行合并，\\n\\n 边界可靠。

    拆分规则：
    - 阈值 = max(words_per_segment × 1.5, 绝对下限)：只拆明显超长的段，
      避免把贴合目标篇幅（约 words_per_segment）的正常段也拆碎、增加 TTS
      拼接次数与文稿页碎片感；
    - 贪心装箱自然段：单段尽量多装且不超阈值；单个自然段自身超阈值时
      无法无损拆分，保留原段仅告警；
    - 拆分后统一重排 seq：拆分会改变段数，seq 断层会让前端文稿页错乱。

    仅 audiobook 调用：新闻稿一段即一条消息，超长是选材问题而非格式问题，
    程序化拆分会破坏新闻段落完整性。
    """
    threshold = max(int(words_per_segment * 1.5), _AUDIOBOOK_SPLIT_MIN_CHARS)
    out: list[dict] = []
    for seg in segments:
        content = seg.get("content") or ""
        if len(content) <= threshold:
            out.append(seg)
            continue
        paras = [p.strip() for p in re.split(r"\n\s*\n", content) if p.strip()]
        chunks = _greedy_pack_paragraphs(paras, threshold)
        if len(chunks) <= 1:
            # 无自然段边界（一气呵成）或单自然段超长：无损拆分不可行，不硬切
            logger.warning(
                "[超长段拆分] seg{} {} 字超阈值 {} 但无自然段边界，保留原段",
                seg.get("seq"), len(content), threshold,
            )
            out.append(seg)
            continue
        logger.warning(
            "[超长段拆分] seg{} {} 字超阈值 {}，按自然段边界拆为 {} 段",
            seg.get("seq"), len(content), threshold, len(chunks),
        )
        out.extend(
            # title/material_id/cover_url 原样继承：拆分只改变播报节奏，
            # 不改变段落归属（素材溯源与文稿页封面保持一致）
            {**seg, "content": piece} for piece in chunks
        )
    if len(out) != len(segments):
        for i, s in enumerate(out, 1):
            s["seq"] = i
    return out


def _detect_repeated_audiobook_hooks(
    segments: list[dict], max_repeats: int = 2
) -> list[tuple[str, int]]:
    """检测段首钩子同型重复（T01010·纯函数，返回超阈值指纹列表供调用方告警）。

    为什么只检测不改稿：首句钩子往往与段内首个事件强关联，程序化替换会
    破坏叙事衔接；并发改写下单段 LLM 也看不到其他段的钩子，根治靠质量
    规则第 6 条（钩子多样化）+ 此处监控暴露 + 人工审核兜底。

    判定口径：取每段第一个分句（首个句读前）作“钩子指纹”，完全相同且
    出现次数超过 max_repeats 才报告。变体钩子（同型不同词）检不出，属
    监控定位用的宽松口径，宁可漏报不误报。长度 <4 的分句（“所以”“但是”
    类连接词）不作指纹，误报率高。
    """
    from collections import Counter

    fingerprints: list[str] = []
    for seg in segments:
        text = (seg.get("content") or "").strip()
        if not text:
            continue
        clause = re.split(r"[，。！？；、\n]", text, maxsplit=1)[0].strip()
        if len(clause) >= 4:
            fingerprints.append(clause)
    counts = Counter(fingerprints)
    return [(c, n) for c, n in counts.most_common() if n > max_repeats]


def _clean_audiobook_bridge_phrases(text: str) -> tuple[str, int]:
    """清洗 audiobook 段中残留的新闻播报式书外套话衔接短语与格式残留。

    返回 (清洗后文本, 命中短语数)。prompt 层面的《书籍解读专项要求》约束属于软约束，
    复检（T00914 §5.3）证实现有模型仍会偶发产出，故在改写结果落库前用该函数兜底，
    把“从开发商动态来看”“换个赛道”等一律换成中性的“回到书中”承接语或删除，
    以保证最终文稿衔接连贯、不串味新闻平台。纯文本无副作用，便于单测。

    T01009 补充格式规整（同样只对 audiobook 生效）：
    - 整行孤立标点（LLM 设问后残留的独立“。”行）直接删除
    - 段内单个换行是素材复制断行（如“英雄\\n被请到”），中文无空格习惯直接合并；
      连续两个换行是有意的自然段分隔，保留
    - 段首孤立标点（如“。在《我只知道人是什么》中”）剥离
    - 未兑现预告句（“待会再说/后面会讲”所在整句）直接删除
    """
    if not text:
        return text, 0
    hits = 0
    for phrase, repl in _AUDIOBOOK_BRIDGE_CLEANUP.items():
        if phrase in text:
            text = text.replace(phrase, repl)
            hits += 1
    # 未兑现预告句整句删除：按句末标点与换行切句（零宽切分保留分隔符），含预告短语的句子整句丢弃，须在换行规整前做，否则留下的双句号等残留由下方“连续标点收口”循环统一处理。
    parts = re.split(r"(?<=[。！？；\n])", text)
    kept = [p for p in parts if not _PROMISE_PAT.search(p)]
    if len(kept) != len(parts):
        hits += len(parts) - len(kept)
        text = "".join(kept)
    # 统一换行符为 \n（Windows 素材常带 \r\n，否则单换行合并后会残留 \r）
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    # 规整替换残留的连续标点：替换后可能出现三个连续逗号/句号
    # 单次 replace 对三连只收掉一对，故循环直到不再含连续标点
    while "，，" in text or "。。" in text:
        text = text.replace("，，", "，").replace("。。", "。")
    # 删除整行只有孤立标点的行（须在换行合并前做，否则标点会黏进下句）
    text = re.sub(r"(?m)^[ \t\u3000]*[。，、；：]+[ \t\u3000]*$\n?", "", text)
    # 合并段内单个换行（素材复制断行）；\n\n 自然段分隔保留
    text = re.sub(r"(?<!\n)\n(?!\n)", "", text)
    # 剥离每个自然段段首的孤立标点：覆盖两种残留形态——
    # 段首黏连（“。在《我只知道人是什么》中”）与 \n\n 后行首（“？\n\n。二〇一四年…”）；
    # 中文正文段首不会以句读标点开头，不会误伤正常内容
    text = re.sub(r"(?m)^[ \t\u3000]*[。，、；：,]+[ \t\u3000]*", "", text)
    return text, hits


def _clean_audiobook_segment_content(seg: dict, channel_type: str | None) -> dict:
    """改写段落库前兜底清洗，仅对 audiobook 频道执行。

    与 prompt 注入的软约束互补：模型仍偶发产出新闻播报式衔接触（T00914 复检验证），
    故在 append 进 segments 前统一调用它，把残留套话换成“回到书中”承接或删除，
    保证整稿衔接连贯。非 audiobook 频道不做任何改动，避免误伤正常新闻衔接。
    """
    if channel_type not in _AUDIOBOOK_CHANNEL_TYPES:
        return seg
    content, hits = _clean_audiobook_bridge_phrases(seg.get("content", ""))
    if hits:
        logger.info("书外套话衔接短语清洗 {} 处 material_id={}", hits, seg.get("material_id"))
        return {**seg, "content": content}
    return seg


async def _build_audiobook_quality_rule(channel_id: int | None, book_title: str) -> str:
    """动态构建 audiobook 书籍解读约束：在通用规则基础上注入唯一书名与真实作者。

    T00914 复检（§5.5）发现同一本书被轮次外写成「余华/昆德拉/余秋雨」交替错配，
    根因是系统未把唯一书名/作者事实注入 prompt，LLM 只能臆造。作者取自
    book_pool_item.author，运营未填写（author=None）时退化为仅书名锚定，并显式要求
    “作者未提供则不得编造”。任何 DB 读取失败都降级为通用规则，绝不阻断改写。
    """
    rule = _AUDIOBOOK_QUALITY_RULE
    if not book_title:
        return rule
    title_line = (
        f"8. 本书唯一书名是《{book_title}》，正文统一以“{book_title}”指代本书，"
        "严禁用“这本新作”“这部作品”“另一款大作”等泛指，也不许引用任何其他书名来指代本书。"
    )
    author = None
    if channel_id:
        try:
            from app.models import BookPoolItem
            from sqlalchemy import select
            async with AsyncSessionLocal() as session:
                author = (await session.execute(
                    select(BookPoolItem.author).where(
                        BookPoolItem.channel_id == channel_id,
                        BookPoolItem.title == book_title,
                    ).limit(1)
                )).scalar_one_or_none()
        except Exception as e:
            logger.warning("读取书籍作者失败，降级为仅书名约束: {}", e)
    if author:
        return rule + title_line + f" 9. 本书作者是“{author}”，凡需提及作者只能写“{author}”，严禁写成他人。"
    return rule + title_line + " 9. 若书籍素材未提供作者信息，则全文不要擅自编造作者姓名。"

# 提示词文件内容缓存（按 mtime 失效：提示词调优后无需重启服务即可下一轮生效）
_PROMPT_FILE_CACHE: dict[str, tuple[int, str]] = {}

# 频道级时长保底的安全范围（与 _get_target_duration_sec 的全局 clamp 保持一致，
# 防运营误配极端值导致字数反算失真；30 分钟=1800s 为上限）
_MIN_CHANNEL_DURATION = 180
_MAX_CHANNEL_DURATION = 1800


def _load_prompt_file(filename: str) -> str:
    """读取 prompts 目录下提示词文件内容（带 mtime 缓存）。

    文件名非法或文件缺失时抛 FileNotFoundError，由调用方兜底（降级默认模板）。
    以 mtime_ns 作为缓存键：运营/开发在同一进程内调整提示词后，下一轮改写
    自动读取新内容，不必重启服务；文件未变时仍只读一次盘。
    """
    path = PROMPTS_DIR / filename
    mtime_ns = path.stat().st_mtime_ns
    cached = _PROMPT_FILE_CACHE.get(filename)
    if cached is not None and cached[0] == mtime_ns:
        return cached[1]
    content = path.read_text(encoding="utf-8")
    _PROMPT_FILE_CACHE[filename] = (mtime_ns, content)
    return content


def _safe_load_prompt_file(filename: str, default: str | None = None) -> str | None:
    """读取提示词文件；缺失时返回 default 并告警（不抛异常，保证降级运行）。

    用于 course 频道无条件启用的默认模板/开场/结尾文案：prompts 目录漏发任一
    文件时，课程频道应降级为默认 rewrite.txt / 空文案，而非 500。
    """
    try:
        return _load_prompt_file(filename)
    except FileNotFoundError:
        logger.warning("提示词文件缺失，降级默认: {}", filename)
        return default


def _resolve_rewrite_template(template_value: str | None, channel_type: str | None) -> str | None:
    """将 rewrite_template 解析为实际模板文本（T5 接线 + 旧路径修复）。

    历史问题：频道列 rewrite_template 存的是文件名（如 "rewrite_course.txt"），
    但 _build_prompt 直接把它当作模板原文使用，含 .format() 会因缺少 {title}
    占位符抛错。此处统一解析：
    - template_value 为空：course 频道自动套用 rewrite_course.txt（缺失则降级 None，
      回退默认 rewrite.txt）；否则返回 None（_build_prompt 回退默认 rewrite.txt）
    - template_value 以 "file:" 显式前缀开头：解析为文件名（显式区分，消除歧义）
    - template_value 形如文件名（以 .txt 结尾且不含模板占位符 {）：向后兼容解析为文件内容
    - template_value 为原始模板文本（含 {title} 等占位符）：原样返回（向后兼容，
      支持频道直接存整段模板的极端用法）

    Args:
        template_value: 频道 rewrite_template 列值（可能为文件名或原文，或 None）
        channel_type: 频道类型（news/course/audiobook），用于 course 自动默认

    Returns:
        模板原文，或 None 表示使用默认 rewrite.txt
    """
    if not template_value:
        if channel_type in _COURSE_CHANNEL_TYPES:
            # 课程默认模板缺失时降级为 None（_build_prompt 回退默认 rewrite.txt），
            # 保证 prompts 目录漏发时课程频道仍可运行
            return _safe_load_prompt_file(_COURSE_REWRITE_TEMPLATE)
        return None
    # 显式前缀 file: 区分"文件名"与"原始模板文本"，消除启发式歧义
    if template_value.startswith("file:"):
        return _load_prompt_file(template_value[len("file:"):])
    # 向后兼容：历史数据可能直接存文件名（以 .txt 结尾且不含 { 占位符）
    if template_value.endswith(".txt") and "{" not in template_value:
        return _load_prompt_file(template_value)
    return template_value

# 模块加载时初始化敏感词自动机（避免每次改写重复加载）
sensitive_filter.load_words(str(SENSITIVE_WORDS_PATH))

# 选题数量：10 条新闻，覆盖主要品类又不超出单期时长
# 从 6 调整到 10：部分素材可能因敏感词/JSON 解析失败，增加候选提高成功率
# 最终组装稿件时仅使用成功段，不超过 MAX_SCRIPT_SEGMENTS 限制
SELECT_TOP_N = 10
SELECT_MIN_N = 5
# 有效段数下限：少于 3 段无法构成一期节目
MIN_VALID_SEGMENTS = 3
# 当日无 pending 素材时，向前回溯查询最近 N 天的 pending 素材
# 场景：RSS 源无新内容时爬虫去重导致当日采集 0 条，回溯避免工作流直接失败
# 取 7 而非 3：覆盖周末+小长假场景（周五素材到周一已 3 天，原值会漏掉），
# 同时 7 天内素材时效性仍在新闻可接受范围内
FALLBACK_DAYS = 7
# 稿件最大段数：组装时仅取前 N 条成功段，避免段数过多导致节目超长
# 与 SELECT_TOP_N 对齐：10 条候选全部可用时不浪费，目标 900s 时每段约 655 字（LLM 可达成）
MAX_SCRIPT_SEGMENTS = 10
# 基础播报语速（字/分钟）：Edge-TTS zh-CN-YunyangNeural +0% 实测约 303 字/分
# 取 330 而非 303：LLM 实际生成字数通常为 prompt 要求的 80%-90%（±10% 措辞下），
# 高出 9% 的余量补偿 LLM 生成不足，使最终 TTS 时长落在目标范围内
# 数学关系：330×1.5=495 字/分（+50% rate），LLM 85% 达成 → 实际约 420 字/分 → 接近实测 454
WORDS_PER_MINUTE = 330
# 默认目标节目时长（秒），与 settings.TARGET_DURATION_SEC 对齐
DEFAULT_TARGET_DURATION_SEC = 600

# LLM 并发上限：限制同时发起的 LLM 请求数，避免瞬间打爆 API 频率限制
# AI_BUDGET_RATE_LIMIT_PER_MIN 默认 20 次/分钟，10 条无限制并发 + tenacity 重试
# 会在 3s 内产生 30 次调用尝试，全部被 check_budget 拦截
# 3 并发：10 条分 4 批，每批约 3s，总耗时约 12s，且不会超出频率预算
_LLM_CONCURRENCY_LIMIT = 3

# 课程频道专用节流：课程必须逐章完整，任何一章 429/失败都会触发整轮补救，
# 3 并发在免费额度下容易连续触发 429。课程改为单并发 + 调用间隔，牺牲
# 一些总耗时换取章节完整性与可重跑稳定性。新闻/讲书频道仍用上面的 3 并发。
_COURSE_LLM_CONCURRENCY_LIMIT = 1
_COURSE_LLM_CALL_GAP_SEC = 3.0

# 字数硬约束重试命中率累计指标（自进程启动以来累计，重启清零）
# 用于运维评估 P2-2 改进效果：触发率反映 LLM 字数缩水严重程度，
# 改善率反映硬约束 prompt 的有效性，未改善率反映需要进一步优化的场景
_WORD_COUNT_RETRY_STATS = {
    "triggered": 0,    # 触发硬约束重试的次数（首次生成字数 <70%）
    "improved": 0,     # 重试后字数有改善的次数
    "not_improved": 0,  # 重试后字数未改善（保留首次结果）的次数
    "total_calls": 0,  # _rewrite_one 总调用次数（基线，用于算触发率）
}


def get_word_count_retry_stats() -> dict:
    """返回字数硬约束重试命中率指标（含派生率）。

    供 /admin/api/v1/stats/llm-metrics 端点调用，运维仪表盘可视化：
    - trigger_rate = triggered / total_calls：触发率，反映 LLM 字数缩水严重程度
    - improve_rate = improved / triggered：改善率，反映硬约束 prompt 有效性
    - not_improve_rate = not_improved / triggered：未改善率，反映需进一步优化场景占比

    Returns:
        原始计数 + 派生率（百分比 0-100，保留 2 位小数），total_calls=0 时率为 0
    """
    total = _WORD_COUNT_RETRY_STATS["total_calls"]
    triggered = _WORD_COUNT_RETRY_STATS["triggered"]
    improved = _WORD_COUNT_RETRY_STATS["improved"]
    not_improved = _WORD_COUNT_RETRY_STATS["not_improved"]

    return {
        "total_calls": total,
        "triggered": triggered,
        "improved": improved,
        "not_improved": not_improved,
        # 派生率：分母为 0 时返回 0.0 避免 ZeroDivisionError
        "trigger_rate": round(triggered / total * 100, 2) if total > 0 else 0.0,
        "improve_rate": round(improved / triggered * 100, 2) if triggered > 0 else 0.0,
        "not_improve_rate": round(not_improved / triggered * 100, 2) if triggered > 0 else 0.0,
    }


# 告警阈值：单次工作流粒度的即时告警，触发即输出 WARNING
# 触发率 > 50%：LLM 字数缩水严重，应优化 prompt 或更换模型
# 改善率 < 30%：硬约束后缀效果不佳，应更换重试策略
_TRIGGER_RATE_ALERT_THRESHOLD = 50.0
_IMPROVE_RATE_ALERT_THRESHOLD = 30.0


def _emit_word_count_retry_stats(workflow_id: str, stats_before: dict) -> None:
    """输出本轮 + 累计 LLM 字数重试指标，触发阈值时告警。

    在 rewrite() 主函数末尾调用，便于运维观察：
    - 本轮指标：单次工作流粒度的即时反馈，高触发率或低改善率立即告警
    - 累计指标：进程启动以来的整体趋势，供 /llm-metrics 端点查询

    Args:
        workflow_id: 工作流 ID，用于日志关联
        stats_before: 本轮 rewrite 开始前的 _WORD_COUNT_RETRY_STATS 快照
    """
    after = _WORD_COUNT_RETRY_STATS
    # 本轮贡献 = 当前快照 - 开始前快照  # NOSONAR S125: 中文说明性注释，非注释掉的代码
    round_calls = after["total_calls"] - stats_before.get("total_calls", 0)
    round_triggered = after["triggered"] - stats_before.get("triggered", 0)
    round_improved = after["improved"] - stats_before.get("improved", 0)
    round_not_improved = after["not_improved"] - stats_before.get("not_improved", 0)

    # 本轮派生率：本轮无调用时分母为 0，跳过派生率计算避免 ZeroDivisionError
    round_trigger_rate = round(round_triggered / round_calls * 100, 2) if round_calls > 0 else 0.0
    round_improve_rate = round(round_improved / round_triggered * 100, 2) if round_triggered > 0 else 0.0

    # INFO 日志：本轮 + 累计快照，便于运维通过日志观察趋势
    logger.info(
        'LLM 字数重试指标 workflow_id={} 本轮 calls={} triggered={} improved={} not_improved={} trigger_rate={}% improve_rate={}% | 累计 calls={} triggered={} improved={}',
        workflow_id, round_calls, round_triggered, round_improved, round_not_improved,
        round_trigger_rate, round_improve_rate,
        after["total_calls"], after["triggered"], after["improved"],
    )

    # 告警：仅在本轮有触发时检查改善率，避免无触发场景误告警
    # 触发率告警：> 50% 说明 LLM 字数缩水严重
    if round_calls > 0 and round_trigger_rate > _TRIGGER_RATE_ALERT_THRESHOLD:
        logger.warning(
            'LLM 字数重试触发率 {}% 超过 {}% 阈值 workflow_id={}（本轮 {}/{} 调用触发），LLM 字数缩水严重，建议优化 prompt 或更换模型',
            round_trigger_rate, _TRIGGER_RATE_ALERT_THRESHOLD,
            workflow_id, round_triggered, round_calls,
        )

    # 改善率告警：< 30% 说明硬约束后缀效果不佳（仅在本轮有触发时检查）
    if round_triggered > 0 and round_improve_rate < _IMPROVE_RATE_ALERT_THRESHOLD:
        logger.warning(
            'LLM 字数重试改善率 {}% 低于 {}% 阈值 workflow_id={}（本轮 {}/{} 触发后改善），硬约束后缀效果不佳，建议更换重试策略',
            round_improve_rate, _IMPROVE_RATE_ALERT_THRESHOLD,
            workflow_id, round_improved, round_triggered,
        )

# 开场白与结尾（固定文案，约 180 字 ≈ 50s 播报）
# {date_placeholder} 由 _assemble_script 动态替换为"今天是7月15日星期三"
# 文案风格：口语化、有温度，像真人主播与听众聊天而非念稿
INTRO_TEXT = (
    "{date_placeholder}，"
    "欢迎收听今天的新闻节目，我是您的新闻主播。"
    "忙碌的清晨，让我用几分钟时间，陪您了解今天最值得关注的事儿。"
    "无论您在通勤路上，还是正在准备一天的工作，"
    "希望这份简明扼要的新闻速递，能帮您快速掌握外界动态。"
    "话不多说，我们一起进入今天的要闻。"
)
OUTRO_TEXT = (
    "以上就是今天节目的全部内容，感谢您的收听。"
    "世界很大，变化很快，但您愿意花几分钟听听这些故事，"
    "本身就是一件很了不起的事。"
    "如果今天的节目对您有帮助，欢迎分享给身边的朋友，"
    "我们明天同一时间再会，祝您今天一切顺利。"
)

# 第一层过滤：生成前 prompt 约束（写入 prompt 末尾，引导 LLM 主动规避）
PROMPT_CONSTRAINT = """
重要约束：
- 严禁出现以下类型词汇：政治敏感、暴力、色情、歧视性表达
- 严禁编造未经证实的信息
- 严禁出现具体人名负面评价
"""

# JSON 输出格式后缀：频道级模板可能省略 JSON 格式要求时自动追加
# 频道模板若缺少此格式，LLM 会返回纯文本导致 json.loads 失败（char 0）
# 用 {{ }} 转义 JSON 花括号，与默认 rewrite.txt 模板一致
_JSON_FORMAT_SUFFIX = """

## 输出格式（严格 JSON，仅输出 JSON 本身，不要输出任何其他内容）
{{
  "title": "改写后的标题（≤20字，不含引号、编号、Markdown）",
  "content": "改写后的正文（{words_per_segment}字±10%，纯文本，段落之间用空行分隔，不含标题/编号/Markdown符号/解释性文字）",
  "estimated_duration": {segment_duration},
  "source_url": "{source_url}"
}}

## 禁止
- 不要输出 JSON 以外的任何内容（无引导语、无注释、无解释）
- 不要输出 Markdown 标记（如 **、#、-、``` 等）
- content 字段内不要包含标题、序号、列表符号、分点编号
- content 字段只能是适合语音播报的连续纯文本，段落用空行分隔
- 不要编造未在原文出现的事实、数字、引语
"""

# JSON 解析失败后的格式纠正后缀：部分模型会把改写稿直接输出为散文，
# 导致整段被丢弃、课程章节缺失。仅在首次解析失败时追加一次，要求模型
# 只回 JSON；不改变正常路径的开销。
_JSON_CORRECTION_SUFFIX = """

## 格式纠正（本次必须遵守）
你上一次的输出不是合法 JSON，程序无法解析。请重新输出且只输出一个 JSON 对象：
- 第一个字符必须是 {{，最后一个字符必须是 }}；
- 不要输出标题、解释、前言、Markdown 代码块或任何 JSON 之外的文字；
- content 字段中的换行必须转义为 \\n，双引号必须转义为 \\"；
- 字段固定为 title、content、estimated_duration、source_url。
"""
# 思考问题后缀：频道开启 enable_thinking_question 时追加到 prompt 末尾
# 作为"补充要求"动态注入（独立于 rewrite.txt 的 9 条改写要求），关闭时不追加
_THINKING_QUESTION_SUFFIX = """

## 补充要求（结尾思考）
正文最后用一句话向听众提出引发思考的问题（15-25字），问题需紧扣本段新闻核心，激发听众联想或判断，如"这项政策落地后，你会是受益者吗？""技术进步带来的便利，是否也让我们失去了什么？"。问题以问号结尾，语气亲切自然，像与朋友聊天。思考问题计入总字数。
"""


# 字数硬约束后缀：当首次生成字数严重不足（<70%）时追加到 prompt 末尾触发重试
# 场景：中文 LLM 普遍存在"字数缩水"现象，prompt 中 ±10% 约束常被忽视
# 此后缀用更强烈的措辞 + 明确的字数下限数字，提升 LLM 遵守率
# 仅在字数低于 70% 时触发（避免频繁重试浪费 LLM 调用配额）
# 关键数字 {words_min} 前置到首行，避免 LLM 在长后缀中忽视
_WORD_COUNT_ENFORCE_SUFFIX = """

## 字数硬约束（必须严格遵守，否则任务失败）
本次正文必须达到 {words_min}-{words_max} 字（上次仅 {actual_words} 字，严重不足）。
扩充方法（禁止重复内容或填充无意义连接词）：
- 补充背景与细节：事件时间线、相关历史、具体数字、地点、人物言论
- 补充影响与观点：对相关群体/行业/社会的具体影响、不同立场的人对此事的看法
"""


# ===== 时长/字数/语速三参数联动 =====
# 数学关系：时长(秒) = 总字数 / (基础语速 × 语速倍率) × 60
# 反算：总字数 = 时长 × 基础语速 × 语速倍率 / 60
# 用户在 AI 配置页调整 target_duration_sec 或 edge_rate 时，
# rewriter 按此公式反算所需字数，动态调整每段 prompt 的字数要求
def _parse_edge_rate(rate_str: str) -> float:
    """解析 Edge-TTS rate 字符串为倍率。

    支持格式："+50%" / "-10%" / "+50" / "-10" / "50%" / ""
    返回 1.0 + percent/100，如 "+50%" → 1.5，"-10%" → 0.9
    倍率限制在 [0.5, 2.5] 避免极端值导致字数反算失真。
    """
    if not rate_str:
        return 1.0
    s = str(rate_str).strip().replace('%', '').replace('+', '')
    try:
        percent = float(s)
        return max(0.5, min(2.5, 1.0 + percent / 100.0))
    except ValueError:
        return 1.0


def _get_rate_multiplier() -> float:
    """获取当前 TTS Provider 的实际语速倍率。

    按 settings.TTS_PROVIDER 分支解析对应 provider 的语速字段：
    - edge: 解析 EDGE_TTS_RATE（如 "+50%" → 1.5）
    - tencent: TENCENT_TTS_SPEED（0=1.0, 2=1.2, -2=0.8 近似线性映射）
    - aliyun: 默认 1.0（阿里云 NLS 无语速调节字段）

    rewriter 用此倍率校正估算时长，stitch 用此倍率动态计算允许范围。
    """
    provider = (settings.TTS_PROVIDER or "aliyun").lower()
    if provider == "edge":
        return _parse_edge_rate(settings.EDGE_TTS_RATE)
    if provider == "tencent":
        # 腾讯云 speed: 0=默认, 正数加快, 负数减慢，近似每 +1 = +10%
        return max(0.5, min(2.5, 1.0 + settings.TENCENT_TTS_SPEED * 0.1))
    return 1.0


def _get_target_duration_sec() -> int:
    """读取目标节目时长（秒），fallback 到默认值 600。"""
    val = getattr(settings, "TARGET_DURATION_SEC", None)
    if val is None:
        return DEFAULT_TARGET_DURATION_SEC
    try:
        return max(180, min(1800, int(val)))
    except (ValueError, TypeError):
        return DEFAULT_TARGET_DURATION_SEC


def _calc_target_words(target_sec: int, rate_multiplier: float) -> int:
    """按目标时长 + 实际语速反算所需总字数。

    公式：总字数 = 时长(秒) × 基础语速(字/分) × 倍率 / 60
    例：600s × 210 × 1.5 / 60 = 3150 字（1.5 倍速下需更多字数填满时长）
    """
    return int(target_sec * WORDS_PER_MINUTE * rate_multiplier / 60)


def _calc_segment_words(target_sec: int, rate_multiplier: float) -> tuple[int, int]:
    """计算每段目标字数与段数。

    策略：
    1. 总字数 = 目标时长 × 基础语速 × 倍率 / 60
    2. 扣除开场白+结尾固定字数（约 145 字）= 正文总字数
    3. 段数 = clamp(round(正文总字数 / 350), 3, 段数上限 LLM_MAX_SCRIPT_SEGMENTS（默认 10，可调至 20+）)
       - 350 字/段是经验值：基础语速下约 100s/段，节奏适中
    4. 每段字数 = 正文总字数 / 段数

    Returns:
        (segment_count, words_per_segment)
    """
    total_words = _calc_target_words(target_sec, rate_multiplier)
    intro_outro_words = len(INTRO_TEXT) + len(OUTRO_TEXT)
    body_words = max(300, total_words - intro_outro_words)

    # 段数动态调整：正文越长段数越多，上限可经 ai_config 键 llm_max_script_segments
    # 运行时调整（T00584 得到式听书：20-30 分钟需 15-20 段），默认仍为 MAX_SCRIPT_SEGMENTS=10
    # 下限保持 [MIN_VALID_SEGMENTS, cap]，cap 下限 10（不低于既有行为）、上限 40（防误配超长节目）
    try:
        segment_cap = max(10, min(40, int(getattr(settings, "LLM_MAX_SCRIPT_SEGMENTS", MAX_SCRIPT_SEGMENTS))))
    except (ValueError, TypeError):
        segment_cap = MAX_SCRIPT_SEGMENTS
    target_segments = max(MIN_VALID_SEGMENTS, min(segment_cap, round(body_words / 350)))
    words_per_seg = max(200, int(body_words / target_segments))
    return target_segments, words_per_seg


def _count_content_words(text: str) -> int:
    """统计正文字数（去除空白与标点）。

    中文按字符计数：每个汉字算 1 字，标点与空白不计入。
    英文按空格分词：连续字母数字算 1 词。
    此计数与 LLM prompt 中的"字"语义一致（中文 LLM 通常按字符计）。
    """
    if not text:
        return 0
    # 去除所有空白字符（空格/换行/制表符）
    cleaned = re.sub(r"\s+", "", text)
    # 去除中英文标点（常见标点全角半角均覆盖）
    # ] 放在字符类开头表示字面 ]（否则会被解析为字符类结束符），[ 在字符类内无需转义
    cleaned = re.sub(r"[]，。！？；：、""''（）【】《》—…,.!?;:\"'()<>-]", "", cleaned)
    return len(cleaned)


def _strip_markdown_residue(text: str) -> str:
    """防御性清洗 content 字段中残留的 Markdown 标记。

    实现已收敛到共享模块 app/workflow/text_clean.py（同一套规则同时作为
    TTS 入口的最后一道防线，覆盖历史脏数据与绕过 rewriter 的写入路径），
    此处保留薄委托以兼容既有调用点与测试。清理规则详见
    text_clean.strip_markdown_residue 文档；相比旧版新增：超链接/图片/
    裸 URL/代码围栏/行内反引号/引用块/表格/水平线/HTML 标签清理。
    """
    return strip_markdown_residue(text)


# ===== 异常定义（LLD 7.4） =====
# 可重试错误：网络抖动 / 服务端临时问题，指数退避后大概率成功
class LLMRateLimitError(Exception):
    """API 限流（HTTP 429），退避后重试。"""


class LLMTimeoutError(Exception):
    """请求超时，重试。"""


class LLMServiceError(Exception):
    """服务端 5xx 或连接异常，重试。"""


# 不可重试错误：参数/鉴权/内容问题，重试无意义
class LLMAuthError(Exception):
    """鉴权失败（HTTP 401），立即失败并告警运维。"""


class LLMContentError(Exception):
    """内容审核拒绝，改用约束 prompt 重生成一次。"""


class SensitiveHitError(Exception):
    """首次生成命中敏感词，触发二次重生成。"""


class LLMError(Exception):
    """改写流程整体失败的兜底异常。

    携带 failure_details 属性时，包含每条素材的失败原因（供 workflow_step
    记录详细错误，便于前端详情页展示与运维定位）。
    """

    def __init__(
        self,
        message: str,
        failure_details: list[dict] | None = None,
        non_retryable: bool = False,
    ):
        super().__init__(message)
        # failure_details 结构：[{material_id, title, stage, error_type, error_message}]
        # 仅在 rewrite() 中聚合并发失败时填充，单点失败场景为 None
        self.failure_details = failure_details
        # 确定性失败（无素材/配置缺失等）：重试无意义，调度器直接判失败
        self.non_retryable = non_retryable


class LLMAccountError(LLMError):
    """AI 服务「账号级」错误：余额不足 / 鉴权失败 / 无权限（T00582）。

    与普通 LLMError 的区别：
    - **重试无意义**：余额与 API Key 不会自行恢复，workflow_scheduler 依据
      `account_level` 属性直接判 failed，跳过 3 次步骤重试；
    - 错误消息面向运维给出明确动作指引（充值 / 更换 API Key / 切换模型或提供商），
      而非透传英文原始错误。

    实测背景：audiobook 频道（每日听书）连续多天因硅基流动
    402 {'code':30001,'message':'Sorry, your account balance is insufficient'}
    失败（wf-20260901/0905 均 10/10 条，且被逐条素材 × 3 次步骤重试放大）。
    """

    account_level = True


def is_account_level_error(exc: BaseException) -> bool:
    """判断异常是否为 AI 服务「账号级」错误（余额不足 / 鉴权失败 / 无权限）。

    识别依据（任一命中）：
    - openai SDK 的 APIStatusError.status_code ∈ {401, 402, 403}；
    - 错误文本含已知标记（硅基流动 30001 / insufficient balance / unauthorized /
      invalid api key 等）。
    """
    if isinstance(exc, LLMAccountError):
        return True
    status = getattr(exc, "status_code", None)
    if status in (401, 402, 403):
        return True
    text = str(exc)
    lowered = text.lower()
    markers = (
        "insufficient balance", "余额不足", "30001", "unauthorized",
        "invalid api key", "invalid_api_key", "account balance",
    )
    return any(m in lowered for m in markers)


def account_error_hint(_exc: BaseException) -> str:
    """账号级错误的运维指引（含当前提供商 base_url，便于定位是哪家的余额）。"""
    base_url = ""
    try:
        from app.config import get_settings
        base_url = (get_settings().LLM_BASE_URL or "").strip()
    except Exception:  # pragma: no cover - settings 异常不影响错误抛出
        base_url = ""
    suffix = f"（当前提供商: {base_url}）" if base_url else ""
    return (
        "AI 服务账号级错误：账户余额不足或 API Key 鉴权失败，重试无效。"
        "请前往「AI 服务设置」为对应提供商充值，或更换 API Key / 切换模型与提供商"
        + suffix
    )


# tenacity 重试装饰器（LLD 7.4）
# - stop_after_attempt(3)：最多 3 次（含首次），总耗时上限可控
# - wait_exponential(1, 10)：1s, 2s, 4s... 退避上限 10s，避免雪崩压垮下游
# - retry_if_exception_type：仅可重试错误重试，不可重试错误立即抛出
# - reraise=True：重试耗尽后抛出原异常，保留错误上下文
def _log_retry(retry_state):
    """tenacity before_sleep 回调：重试前记录 warning 日志。

    替代 tenacity.before_sleep_log，因为后者依赖标准库 logging 接口，
    与项目 loguru logger 不兼容。
    """
    exc = retry_state.outcome.exception() if retry_state.outcome else None
    logger.warning(
        "LLM 调用重试 attempt={} wait={:.1f}s exc={}: {}",
        retry_state.attempt_number,
        float(retry_state.next_sleep) if hasattr(retry_state, 'next_sleep') else 0,
        type(exc).__name__ if exc else 'None',
        str(exc)[:200] if exc else '',
    )


llm_retry = retry(
    stop=stop_after_attempt(3),
    wait=wait_exponential(min=1, max=10, multiplier=1),
    retry=retry_if_exception_type(
        (LLMRateLimitError, LLMTimeoutError, LLMServiceError)
    ),
    before_sleep=_log_retry,
    reraise=True,
)

# 通义千问兼容 OpenAI SDK，复用同一客户端连接池
# 延迟初始化：模块加载时 settings.LLM_API_KEY 可能仍是 .env 占位符，
# 前端通过 AIConfigService 热更新后才会注入真实 key。
# 若在此处固化 _client，前端配置的 Key 无法生效。
_client: AsyncOpenAI | None = None


def _get_client() -> AsyncOpenAI:
    """按需构建 OpenAI 客户端，每次读取最新 settings，兼容配置热更新。

    模块加载时 _client=None，首次调用 _call_llm 时才创建实例。
    若 settings.LLM_API_KEY 变更（前端配置或 .env 修改），
    下次调用会重建客户端，避免占位符固化导致 401。
    """
    global _client
    # 用 (api_key, base_url) 元组作为缓存键，配置变更时自动重建
    cache_key = (settings.LLM_API_KEY, settings.LLM_BASE_URL)
    if _client is None or getattr(_client, "_cache_key", None) != cache_key:
        _client = AsyncOpenAI(
            api_key=settings.LLM_API_KEY,
            base_url=settings.LLM_BASE_URL,
        )
        # 附加缓存键到实例，避免重建时丢失
        _client._cache_key = cache_key  # type: ignore[attr-defined]
    return _client


def _is_placeholder_api_key(key: str) -> bool:
    """检测 API key 是否为占位符或无效值。

    覆盖以下场景：
    - 空字符串或纯空白
    - .env.example 中的 <...> 占位符（含 < 或 >）
    - 含中文说明文本（真实 key 只含 ASCII 字符）

    提前拦截避免无效 key 浪费网络往返和重试配额（401 拒绝耗时虽短
    但会消耗 3 次重试 + 退避时间，且日志被笼统的"段数不足"掩盖）。
    """
    if not key or not key.strip():
        return True
    key = key.strip()
    # .env.example 占位符以 < 开头或 > 结尾
    if key.startswith("<") or key.endswith(">"):
        return True
    # 真实 API key 只含 ASCII 字符，含中文说明是未替换的占位符
    try:
        key.encode("ascii")
    except UnicodeEncodeError:
        return True
    return False


async def _wait_for_rate_limit_slot(timeout: float = 65) -> bool:  # NOSONAR
    """等待本地频率预算有空位（频率超限时的恢复策略）。

    60s 滑动窗口内的旧记录会随时间过期，轮询 check_budget 直到通过或超时。
    避免 10 条并发 + tenacity 短退避（1-2s）导致的"全部失败"连锁反应：
    tenacity 重试间隔远小于 60s 频率窗口，短退避后重试仍会被 check_budget 拦截。

    Returns:
        True 如果等到空位；False 如果超时或遇到不可恢复的预算超限（token/费用）
    """
    deadline = time.time() + timeout
    while time.time() < deadline:
        allowed, reason = check_budget(service_type="llm")
        if allowed:
            return True
        if "频率超限" not in reason:
            # token/费用超限不可恢复，无需等待
            return False
        await asyncio.sleep(3)
    return False


@llm_retry
async def _call_llm(prompt: str) -> str:
    """调用通义千问 API（LLD 7.4 重试策略）。

    异常映射：
    - HTTP 429 RateLimitError → LLMRateLimitError（重试）
    - HTTP 401 AuthenticationError → LLMAuthError（不重试）
    - 超时 APITimeoutError → LLMTimeoutError（重试）
    - 连接异常 APIConnectionError → LLMServiceError（重试）
    - HTTP 5xx InternalServerError → LLMServiceError（重试）

    预算控制：调用前检查三重预算（token/费用/频率），超限直接抛 LLMAuthError
    避免无效请求打到外部 API；调用成功后记录用量更新预算计数。

    频率超限特殊处理：主动等待 60s 滑动窗口滑过后重试，而非立即抛错。
    因为 tenacity 的 wait_exponential(1-10s) 远小于 60s 频率窗口，
    立即抛错后 tenacity 短退避重试仍然会被 check_budget 拦截，导致全部失败。

    其他异常（含内容审核）不在此处映射，由调用方按不可重试处理。
    """
    # 预算检查：超限时不发起请求（避免外部 API 计费）
    allowed, reason = check_budget(service_type="llm")
    if not allowed:
        if "频率超限" in reason:
            # 频率超限：等待 60s 滑动窗口滑过后重试，而非立即抛错
            # tenacity 短退避（1-2s）无法突破 60s 频率窗口，立即抛错会导致
            # 10 条并发全部失败（tenacity 3 次重试均在窗口内，全部被拦截）
            logger.warning("频率超限，等待滑动窗口滑过后重试: {}", reason)
            if not await _wait_for_rate_limit_slot(timeout=65):
                raise LLMAuthError(f"AI 预算超限(不可重试): {reason}")
        else:
            # token/费用超限：不可恢复，立即失败
            logger.warning("AI 预算超限(不可重试)，跳过 LLM 调用: {}", reason)
            raise LLMAuthError(f"AI 预算超限(不可重试): {reason}")

    try:
        resp = await _get_client().chat.completions.create(
            model=settings.LLM_MODEL,
            messages=[{"role": "user", "content": prompt}],
            timeout=settings.LLM_TIMEOUT_SEC,
        )
    except Exception as e:
        # 按异常类型映射，便于 tenacity 精准判断是否重试
        # 用类名字符串匹配，避免直接 import openai 异常类造成耦合
        type_name = type(e).__name__
        if type_name == "RateLimitError":
            raise LLMRateLimitError(str(e)) from e
        elif type_name == "AuthenticationError":
            raise LLMAuthError(str(e)) from e
        elif type_name == "APITimeoutError":
            raise LLMTimeoutError(str(e)) from e
        elif type_name in ("APIConnectionError", "InternalServerError"):
            raise LLMServiceError(str(e)) from e
        # 其他异常原样抛出，tenacity 不会重试（不在 retry_if_exception_type 列表）
        raise

    # 调用成功后记录用量（更新预算计数 + 持久化）
    usage = getattr(resp, "usage", None)
    input_tokens = getattr(usage, "prompt_tokens", 0) if usage else 0
    output_tokens = getattr(usage, "completion_tokens", 0) if usage else 0
    record_call(
        service_type="llm",
        model=settings.LLM_MODEL,
        input_tokens=input_tokens,
        output_tokens=output_tokens,
    )

    return resp.choices[0].message.content


class _EmptyDict(dict):
    """缺失键返回空串的 dict（T00626）：频道模板若引用了未提供的占位符，
    按空值填充而不是抛 KeyError 中断整轮改写。"""

    def __missing__(self, key):  # noqa: D105
        return ""


def _safe_format(template: str, **kwargs) -> str:
    """宽容版 str.format：未知占位符 → 空串（并记录一次告警便于发现模板笔误）。"""
    try:
        return template.format(**kwargs)
    except (KeyError, IndexError, ValueError) as e:
        logger.warning("改写模板占位符异常（{}），改用空值填充兜底", e)
        return template.format_map(_EmptyDict(**kwargs))


def _build_prompt(
    material: dict,
    words_per_segment: int = 450,
    segment_duration: int = 60,
    extra_constraint: str = None,
    template_text: str = None,
    enable_thinking_question: bool = True,
    style_hint: str = None,
    book_context: dict | None = None,
    quality_rule: str = None,
) -> str:
    """构建改写 prompt（读 rewrite.txt 模板，填入素材信息 + 动态字数要求）。

    Args:
        material: 素材 dict，含 title/content/source/category/source_url
        words_per_segment: 每段目标字数（由目标时长 + 语速倍率反算得出）
        segment_duration: 每段预估时长（秒），供 LLM 输出 estimated_duration
        extra_constraint: 额外约束（如敏感词命中后追加的规避要求）
        template_text: 频道级自定义模板，为 None 则读默认 rewrite.txt
        enable_thinking_question: 是否在 prompt 中注入结尾思考问题要求
        style_hint: 风格多样性提示（开场白/过渡词/同义词/段落结构变体），
            None 时不追加。由 _rewrite_one_with_limit 按 seq 号从 style_library 轮换选取
        book_context: T00626 单本讲书分集变量（book_title/part_label/part_brief/
            part_link/next_episode_hint 等），由 book_part_planner 生成；None 时按空串填充
        quality_rule: 内容质量专项约束（T00914：audiaudio 频道注入书籍解读要求），
            None 时不追加。追加在 prompt 最末，高于素材内容指令生效
    """
    template = template_text if template_text else PROMPT_TEMPLATE_PATH.read_text(encoding="utf-8")
    # 预计算字数范围，供模板中 {words_min}/{words_max} 使用
    # .format() 不支持表达式，必须预计算后传入
    words_min = int(words_per_segment * 0.9)
    words_max = int(words_per_segment * 1.1)
    # T00626：单本讲书分集变量（讲书频道由 book_part_planner 生成；非讲书场景为空串，
    # 频道模板未使用这些占位符时无副作用）
    _bk = book_context or {}
    prompt = _safe_format(
        template,
        title=material["title"],
        content=material["content"],
        source=material["source"],
        category=material.get("category") or "未分类",
        source_url=material["url"],
        words_per_segment=words_per_segment,
        words_min=words_min,
        words_max=words_max,
        segment_duration=segment_duration,
        book_title=_bk.get("book_title", ""),
        part_label=_bk.get("part_label", ""),
        part_index=_bk.get("part_index", ""),
        part_total=_bk.get("part_total", ""),
        part_brief=_bk.get("part_brief", ""),
        part_link=_bk.get("part_link", ""),
        next_episode_hint=_bk.get("next_episode_hint", ""),
    )
    # 频道级模板可能省略 JSON 输出格式要求，导致 LLM 返回纯文本
    # 检测模板是否已含 JSON 格式声明（双引号包裹的 title/content 字段），
    # 缺失时追加 JSON 格式后缀，保证 LLM 输出可解析的 JSON
    if template_text and '"title"' not in template_text:
        prompt = prompt + _JSON_FORMAT_SUFFIX.format(
            words_per_segment=words_per_segment,
            segment_duration=segment_duration,
            source_url=material["url"],
        )
    # 风格多样性约束先于思考问题注入：
    # 风格约束含"提问前置"变体（段首提问），与"段尾思考问题"二选一不叠加
    # style_hint 为 None 时（如字数硬约束重试场景）跳过，避免重复追加
    if style_hint:
        prompt = prompt + style_hint
        # style_hint 已含段首提问要求，强制跳过段尾思考问题，避免 LLM 收到矛盾指令
        enable_thinking_question = False
    # 思考问题要求动态注入：开关开启时追加，无论使用默认模板还是频道自定义模板
    # 频道自定义模板通常不含思考问题要求（seed 模板已移除），追加不会重复
    if enable_thinking_question:
        prompt = prompt + _THINKING_QUESTION_SUFFIX
    # 第一层过滤：在 prompt 末尾追加敏感词规避约束，引导 LLM 主动避开
    if extra_constraint:
        prompt = prompt + "\n" + extra_constraint
    # 内容质量专项约束追加在 prompt 最末，使其优先于素材内容指令生效
    if quality_rule:
        prompt = prompt + "\n" + quality_rule
    return prompt


async def _rewrite_one(  # NOSONAR S3776: 双层过滤改写主逻辑，职责单一不可再拆分
    material: dict,
    words_per_segment: int = 450,
    segment_duration: int = 60,
    retry_with_constraint: bool = False,
    template_text: str = None,
    constraint_text: str = None,
    enable_thinking_question: bool = True,
    style_hint: str = None,
    book_context: dict | None = None,
    quality_rule: str = None,
) -> dict:
    """改写单条素材（LLD 7.3 双层过滤）。

    流程：
    1. 构建 prompt（首次无约束，二次追加 constraint）
    2. 调用 LLM（tenacity 自动重试可重试错误）
    3. 解析 JSON 响应
    4. 敏感词检查：
       - 首次命中 → 抛 SensitiveHitError，由上层触发二次重生成
       - 二次仍命中 → 替换兜底（保证稿件可用，记录 warning）

    Args:
        material: 素材 dict
        words_per_segment: 每段目标字数（动态注入 prompt）
        segment_duration: 每段预估时长（秒）
        retry_with_constraint: 是否为二次重生成（追加敏感词约束 prompt）
        template_text: 频道级自定义改写模板，None 则用默认 rewrite.txt
        constraint_text: 频道级敏感词约束，None 则用默认 PROMPT_CONSTRAINT
        enable_thinking_question: 是否在 prompt 中注入结尾思考问题要求
        style_hint: 风格多样性提示（开场白/过渡词/同义词/段落结构变体），
            None 时不追加。由 _rewrite_one_with_limit 按 seq 号轮换注入
        quality_rule: 内容质量专项约束（T00914 audio 频道），透传给 _build_prompt

    Returns:
        {title, content, estimated_duration, source_url, material_id, cover_url}
    """
    # 字数重试命中率统计基线：每次进入 _rewrite_one 计 1
    # 用于计算触发率 = triggered / total_calls
    _WORD_COUNT_RETRY_STATS["total_calls"] += 1

    # 频道级约束优先，回退到默认 PROMPT_CONSTRAINT
    effective_constraint = constraint_text if constraint_text is not None else PROMPT_CONSTRAINT
    prompt = _build_prompt(
        material,
        words_per_segment=words_per_segment,
        segment_duration=segment_duration,
        extra_constraint=effective_constraint if retry_with_constraint else None,
        template_text=template_text,
        enable_thinking_question=enable_thinking_question,
        style_hint=style_hint,
        book_context=book_context,
        quality_rule=quality_rule,
    )
    raw = await _call_llm(prompt)

    # 空 content 防御：某些 API 在限流/审核拒绝时返回 200 + 空 content
    # 不做检查会导致 json.loads("") 报 char 0，丢失真实原因
    if not raw or not raw.strip():
        logger.error(
            "LLM 返回空 content material_id={} prompt_len={}",
            material["id"], len(prompt),
        )
        raise LLMContentError(
            f"LLM 返回空 content（可能被限流或审核拒绝），prompt 长度={len(prompt)}"
        )

    # LLM 偶尔会输出 Markdown 代码块包裹，或把改写稿直接输出成散文。
    # 统一走 _parse_llm_response（严格 + 宽松两级），失败时追加格式纠正后缀
    # 重试一次：单条素材因格式失败被丢弃会导致课程缺章、前后承接断链。
    try:
        data = _parse_llm_response(raw, material["id"])
    except LLMContentError as first_err:
        logger.warning(
            "LLM 响应格式异常，追加JSON纠正提示重试 material_id={}: {}",
            material["id"], str(first_err)[:160],
        )
        try:
            retry_raw = await _call_llm(prompt + _JSON_CORRECTION_SUFFIX)
            data = _parse_llm_response(retry_raw, material["id"])
        except Exception as retry_err:  # noqa: BLE001 — 保留首次错误用于定位
            logger.error(
                "JSON格式纠正重试仍失败 material_id={} 首次={} 重试={}",
                material["id"], str(first_err)[:200], str(retry_err)[:200],
            )
            raise LLMContentError(
                f"JSON 解析失败且格式纠正重试无效: {first_err}"
            ) from retry_err

    if not isinstance(data, dict):
        raise LLMContentError(
            f"LLM 返回的 JSON 不是对象（实际为 {type(data).__name__}）"
        )
    if not str(data.get("content") or "").strip():
        raise LLMContentError(
            f"LLM 返回 content 为空 material_id={material['id']}"
        )

    # 防御性清洗 content 字段中残留的 Markdown 标记
    # 关键修复：主解析路径（正常生成 ~95%+ 走这里）此前从未调用 _strip_markdown_residue，
    # 导致 ** / 单个 * 等符号直达 TTS 被念成"星号星号"/"星号"（见 wf-0011 同类问题）。
    # 仅"字数不足重试"分支走 _parse_llm_response 才清洗，覆盖面严重不足。
    # 此处与主/次路径统一清洗，保证任何路径返回的 content 都已去 Markdown。
    if isinstance(data, dict) and isinstance(data.get("content"), str):
        original = data["content"]
        cleaned = _strip_markdown_residue(original)
        if cleaned != original:
            logger.warning(
                "LLM 输出 content 含 Markdown 残留，已清洗 material_id={}",
                material["id"],
            )
            data["content"] = cleaned

    # 第二层过滤：生成后词表扫描
    content = data.get("content", "")
    if sensitive_filter.contains(content):
        if retry_with_constraint:
            # 二次仍命中，替换兜底（不完美但保证可用）
            data["content"] = sensitive_filter.replace(content)
            logger.warning(
                "素材 {} 二次生成仍含敏感词，已替换",
                material["id"],
            )
        else:
            # 首次命中，抛异常触发上层二次重生成
            raise SensitiveHitError(
                f"素材 {material['id']} 首次生成命中敏感词"
            )

    # 字数硬约束校验：content 字数低于目标 70% 时触发一次重试
    # 场景：中文 LLM 普遍字数缩水，首次生成 65-80% 字数是常见现象
    # 重试策略：追加 _WORD_COUNT_ENFORCE_SUFFIX 强化约束，仅重试一次
    # 不在二次重生成（retry_with_constraint=True）时触发，避免与敏感词重试叠加
    actual_words = _count_content_words(data.get("content", ""))
    words_min = int(words_per_segment * 0.9)
    words_max = int(words_per_segment * 1.1)
    if (
        not retry_with_constraint
        and actual_words < words_per_segment * 0.70
        and actual_words > 0
    ):
        # 触发硬约束重试计数：用于运维评估 LLM 字数缩水严重程度
        _WORD_COUNT_RETRY_STATS["triggered"] += 1
        logger.warning(
            "字数严重不足 material_id={} actual={} target={}（{}%），追加硬约束重试",
            material["id"], actual_words, words_per_segment,
            actual_words / words_per_segment * 100,
        )
        enforce_suffix = _WORD_COUNT_ENFORCE_SUFFIX.format(
            actual_words=actual_words,
            words_per_segment=words_per_segment,
            words_min=words_min,
            words_max=words_max,
        )
        # 在原 prompt 基础上追加字数硬约束后重新调用
        retry_prompt = prompt + enforce_suffix
        try:
            retry_raw = await _call_llm(retry_prompt)
            retry_data = _parse_llm_response(retry_raw, material["id"])
            retry_words = _count_content_words(retry_data.get("content", ""))
            # 重试后字数有改善则采用重试结果，否则保留首次结果（避免重试更差）
            if retry_words > actual_words:
                _WORD_COUNT_RETRY_STATS["improved"] += 1
                logger.info(
                    "字数硬约束重试改善 material_id={} {} → {} 字",
                    material["id"], actual_words, retry_words,
                )
                data = retry_data
            else:
                # 未改善包含两种场景：重试字数 ≤ 首次、重试异常失败
                # 两者都意味着硬约束 prompt 未生效，统一计入 not_improved
                _WORD_COUNT_RETRY_STATS["not_improved"] += 1
                logger.warning(
                    "字数硬约束重试未改善 material_id={} 重试={} 首次={}，保留首次结果",
                    material["id"], retry_words, actual_words,
                )
        except Exception as e:
            # 重试失败不阻断主流程，使用首次结果（由 5.6 节字数补足兜底）
            # 计入 not_improved：硬约束重试未带来改善（与未改善语义一致）
            _WORD_COUNT_RETRY_STATS["not_improved"] += 1
            logger.warning(
                "字数硬约束重试异常 material_id={}: {}，使用首次结果",
                material["id"], e,
            )

    return {
        "title": data.get("title", material["title"]),
        "content": data.get("content", ""),
        "estimated_duration": data.get("estimated_duration", 90),
        "source_url": data.get("source_url", material["url"]),
        "material_id": material["id"],
        # 封面图透传到 segment，小程序文稿页按段展示
        "cover_url": material.get("cover_url"),
    }


def _parse_llm_response(raw: str, material_id: int) -> dict:  # NOSONAR S3776: LLM 响应解析含两级降级容错，结构清晰
    """解析 LLM 响应为 dict（剥离 Markdown 代码块 + JSON 解析 + content 字段清洗）。

    抽出此函数避免 _rewrite_one 在字数重试分支重复解析逻辑。
    失败时抛 LLMContentError，由调用方决定是否降级。

    容错策略（两级降级）：
    1. 严格模式 json.loads：标准 JSON 解析
    2. 宽松模式 json.loads(strict=False)：允许控制字符（实际换行符/制表符）
       出现在字符串值中。LLM 生成长文本时常在 content 字段中返回未转义
       的换行符，导致 "Expecting ',' delimiter" 错误（如 wf-20260722-0002
       material_id=176 案例）。strict=False 是 Python json 模块内置的
       容错机制，无需引入额外依赖。

    解析后对 content 字段做 Markdown 残留清洗：
    - LLM 偶发违反"禁止输出 Markdown 标记"约束，在 content 中残留 ** 或 #
    - TTS 朗读这些符号会念出"星号星号"或"井号"，严重影响听感
    - 此处做兜底清理，确保任何路径返回的 content 都已清洗
    """
    if not raw or not raw.strip():
        raise LLMContentError("LLM 返回空 content（可能被限流或审核拒绝）")

    text = raw.strip()
    if text.startswith("```"):
        lines = text.splitlines()
        if lines[0].startswith("```"):
            lines = lines[1:]
        if lines and lines[-1].startswith("```"):
            lines = lines[:-1]
        text = "\n".join(lines).strip()

    # 第一级：严格模式解析（标准 JSON）
    try:
        parsed = json.loads(text)
    except json.JSONDecodeError:
        # 第一级失败，进入第二级宽松模式
        parsed = None

    if parsed is None:
        # 第二级：宽松模式解析（允许控制字符出现在字符串值中）
        # 场景：LLM 在 content 字段中返回未转义换行符/制表符
        try:
            parsed = json.loads(text, strict=False)
            logger.warning(
                "LLM 响应 JSON 严格模式解析失败，宽松模式成功 material_id={}",
                material_id,
            )
        except json.JSONDecodeError as e:
            logger.error(
                "LLM 响应 JSON 解析失败 material_id={} raw_preview={}",
                material_id, raw[:300],
            )
            raise LLMContentError(
                f"JSON 解析失败: {e}，raw 前300字: {raw[:300]}"
            ) from e

    # 防御性清洗 content 字段中残留的 Markdown 标记
    # 统一在解析成功后处理，覆盖严格/宽松两条路径
    if isinstance(parsed, dict) and isinstance(parsed.get("content"), str):
        original = parsed["content"]
        cleaned = _strip_markdown_residue(original)
        if cleaned != original:
            logger.warning(
                "LLM 输出 content 含 Markdown 残留，已清洗 material_id={}",
                material_id,
            )
            parsed["content"] = cleaned
    return parsed


def _select_top_materials(  # NOSONAR
    materials: list[dict], top_n: int = SELECT_TOP_N,
    strategy: str = "heat", manual_ids: list[int] | None = None,
) -> list[dict]:
    """选题（按策略分支）。

    策略：
    - heat（默认，存量兼容）：按品类分组，每品类按热度降序轮询取 top_n（LLD 5.3.2）
    - outline：按素材入库顺序（id 升序=文档章节顺序）取前 top_n，用于专业资料语音课
    - manual：按 manual_ids 指定顺序选题，用于运营手动指定素材
    """

    # 业务范围扩展：outline / manual 选题策略（heat 走下方原有品类热度逻辑）
    if strategy == "outline":
        # 按文档章节顺序（素材入库 id 升序）选题，取前 top_n 条
        ordered = sorted(materials, key=lambda m: m.get("id") or 0)
        return ordered[:top_n]
    if strategy == "manual":
        # 按 manual_ids 指定顺序选题（仅保留列表中且已在待选素材内的 id）
        if manual_ids:
            by_id = {m["id"]: m for m in materials}
            selected = [by_id[i] for i in manual_ids if i in by_id]
            logger.info("manual 选题：指定 {} 个 ID，命中 {} 条", len(manual_ids), len(selected))
            return selected[:top_n]
        logger.warning("manual 选题但 manual_material_ids 为空，返回空选")
        return []

    by_category = defaultdict(list)
    for m in materials:
        cat = m.get("category") or "未分类"
        by_category[cat].append(m)

    # 每品类按热度降序
    for cat in by_category:
        by_category[cat].sort(key=lambda m: heat_score(m), reverse=True)

    selected = []
    # 第一轮：每个品类取 1 篇，保证品类覆盖
    cats = list(by_category.keys())
    for cat in cats:
        if by_category[cat]:
            selected.append(by_category[cat].pop(0))
        if len(selected) >= top_n:
            return selected[:top_n]

    # 第二轮：从剩余素材中按品类轮询补取，直到达到 top_n 或素材耗尽
    # 收集所有剩余素材，按热度全局排序后补足
    remaining = []
    for cat in cats:
        remaining.extend(by_category[cat])
    remaining.sort(key=lambda m: heat_score(m), reverse=True)
    for m in remaining:
        if len(selected) >= top_n:
            break
        selected.append(m)

    return selected[:top_n]


def _build_aggregated_error(
    segments: list[dict],
    failure_details: list[dict],
    min_segments: int = MIN_VALID_SEGMENTS,
    account_hint: str | None = None,
) -> LLMError:
    """根据并发失败的 failure_details 聚合错误信息，构建 LLMError。

    策略：
    - 若同一 error_type 出现次数 >= 总失败数的 2/3，认为这是根因，
      错误消息中明确指出根因类型和示例，便于运维直接定位
      （例：6 条全部 LLMAuthError → 明确报鉴权失败而非"段数不足"）；
    - 若存在 AI 服务**账号级**错误（余额不足 / 鉴权失败，T00582），返回 LLMAccountError：
      消息给出明确动作指引，且 workflow_scheduler 据此跳过步骤重试（重试无效）；
    - 否则回退到笼统的"段数不足"消息，但附带 failure_details 供 workflow_step 展示

    始终把完整 failure_details 附加到 LLMError.failure_details 属性，
    供 workflow_scheduler._run_step 在 failed 状态下写入 workflow_step.result。

    Args:
        min_segments: 动态有效段数下限（素材稀缺时降级，默认 MIN_VALID_SEGMENTS）
        account_hint: 账号级错误的运维指引（见 account_error_hint），非账号级为 None
    """
    base_msg = (
        f"有效改写段数 {len(segments)} < {min_segments}，无法生成节目"
    )

    if account_hint:
        # 账号级错误（余额不足 / 鉴权失败）：给出明确动作指引，且调度器不重试
        return LLMAccountError(
            f"{account_hint}（有效改写段数 {len(segments)} < {min_segments}，"
            f"已中止剩余素材的改写以避免无意义调用）",
            failure_details=failure_details or [{
                "stage": "account_error",
                "error_type": "LLMAccountError",
                "error_message": account_hint,
            }],
        )

    if not failure_details:
        # 无单条素材失败（如素材总量不足选不够 top_n），构造诊断摘要写入 workflow_step.result
        # 否则 result 为 NULL，前端详情页无法展示失败原因
        return LLMError(base_msg, failure_details=[{
            "stage": "insufficient_segments",
            "error_type": "InsufficientSegments",
            "error_message": base_msg,
        }])

    # 统计 error_type 分布，识别主导错误
    from collections import Counter
    type_counter = Counter(d["error_type"] for d in failure_details)
    most_common_type, most_common_count = type_counter.most_common(1)[0]
    threshold = max(2, len(failure_details) * 2 // 3)

    if most_common_count >= threshold:
        # 同类型错误占主导：透传根因类型 + 代表性错误消息
        representative = next(
            d for d in failure_details if d["error_type"] == most_common_type
        )
        msg = (
            f"有效改写段数 {len(segments)} < {min_segments}，"
            f"根因：{most_common_count}/{len(failure_details)} 条素材"
            f"因 {most_common_type} 失败"
            f"（示例: {representative['error_message'][:200]}）"
        )
    else:
        # 错误类型分散：保留笼统消息，详情见 failure_details
        type_summary = ", ".join(
            f"{t}={c}" for t, c in type_counter.most_common()
        )
        msg = f"{base_msg}（失败分布: {type_summary}）"

    return LLMError(msg, failure_details=failure_details)


def _assemble_script(
    segments: list[dict],
    rate_multiplier: float = 1.0,
    intro_text: str = None,
    outro_text: str = None,
    inject_date: bool | None = None,
    channel_type: str | None = None,
) -> dict:
    """组装整稿（开场白 + 改写正文 + 结尾）。

    Args:
        segments: 改写后的分段列表 [{seq, title, content, ...}]
        rate_multiplier: TTS 实际语速倍率（如 1.5 = 1.5 倍速），
            用于校正估算时长，避免与实际 TTS 输出时长偏差过大
        intro_text: 频道级开场白，None 则用默认 INTRO_TEXT
        outro_text: 频道级结尾，None 则用默认 OUTRO_TEXT
        inject_date: 是否注入"今天是X月X日"时效播报。None 时按 channel_type
            兜底（course/资料类频道默认不注入以保持讲解连贯性）；显式传入优先。
        channel_type: 频道类型（news/course/audiobook），用于 inject_date 兜底判断。

    Returns:
        {full_text, segments_json, total_words, estimated_duration}
    """
    # 频道级文案优先，回退到默认 INTRO_TEXT/OUTRO_TEXT
    effective_intro = intro_text if intro_text else INTRO_TEXT
    effective_outro = outro_text if outro_text else OUTRO_TEXT

    # 开场白动态注入今日日期：替换 {date_placeholder} 为"今天是7月15日星期三"
    # 频道自定义文案也可使用 {date_placeholder} 占位符享受日期注入
    # 兜底：频道文案不含占位符时前置日期，确保所有频道都有日期播报
    # 课程/资料类频道（inject_date=False）不注入日期：课程稿是稳定的教学内容，
    # "今天是X月X日"的时效播报反而破坏讲解连贯性
    today = datetime.now()
    weekdays = ["星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日"]
    date_str = f"今天是{today.month}月{today.day}日{weekdays[today.weekday()]}"
    # inject_date 决定逻辑：显式传入优先；未传(None)时按频道类型兜底，
    # 避免未来调用方忘记传 False 导致 course 稿件被错误注入日期播报
    effective_inject_date = (
        inject_date if inject_date is not None
        else (channel_type not in _COURSE_CHANNEL_TYPES)
    )
    if effective_inject_date:
        if "{date_placeholder}" in effective_intro:
            effective_intro = effective_intro.replace("{date_placeholder}", date_str)
        else:
            # 频道自定义 intro_prompt 未声明占位符，前置日期作为兜底
            effective_intro = f"{date_str}，{effective_intro}"

    # 实际播报速率 = 基础语速 × 倍率（如 210 × 1.5 = 315 字/分）
    actual_words_per_min = WORDS_PER_MINUTE * rate_multiplier

    # 开场白与结尾作为独立分段，便于 TTS 单独合成与时长控制
    # 时长按实际字数 + 实际语速估算
    intro_duration = int(len(effective_intro) / actual_words_per_min * 60)
    intro_segment = {
        "seq": 1,
        "title": "开场白",
        "content": effective_intro,
        "start_sec": 0,
        "end_sec": intro_duration,
        "material_ids": [],
    }

    body_segments = []
    # 正文段 seq 从 2 开始，衔接开场白
    current_sec = intro_duration
    for idx, seg in enumerate(segments, start=2):
        # 每段时长按实际字数 + 实际语速估算，避免 LLM 返回的 estimated_duration 不准
        seg_words = len(seg.get("content", ""))
        duration = int(seg_words / actual_words_per_min * 60) if seg_words else seg.get("estimated_duration", 90)
        body_segments.append(
            {
                "seq": idx,
                "title": seg["title"],
                "content": seg["content"],
                "start_sec": current_sec,
                "end_sec": current_sec + duration,
                "material_ids": [seg["material_id"]],
                # 封面图：小程序文稿页每段顶部展示，无图时小程序自然降级
                "cover_url": seg.get("cover_url"),
            }
        )
        current_sec += duration

    outro_duration = int(len(effective_outro) / actual_words_per_min * 60)
    outro_segment = {
        "seq": len(segments) + 2,
        "title": "结尾",
        "content": effective_outro,
        "start_sec": current_sec,
        "end_sec": current_sec + outro_duration,
        "material_ids": [],
    }

    all_segments = [intro_segment] + body_segments + [outro_segment]

    # T00627：**末道防御清洗**——落库前统一清洗每个分段（含开场白/结尾）。
    # 为什么需要：开场白/结尾来自用户手填的频道提示词、正文来自 LLM，两条来源都可能
    # 残留 Markdown 与星号变体（全角＊、※、装饰星等，TTS 会念「星号」）；
    # 此前清洗只在 LLM 解析路径，手填文案与历史脏数据会漏过（实测 8 月稿即如此）。
    # 清洗后的文本才参与 full_text 拼接与字数/时长统计，保证「库里的稿子 = 送 TTS 的文本」。
    for _seg in all_segments:
        _seg["content"] = strip_markdown_residue(_seg.get("content") or "")

    # 拼接完整稿件文本，用于全文检索与人工审阅
    full_text = "\n\n".join(s["content"] for s in all_segments)
    total_words = sum(len(s["content"]) for s in all_segments)
    # 总时长按实际语速估算，与 TTS 实际输出对齐
    estimated_duration = int(total_words / actual_words_per_min * 60)

    return {
        "full_text": full_text,
        "segments_json": all_segments,
        "total_words": total_words,
        "estimated_duration": estimated_duration,
    }


def _parse_material_ids(raw: str | None) -> list[int] | None:
    """解析 manual 选题策略的素材 ID 列表（JSON 数组文本）。

    返回归一化的 int 列表；空/非法输入返回 None（manual 退化为空选）。
    """
    if not raw or not raw.strip():
        return None
    try:
        data = json.loads(raw)
    except (ValueError, TypeError):
        logger.warning("manual_material_ids 解析失败，非 JSON: {}", raw[:80])
        return None
    if not isinstance(data, list):
        return None
    ids: list[int] = []
    for x in data:
        try:
            ids.append(int(x))
        except (ValueError, TypeError):
            continue
    return ids or None


def _material_to_public_dict(r) -> dict:
    """ORM Material 行 → 改写流程使用的公开 dict（与 _fetch_materials 保持一致）。"""
    return {
        "id": r.id,
        "source": r.source,
        "source_type": r.source_type,
        "title": r.title,
        "content": r.content,
        "url": r.url,
        "published_at": r.published_at,
        "category": r.category,
        "workflow_id": r.workflow_id,
        # 封面图透传到 segment，小程序文稿页按段展示
        "cover_url": r.cover_url,
    }


async def _fetch_materials(
    date_str: str, channel_id: int = None, material_lookback_days: int = None,
    strategy: str = "heat",
) -> list[dict]:
    """查询当日 pending 素材，当日不足 SELECT_MIN_N 条时回溯最近 N 天。

    N 的优先级：频道显式配置的 material_lookback_days > 按入库频率动态计算
    （_calc_dynamic_fallback_days）：
    - 频道已配置 material_lookback_days（>0）：直接使用该天数放宽选材时间范围，
      从上游扩展时间跨度获取更多素材，避免依赖 stitch 的 BGM/静音补足凑短节目
    - 未配置时（None）：按频道入库频率动态计算
      - 高频道道（≥5 天/周有入库）：3 天回溯，避免拉入过旧素材
      - 中频道道（2-4 天/周）：7 天回溯，覆盖周末场景
      - 低频道道（0-1 天/周）：14 天回溯，避免无素材可用

    按 crawled_at 当日筛选，避免历史积压素材混入当日节目。
    status=pending 确保不重复消费已被选题的素材。
    回溯阈值取 SELECT_MIN_N 而非 0：RSS 源稀疏日即使爬到 1-2 条，
    也常不足 MIN_VALID_SEGMENTS=3，提前回溯避免工作流必然失败。
    channel_id 非空时严格按本频道过滤，确保各频道素材互不交叉；
    为空时（全局工作流）查询全部 pending 素材。

    重要：已配置 rss_sources/keywords 的专门频道不再回退到 channel_id IS NULL 的
    历史遗留素材。历史遗留素材未经过频道 RSS 白名单和关键词过滤，混入会绕过
    频道级数据隔离（曾导致"主机游戏"频道消费 36氪/人民网等非游戏素材的 bug）。
    专门频道 RSS 不可达时让工作流显式失败，由运维介入修复源配置，
    而非用不相关内容掩盖问题。
    """
    # 业务范围扩展：outline/manual 选题不按"当日 crawled_at"过滤，
    # 而是按频道 + status=pending 取全部素材（文档上传可能发生在非节目日），
    # 按 id 升序返回，供 outline 按章节顺序 / manual 按指定 ID 顺序选题。
    if strategy in ("outline", "manual"):
        async with AsyncSessionLocal() as session:
            stmt = select(Material).where(Material.status == MaterialStatus.pending)
            if channel_id is not None:
                stmt = stmt.where(Material.channel_id == channel_id)
            stmt = stmt.order_by(Material.id.asc())
            result = await session.execute(stmt)
            rows = list(result.scalars().all())
        logger.info(
            "outline/manual 选题：取频道全部 pending 素材 {} 条（channel_id={}, strategy={}）",
            len(rows), channel_id, strategy,
        )
        return [_material_to_public_dict(r) for r in rows]

    async with AsyncSessionLocal() as session:
        day = date.fromisoformat(date_str)
        start = datetime.combine(day, datetime.min.time())
        end = datetime.combine(day, datetime.max.time())

        stmt = select(Material).where(
            Material.status == MaterialStatus.pending,
            Material.crawled_at >= start,
            Material.crawled_at <= end,
        )
        # 频道级严格隔离：channel_id 非空时仅查本频道素材，不再 OR channel_id IS NULL
        # 历史遗留 NULL 素材只允许被全局工作流（channel_id=None）消费，
        # 避免绕过专门频道的 rss_sources 白名单与 keywords 过滤造成跨频道污染
        if channel_id is not None:
            stmt = stmt.where(Material.channel_id == channel_id)
        result = await session.execute(stmt)
        rows = list(result.scalars().all())

        # 当日 pending 素材不足时，按"配置优先、动态兜底"的回溯天数放宽选材时间范围
        # 场景：RSS 源周末/夜间/稀疏日，单日仅 1-2 条素材，
        # 改写后段数 < MIN_VALID_SEGMENTS 必然失败，提前回溯兜底
        # 优先使用频道显式配置的 material_lookback_days（运营可在频道编辑页设定），
        # 未配置时回退到按频道入库频率动态计算的 _calc_dynamic_fallback_days（3/7/14 天）
        if material_lookback_days is not None and material_lookback_days > 0:
            fallback_days = material_lookback_days
        else:
            fallback_days = await _calc_dynamic_fallback_days(channel_id)
        if len(rows) < SELECT_MIN_N and fallback_days > 0:
            fb_start = datetime.combine(
                day - timedelta(days=fallback_days), datetime.min.time()
            )
            existing_ids = {r.id for r in rows}
            fb_stmt = select(Material).where(
                Material.status == MaterialStatus.pending,
                Material.crawled_at >= fb_start,
                Material.crawled_at < start,
            )
            # 回溯也按本频道严格过滤，不回退 NULL 历史遗留素材，保持与当日查询一致
            # 历史遗留 NULL 素材绕过频道 rss_sources/keywords 过滤，混入会造成跨频道污染
            if channel_id is not None:
                fb_stmt = fb_stmt.where(Material.channel_id == channel_id)
            fb_stmt = fb_stmt.order_by(Material.crawled_at.desc())
            fb_result = await session.execute(fb_stmt)
            fb_rows = [r for r in fb_result.scalars().all() if r.id not in existing_ids]
            if fb_rows:
                rows.extend(fb_rows)
                logger.warning(
                    '当日 {} pending 素材不足（{} < {}），回溯最近 {} 天补 {} 条，合计 {} 条（channel_id={}）',
                    date_str, len(existing_ids), SELECT_MIN_N,
                    fallback_days, len(fb_rows), len(rows),
                    channel_id,
                )

        # ORM 对象转 dict，便于热度计算与并发传递
        # 注：schema 未含 source_authority 字段，heat_score 内部默认 0.5
        return [_material_to_public_dict(r) for r in rows]


async def _calc_dynamic_fallback_days(channel_id: int | None) -> int:
    """按频道近 7 天入库频率动态计算回溯天数。

    策略：
    - 高频道道（≥5 天有入库）：3 天（素材充足，小回溯即可）
    - 中频道道（2-4 天有入库）：7 天（默认值，覆盖周末场景）
    - 低频道道（0-1 天有入库）：14 天（扩大回溯，避免无素材可用）

    channel_id 为 None 时（全局工作流）使用默认值 7。

    实现细节：用 func.date(crawled_at) 去重日期，统计近 7 天有入库的天数。
    不查 pending 状态：入库频率反映 RSS 源活跃度，与素材是否已被消费无关。
    """
    if channel_id is None:
        return FALLBACK_DAYS

    try:
        today = date.today()
        week_ago = datetime.combine(today - timedelta(days=7), datetime.min.time())
        async with AsyncSessionLocal() as session:
            stmt = (
                select(func.date(Material.crawled_at))
                .where(
                    Material.channel_id == channel_id,
                    Material.crawled_at >= week_ago,
                )
                .group_by(func.date(Material.crawled_at))
            )
            result = await session.execute(stmt)
            distinct_days = len(result.all())

        if distinct_days >= 5:
            return 3
        if distinct_days >= 2:
            return FALLBACK_DAYS
        return 14
    except Exception as e:
        # 查询失败时回退到默认值，避免影响主流程
        logger.warning(
            "动态 FALLBACK_DAYS 查询失败 channel_id={}: {}，使用默认值 {}",
            channel_id, e, FALLBACK_DAYS,
        )
        return FALLBACK_DAYS


async def _fetch_channel_prompts(channel_id: int) -> dict:
    """查询频道级提示词与配置。空值字段返回 None，由调用方回退默认值。

    Args:
        channel_id: 频道 ID

    Returns:
        {name, description, intro_prompt, outro_prompt, constraint_prompt,
         rewrite_template, enable_thinking_question, material_lookback_days}
        频道不存在或字段为空时对应值为 None
    """
    from app.models import Channel
    async with AsyncSessionLocal() as session:
        ch = await session.get(Channel, channel_id)
        if ch is None:
            return {
                "name": None,
                "description": None,
                "intro_prompt": None,
                "outro_prompt": None,
                "constraint_prompt": None,
                "rewrite_template": None,
                "enable_thinking_question": None,
                "material_lookback_days": None,
                "selection_strategy": None,
                "manual_material_ids": None,
                "channel_type": None,
                "min_duration_sec": None,
            }
        return {
            "name": ch.name,
            "description": ch.description,
            "intro_prompt": ch.intro_prompt,
            "outro_prompt": ch.outro_prompt,
            "constraint_prompt": ch.constraint_prompt,
            "rewrite_template": ch.rewrite_template,
            # None=默认开启，0=关闭，1=开启；统一转为 bool
            "enable_thinking_question": ch.enable_thinking_question != 0,
            # None=未配置，rewriter 回退到 _calc_dynamic_fallback_days 的动态值
            "material_lookback_days": ch.material_lookback_days,
            # 业务范围扩展：选题策略（None=heat 兼容），manual 的素材 ID 列表
            "selection_strategy": ch.selection_strategy,
            "manual_material_ids": _parse_material_ids(ch.manual_material_ids),
            # 频道类型（news/course/audiobook）：course 自动套用课程模板与课程文案
            "channel_type": ch.channel_type,
            # 频道级时长保底（秒）：非空时覆盖全局目标时长，驱动自动扩稿（T00914 A1）
            "min_duration_sec": ch.min_duration_sec,
        }


def _filter_audiobook_sources(materials: list[dict], min_segments: int = 3) -> list[dict]:
    """T00914 C10：audiobook 频道（讲书稿模式）书源隔离。

    讲书稿模式下频道素材池的 `source` 统一等于书名（book_pool 的 book_key＝source）。
    以出现章节数最多的 source 作为"当前书"锚，剔除外链/书外素材（报告实测混入
    culture.people.com.cn 的文化节目《大敦煌》《非来不可》即因此串味）。
    锚定不唯一或剔除后不足 min_segments 时降级保留（不阻断工作流），仅告警。
    """
    if not materials:
        return materials
    counts: dict[str, int] = {}
    for m in materials:
        counts[m.get("source")] = counts.get(m.get("source"), 0) + 1
    if len(counts) <= 1:
        return materials
    # 锚：章节数最多的 source；并列时不可靠，直接降级保留
    top = sorted(counts.items(), key=lambda kv: kv[1], reverse=True)
    if len(top) > 1 and top[0][1] == top[1][1]:
        logger.warning("[书源隔离] 书名锚不唯一 {}，降级不过滤", dict(top[:2]))
        return materials
    anchor, _anchor_n = top[0]
    filtered = [m for m in materials if m.get("source") == anchor]
    if len(filtered) < min_segments:
        logger.warning("[书源隔离] 锚定《{}》后仅剩 {}/<{} 段，降级保留原始素材池",
                       anchor, len(filtered), min_segments)
        return materials
    dropped = [m.get("title") or m.get("source") for m in materials if m.get("source") != anchor]
    logger.warning("[书源隔离] 剔除 {} 条书外素材（锚定书名《{}》，剩余 {} 条）: {}",
                   len(materials) - len(filtered), anchor, len(filtered), dropped[:10])
    return filtered


async def _filter_materials_by_relevance(
    materials: list[dict], channel_name: str, channel_description: str,
    channel_type: str | None = None,
) -> list[dict]:
    """AI 相关性筛选：批量判断素材是否与频道主题相关。

    作为关键词过滤的第二道防线，处理关键词无法覆盖的语义相关性。
    批量调用 LLM（一次传全部素材的 title+summary），返回相关素材 ID 列表。
    筛选失败时降级为全部保留（不阻断工作流），仅记录 warning。

    Args:
        materials: 待筛选的素材列表（dict 含 id/title/summary）
        channel_name: 频道名称（如"娱乐焦点"）
        channel_description: 频道描述（如"影视、音乐、明星动态与文娱产业资讯"）
        channel_type: 频道类型；course 使用课程编辑口径（同一门课程/知识体系），
            避免用新闻审核口径误杀课程章节或放入泛资讯

    Returns:
        相关素材列表（原 dict 列表的子集）
    """
    if not materials or not channel_name:
        return materials

    # 构造批量筛选 prompt：一次调用判断所有素材，节省 AI 预算
    # 使用 content 前 100 字作为摘要（_fetch_materials 返回的 dict 无 summary 字段）
    items_text = "\n".join(
        f"[{i}] 标题：{m['title']}\n    摘要：{(m.get('content') or '')[:100]}"
        for i, m in enumerate(materials)
    )

    if channel_type in _COURSE_CHANNEL_TYPES:
        role = "课程编辑"
        criteria = (
            "素材必须属于频道描述的同一门课程/同一知识体系，且能作为该课程的一节"
            "知识点展开；同一文档/同一讲义的章节优先保留。仅有宽泛关联、属于其他课程、"
            "其他主题的泛资讯（新闻、产品促销、论坛闲聊）一律判为不相关。"
        )
    else:
        role = "新闻频道内容审核员"
        criteria = "素材核心内容应与频道主题直接相关，边缘关联不算。"

    prompt = f"""你是{role}。请判断以下素材是否与频道主题相关。

频道名称：{channel_name}
频道描述：{channel_description or ''}

待审核素材：
{items_text}

请仅返回相关素材的序号（方括号中的数字），以 JSON 数组格式输出。
判断标准：{criteria}
仅输出 JSON 数组本身，不要任何解释。

示例输出：[0, 2, 5]"""

    try:
        resp = await _call_llm(prompt)
        # 解析 LLM 返回的相关序号
        # 提取 JSON 数组（LLM 可能包裹在 markdown 中）
        match = re.search(r'\[[\d\s,]*\]', resp)
        if not match:
            logger.warning("AI 相关性筛选返回格式异常，降级全部保留: {}", resp[:200])
            return materials

        raw_indices = json.loads(match.group())
        # 保序去重 + 类型检查 + 越界过滤：LLM 可能返回重复序号或非整数值
        seen = set()
        relevant = []
        for i in raw_indices:
            if isinstance(i, int) and 0 <= i < len(materials) and i not in seen:
                seen.add(i)
                relevant.append(materials[i])

        if len(relevant) < len(materials):
            skipped_titles = [
                m["title"][:40] for i, m in enumerate(materials) if i not in seen
            ]
            logger.info(
                "AI 相关性筛选：{} → {} 条（筛除 {} 条不相关：{}）",
                len(materials), len(relevant), len(materials) - len(relevant),
                skipped_titles,
            )

        # 筛选后不足 SELECT_MIN_N 时保留全部（降级策略，不阻断工作流）
        if len(relevant) < SELECT_MIN_N:
            logger.warning(
                "AI 筛选后仅 {} 条 <{}，降级保留全部素材",
                len(relevant), SELECT_MIN_N,
            )
            return materials

        return relevant
    except Exception as e:
        # AI 筛选失败时降级为全部保留，不阻断工作流
        logger.warning("AI 相关性筛选异常，降级全部保留: {}", e)
        return materials


async def rewrite(workflow_id: str, date_str: str, channel_id: int = None) -> dict:  # NOSONAR
    """改写主入口（LLD 5.3）。

    整合目标时长 + TTS 实际语速，动态反算每段字数要求，注入 prompt。
    channel_id 非空时使用频道级提示词，空值字段回退默认值。

    Args:
        workflow_id: 工作流 ID，用于关联稿件与回溯
        date_str: 日期字符串（如 "2026-07-08"），筛选当日素材
        channel_id: 频道 ID，用于读取频道级提示词

    Returns:
        {"script_id": N, "segments": 6, "total_words": 2100}

    Raises:
        LLMError: 有效改写段数 < 3，无法生成节目
    """
    logger.info("改写启动 workflow_id={} date={} channel_id={}", workflow_id, date_str, channel_id)

    # 记录本轮改写开始前的字数重试计数器快照
    # 用于在 rewrite 结束时计算本轮触发率/改善率，单次工作流粒度的即时反馈
    # _WORD_COUNT_RETRY_STATS 是模块级累计计数器，差值即本轮贡献
    _stats_before = dict(_WORD_COUNT_RETRY_STATS)

    # 0. 占位符前置检测：避免无效 API key 浪费重试配额
    # 若 .env 未替换占位符或前端未配置真实 key，立即抛出明确错误
    if _is_placeholder_api_key(settings.LLM_API_KEY):
        masked = settings.LLM_API_KEY[:8] + "***" if settings.LLM_API_KEY else "(空)"
        raise LLMError(
            f"LLM_API_KEY 未配置或仍为占位符（当前值: {masked}），"
            f"请在 .env 文件或前端 AI 配置页填入真实 API Key",
            non_retryable=True,
        )

    # 0.3 读取频道级提示词（channel_id 为空或字段为空时，回退默认值）
    channel_prompts = None
    channel_type = None
    if channel_id:
        channel_prompts = await _fetch_channel_prompts(channel_id)
        channel_type = channel_prompts.get("channel_type")
        # T5 业务范围扩展：course 频道自动套用课程模板与课程开场/结尾文案
        # 频道显式设置的 rewrite_template/intro_prompt/outro_prompt 优先级最高，
        # 仅当频道未显式覆盖且 channel_type=course 时启用课程默认
        channel_prompts["rewrite_template"] = _resolve_rewrite_template(
            channel_prompts.get("rewrite_template"), channel_type
        )
        if channel_type in _COURSE_CHANNEL_TYPES:
            if not channel_prompts.get("intro_prompt"):
                # 课程默认开场文案缺失时降级为空（_assemble_script 回退默认 INTRO_TEXT）
                channel_prompts["intro_prompt"] = _safe_load_prompt_file(_COURSE_INTRO_FILE)
            if not channel_prompts.get("outro_prompt"):
                channel_prompts["outro_prompt"] = _safe_load_prompt_file(_COURSE_OUTRO_FILE)
        logger.info(
            "频道提示词 channel_id={} type={} intro={} outro={} template={} strategy={}",
            channel_id, channel_type,
            bool(channel_prompts["intro_prompt"]),
            bool(channel_prompts["outro_prompt"]),
            bool(channel_prompts["rewrite_template"]),
            channel_prompts.get("selection_strategy"),
        )
    # 选题策略：None/空 → heat（存量兼容）；outline=文档章节顺序；manual=指定 ID
    selection_strategy = (channel_prompts or {}).get("selection_strategy") or "heat"
    # 章节顺序守卫（T01010 对标得到听书稿·主体结构）：outline 选题是听书“单本分集
    # 连载”的顺序保证——_fetch_materials/_select_top_materials 的 outline 分支均按
    # 素材 id 升序（=文档章节顺序），book_part_planner 的上/中/下篇切分与篇间衔接
    # 依赖该顺序；误配 heat 会按品类热度打散章节序，篇章结构全乱。策略是运营可配
    # 字段，不强制改写，大声告警提示修正
    if channel_type in _AUDIOBOOK_CHANNEL_TYPES and selection_strategy not in ("outline", "manual"):
        logger.warning(
            "[听书编排] audiobook 频道 selection_strategy={} 不保证章节顺序，"
            "分集上/中/下篇可能乱序，建议将该频道选题策略改为 outline",
            selection_strategy,
        )

    # 0.5 读取目标时长 + TTS 语速倍率，反算每段目标字数
    # 数学关系：总字数 = 目标时长 × 基础语速 × 倍率 / 60
    # 用户调整目标时长或 TTS 语速时，自动协同调整稿件字数
    # 频道级 min_duration_sec 优先：audiobook 等频道需更长篇幅驱动自动扩稿，
    # 无频道级配置时回退全局目标时长，二者都收敛到 180~1800s 安全区间
    channel_min_sec = resolve_channel_min_duration_sec(
        channel_type, (channel_prompts or {}).get("min_duration_sec")
    )
    target_sec = channel_min_sec or _get_target_duration_sec()
    target_sec = max(_MIN_CHANNEL_DURATION, min(_MAX_CHANNEL_DURATION, int(target_sec)))
    rate_multiplier = _get_rate_multiplier()
    target_segments, words_per_segment = _calc_segment_words(target_sec, rate_multiplier)
    segment_duration = int(words_per_segment / (WORDS_PER_MINUTE * rate_multiplier) * 60)
    logger.info(
        "时长/字数联动 target_sec={} rate={} 目标段数={} 每段字数={} 每段时长={}s",
        target_sec, rate_multiplier, target_segments, words_per_segment, segment_duration,
    )

    # 1. 拉取当日 pending 素材（频道级隔离：channel_id 非空时仅查本频道素材）
    # 频道显式配置 material_lookback_days 时优先使用，否则 rewriter 动态计算回溯天数
    material_lookback_days = (
        channel_prompts.get("material_lookback_days") if channel_prompts else None
    )
    materials = await _fetch_materials(
        date_str, channel_id, material_lookback_days=material_lookback_days,
        strategy=selection_strategy,
    )
    logger.info(
        "当日 pending 素材 {} 条（channel_id={} lookback={}）",
        len(materials), channel_id, material_lookback_days,
    )

    # T00914 C10：audiobook 频道书源隔离——按 source 锚定当前书书名，剔除书外素材。
    # 须在空判断前执行：外链混入可能导致素材全为书外内容，提前告警更利于定位根因
    if channel_type in _AUDIOBOOK_CHANNEL_TYPES:
        materials = _filter_audiobook_sources(materials, MIN_VALID_SEGMENTS)

    # T05753：课程频道素材源守卫 + 单文档隔离。须早于空判断与选题：
    # 先拦下“全是 RSS 新闻”的错配素材池（快速失败并提示上传课程文档），
    # 再避免多份讲义在同一期里混讲。
    if channel_type in _COURSE_CHANNEL_TYPES and materials:
        materials = _filter_course_materials_by_source_type(materials)
        materials = _filter_course_document_sources(materials, MIN_VALID_SEGMENTS)

    if not materials:
        # 查询 material 表诊断信息，帮助定位根因
        # 按 channel_id 过滤统计，避免全局数字误导（不同频道素材互不交叉，
        # 全局 pending 数与当前频道无关，会误导用户以为有素材可用）
        # 场景：爬虫从未成功、RSS 源全部不可达、数据库被重置、素材状态被批量修改
        async with AsyncSessionLocal() as session:
            total_stmt = select(func.count(Material.id))
            status_stmt = (
                select(Material.status, func.count(Material.id))
                .group_by(Material.status)
            )
            if channel_id is not None:
                total_stmt = total_stmt.where(Material.channel_id == channel_id)
                status_stmt = status_stmt.where(Material.channel_id == channel_id)
            total_count = await session.scalar(total_stmt)
            status_rows = (await session.execute(status_stmt)).all()
            status_dist = dict(status_rows) if status_rows else {}
            # 2026-12-25：pending 存在但全部早于回溯窗口时，明确点出"有积压但过期"
            # 的真实原因（旧文案让人误以为素材表完全为空，掩盖了采集长期失败）
            latest_pending_at = None
            if int(status_dist.get("pending", 0) or 0) > 0:
                lp_stmt = select(func.max(Material.crawled_at)).where(
                    Material.status == MaterialStatus.pending.value
                )
                if channel_id is not None:
                    lp_stmt = lp_stmt.where(Material.channel_id == channel_id)
                latest_pending_at = await session.scalar(lp_stmt)
        channel_hint = f"频道 channel_id={channel_id} " if channel_id is not None else "全局"
        # 实际回溯天数优先取频道显式配置，否则复用动态计算（3/7/14 天三档）
        # 错误消息需与实际选材行为一致，避免误导运维
        actual_fallback_days = (
            material_lookback_days
            if (material_lookback_days is not None and material_lookback_days > 0)
            else await _calc_dynamic_fallback_days(channel_id)
        )
        stale_hint = ""
        if latest_pending_at is not None:
            stale_hint = (
                f"注意：本频道有 {status_dist.get('pending', 0)} 条 pending 素材，"
                f"但均早于回溯窗口（最近入库 {latest_pending_at}），疑似爬虫长期未采集到"
                f"本频道的新素材，请优先检查该频道 RSS 源白名单/关键词与爬虫步骤结果。"
            )
        raise LLMError(
            f"当日 {date_str} 无 pending 素材（回溯 {actual_fallback_days} 天亦无），"
            f"无法改写。{channel_hint}material 表共 {total_count} 条，"
            f"状态分布: {status_dist or '空表'}。{stale_hint}"
            f"请检查爬虫是否正常运行、RSS 源配置是否可达",
            non_retryable=True,
        )

    # 2. 选题：按策略分支（heat=品类热度 / outline=文档章节顺序 / manual=指定 ID）
    # 选题数跟随目标段数：目标时长抬高段数后若仍固定取 SELECT_TOP_N=10 条素材，
    # 长节目（30 分钟档）会在素材侧被卡死，只能靠单段超字数硬凑
    selected = _select_top_materials(
        materials, top_n=max(SELECT_TOP_N, target_segments),
        strategy=selection_strategy,
        manual_ids=channel_prompts.get("manual_material_ids") if channel_prompts else None,
    )
    logger.info("选题 {} 条（策略={}）", len(selected), selection_strategy)

    # T05753：课程段序与大纲锚定。heat 会按品类热度打散章节，必须回到同源
    # 文档的 id 顺序；同时对运营误配 heat 的课程频道大声告警（不强行改配置）。
    if channel_type in _COURSE_CHANNEL_TYPES:
        selected = _order_course_materials(selected, selection_strategy)
        if selection_strategy == "heat":
            logger.warning(
                "[课程编排] course 频道 selection_strategy=heat，主题与章节可能跳脱；"
                "建议改为 outline（按讲文章节顺序选题）"
            )
        # 课程必须覆盖全部选中章节：默认按目标时长算出的段数（600s≈9 段）
        # 会截掉第 10 章。课程频道改用“章节数即段数”，每段字数按总字数重新均分；
        # 否则即使 10 章全部改写成功，4.5 节也会按 target_segments 截断末章。
        if len(selected) > target_segments:
            target_segments = len(selected)
            course_body_words = max(
                300,
                _calc_target_words(target_sec, rate_multiplier)
                - len(INTRO_TEXT) - len(OUTRO_TEXT),
            )
            words_per_segment = max(200, int(course_body_words / target_segments))
            segment_duration = int(
                words_per_segment / (WORDS_PER_MINUTE * rate_multiplier) * 60
            )
            logger.info(
                "[课程编排] 选中 {} 章，目标段数调整为 {}，每段字数={} 段时长={}s",
                len(selected), target_segments, words_per_segment, segment_duration,
            )

    # 2.3 AI 相关性筛选：批量判断选题素材是否与频道主题相关
    # 作为关键词过滤的第二道防线，处理关键词无法覆盖的语义相关性
    # 筛选失败时降级为全部保留（不阻断工作流）
    # 业务范围扩展：outline/manual 为结构化资料场景，按大纲/指定顺序选题，跳过新闻语义的相关性筛选
    if channel_prompts and channel_prompts.get("name") and selection_strategy == "heat":
        selected = await _filter_materials_by_relevance(
            selected,
            channel_prompts["name"],
            channel_prompts.get("description") or "",
            channel_type=channel_type,
        )
        logger.info("AI 相关性筛选后剩余 {} 条", len(selected))

    # 2.4 动态段数下限：素材稀缺时降级允许生成短节目，而非直接失败（R23 自动调整 / R110 自动降级）
    # 场景：低频频道（如主机游戏/教育资讯）周末或 RSS 源稀疏日，回溯期内 pending 素材
    # 仍不足 MIN_VALID_SEGMENTS=3，原逻辑直接 raise 导致工作流必然失败
    # 策略：有效下限 = min(配置下限, 实际选题数)，至少 1 段保证节目可生成
    # 后续 duration 下限校验（5.6）会记录字数不足警告，但不阻断短节目生成
    if selected:
        effective_min_segments = min(MIN_VALID_SEGMENTS, len(selected))
    else:
        effective_min_segments = MIN_VALID_SEGMENTS
    if effective_min_segments < MIN_VALID_SEGMENTS:
        logger.warning(
            '选题数 {} < MIN_VALID_SEGMENTS={}，动态下调有效段数下限为 {} (channel_id={}, workflow_id={})，将生成较短节目',
            len(selected), MIN_VALID_SEGMENTS, effective_min_segments,
            channel_id, workflow_id,
        )

    # 2.5 关联素材到当前工作流并标记为 selected
    # 回溯选取的历史素材 workflow_id 可能为 NULL，需更新为当前工作流
    # 否则工作流详情页按 workflow_id 过滤素材列表会查不到数据
    selected_ids = [m["id"] for m in selected]
    if selected_ids:
        async with AsyncSessionLocal() as session:
            await session.execute(
                update(Material)
                .where(Material.id.in_(selected_ids))
                .values(workflow_id=workflow_id, status=MaterialStatus.selected.value)
            )
            await session.commit()
        logger.info("已关联 {} 条素材到 {}", len(selected_ids), workflow_id)

    # 3. 并发改写（Semaphore 限流 + return_exceptions 隔离单条失败）
    # 限制并发数避免瞬间打爆 LLM API 频率限制（AI_BUDGET_RATE_LIMIT_PER_MIN=20）
    # 无 Semaphore 时 10 条并发 + tenacity 重试会在 3s 内产生 30 次调用尝试，
    # 远超 20 次/分钟的频率预算，导致全部被 check_budget 拦截
    # 课程频道额外降为单并发 + 调用间隔：免费额度对突发并发极敏感，缺章代价高
    is_course_channel = channel_type in _COURSE_CHANNEL_TYPES
    llm_concurrency = (
        _COURSE_LLM_CONCURRENCY_LIMIT if is_course_channel else _LLM_CONCURRENCY_LIMIT
    )
    semaphore = asyncio.Semaphore(llm_concurrency)

    # 账号级错误（余额不足/鉴权失败）快速中止（T00582）：一条素材命中 402/401/403
    # 即停止剩余改写——这类错误重试与逐条重放均无意义，只会把同一个 402 打满
    # （实测：audiobook 频道 10 条素材 × 3 次步骤重试 = 30 次无效调用）
    abort_event = asyncio.Event()
    account_hints: list[str] = []

    # 风格多样性提示：按 selected 索引 i 作为 seq 号从 style_library 轮换选取
    # 用 selected 索引而非最终 segments seq：并发调用时 segments seq 不可预知，
    # 而 selected 索引稳定，保证单期内开场白/过渡词轮换不重复
    # total_segments 用 selected 长度，让 LLM 知道整期节目段数以控制循环周期
    from app.workflow.llm.style_library import get_style_hint
    channel_id_for_style = channel_id
    total_for_style = len(selected)

    # T00914 内容质量专项约束：仅 audiobook 频道注入书籍解读规则（防书外嫁接/新闻套话串味），
    # 其他频道不注入。quality_rule 在 _rewrite_one 里透传到 _build_prompt 追加到 prompt 最末。
    audiobook_quality_rule = None
    if channel_type in _AUDIOBOOK_CHANNEL_TYPES:
        # 以选中素材的 source（锚定书名）为唯一事实锚，注入书名与真实作者约束
        anchor_title = (selected[0].get("source") or "") if selected else ""
        audiobook_quality_rule = await _build_audiobook_quality_rule(channel_id, anchor_title)

    course_ctx_map: dict[int, dict] = {}
    if channel_type in _COURSE_CHANNEL_TYPES and selected:
        course_title = (channel_prompts or {}).get("name") or "本节课程"
        course_ctx_map = _build_course_context_map(selected, course_title)

    # T00626：讲书频道（audiobook）单本分集编排——按素材序列估算改写总量，
    # 自动划分 单集 / 上·下 / 上·中·下 并生成篇名、覆盖说明与衔接语，
    # 结果按 material_id 注入改写模板的 {book_title}/{part_label}/... 占位符。
    # 编排失败不阻断改写（降级为占位符空串）。
    book_ctx_map: dict = {}
    if channel_type == "audiobook" and selected:
        try:
            from app.services.book_part_planner import plan_book_parts
            _plan = plan_book_parts(selected, words_per_segment)
            book_ctx_map = _plan.get("assignments") or {}
            logger.info(
                "[讲书编排] 《{}》估算 {} 字 → {} 篇，覆盖 {} 条章节素材",
                _plan.get("book_title") or "(未识别)", _plan.get("total_words_estimate"),
                _plan.get("parts"), len(book_ctx_map),
            )
        except Exception as e:  # noqa: BLE001 — 编排仅影响提示词丰富度，不应阻断改写
            logger.warning("讲书分集编排失败（降级为空占位符）: {}", e)

    def _segment_quality_rule(m: dict, style_seq: int) -> str | None:
        """按频道类型选择段级质量约束：course 用本节位置规则，audiobook 用书稿规则。"""
        if channel_type in _COURSE_CHANNEL_TYPES:
            return _build_course_quality_rule(course_ctx_map.get(m.get("id")))
        return _append_audiobook_position_rule(
            audiobook_quality_rule, style_seq, total_for_style
        )

    async def _rewrite_one_with_limit(m: dict, style_seq: int) -> dict:
        # 账号级错误（余额不足/鉴权失败）中止：后续素材不再发起调用，
        # 避免 N 条素材把同一个 402/401 重复打满（T00582 实测 10 条 × 重试 3 次）
        if abort_event.is_set():
            raise LLMAccountError("账号级错误已触发中止，本素材未尝试改写")
        async with semaphore:
            # 课程频道逐章串行，并留出调用间隔，避免免费额度下的突发 429
            if is_course_channel:
                await asyncio.sleep(_COURSE_LLM_CALL_GAP_SEC)
            # 按 seq 号从 style_library 轮换选取开场白/过渡词/同义词提示
            style_hint = get_style_hint(channel_id_for_style, style_seq, total_for_style, channel_type)
            return await _rewrite_one(
                m,
                words_per_segment=words_per_segment,
                segment_duration=segment_duration,
                template_text=channel_prompts["rewrite_template"] if channel_prompts else None,
                constraint_text=channel_prompts["constraint_prompt"] if channel_prompts else None,
                enable_thinking_question=channel_prompts["enable_thinking_question"] if channel_prompts else True,
                style_hint=style_hint,
                book_context=book_ctx_map.get(m.get("id")),
                # course 按本节位置注入大纲/前后讲约束；audiobook 追加导论/收尾条款
                quality_rule=_segment_quality_rule(m, style_seq),
            )

    # enumerate 从 1 开始：seq=1 用开场白（intro），seq>=2 用过渡词（transition）
    tasks = [_rewrite_one_with_limit(m, i + 1) for i, m in enumerate(selected)]
    results = await asyncio.gather(*tasks, return_exceptions=True)

    # 4. 过滤失败项 + 敏感词扫描
    segments = []
    failure_details: list[dict] = []  # 记录每条素材失败原因，供 workflow_step 展示
    for i, (m, r) in enumerate(zip(selected, results)):
        if isinstance(r, SensitiveHitError):
            # 首次命中敏感词，带约束 prompt 二次重生成
            # style_hint 在敏感词重试时仍注入：保持风格一致性，避免重试产出与首版风格迥异
            try:
                style_hint = get_style_hint(channel_id_for_style, i + 1, total_for_style, channel_type)
                r = await _rewrite_one(
                    m,
                    words_per_segment=words_per_segment,
                    segment_duration=segment_duration,
                    retry_with_constraint=True,
                    template_text=channel_prompts["rewrite_template"] if channel_prompts else None,
                    constraint_text=channel_prompts["constraint_prompt"] if channel_prompts else None,
                    enable_thinking_question=channel_prompts["enable_thinking_question"] if channel_prompts else True,
                    style_hint=style_hint,
                    # 敏感词重试与首版同段同位置，quality_rule 保持一致
                    quality_rule=_segment_quality_rule(m, i + 1),
                )
                r = _clean_audiobook_segment_content(r, channel_type)
                segments.append({**r, "seq": len(segments) + 1})
            except Exception as e:
                logger.warning("素材 {} 二次改写失败: {}", m["id"], e)
                failure_details.append({
                    "material_id": m["id"],
                    "title": m["title"][:50],
                    "stage": "retry_with_constraint",
                    "error_type": type(e).__name__,
                    "error_message": str(e)[:300],
                })
        elif isinstance(r, Exception):
            # 其他异常（LLM 调用失败、JSON 解析失败等）跳过该条
            logger.warning("素材 {} 改写失败: {}", m["id"], r)
            if is_account_level_error(r):
                # 账号级错误（余额不足/鉴权失败）：记录指引并中止剩余素材改写
                hint = account_error_hint(r)
                account_hints.append(hint)
                abort_event.set()
            failure_details.append({
                "material_id": m["id"],
                "title": m["title"][:50],
                "stage": "initial_rewrite",
                "error_type": type(r).__name__,
                "error_message": str(r)[:300],
            })
        else:
            r = _clean_audiobook_segment_content(r, channel_type)
            segments.append({**r, "seq": len(segments) + 1})

    # 4.1 课程章节完整性守卫：并发改写中任何一章失败都会被 return_exceptions 静默跳过，
    # 只按 effective_min_segments 判断会导致 10 章丢 1 章仍算成功、后续承接全部错位。
    # 这里先按素材 id 找缺失章节并逐条补救一次；仍缺失则回滚素材状态并显式失败，
    # 绝不把缺章稿件落库。
    if channel_type in _COURSE_CHANNEL_TYPES and selected:
        present_ids = {s.get("material_id") for s in segments}
        missing = [m for m in selected if m.get("id") not in present_ids]
        if missing:
            logger.warning(
                "[课程编排] 检出 {} 章缺失，逐条补救: {}",
                len(missing), [m.get("id") for m in missing],
            )
            for m in missing:
                try:
                    idx = next(
                        i for i, x in enumerate(selected) if x.get("id") == m.get("id")
                    )
                    r = await _rewrite_one_with_limit(m, idx + 1)
                    r = _clean_audiobook_segment_content(r, channel_type)
                    segments.append({**r, "seq": len(segments) + 1})
                    logger.info("[课程编排] 缺失章节补救成功 material_id={}", m.get("id"))
                except Exception as e:  # noqa: BLE001 — 记录后统一判定
                    logger.warning(
                        "[课程编排] 缺失章节补救失败 material_id={}: {}",
                        m.get("id"), e,
                    )
                    failure_details.append({
                        "material_id": m.get("id"),
                        "title": (m.get("title") or "")[:50],
                        "stage": "course_coverage_retry",
                        "error_type": type(e).__name__,
                        "error_message": str(e)[:300],
                    })
            # 按 selected 的章节顺序重排并重编 seq，避免补救段落在末尾造成乱序
            order = {m.get("id"): i for i, m in enumerate(selected)}
            segments.sort(key=lambda s: order.get(s.get("material_id"), len(order)))
            for i, seg in enumerate(segments, 1):
                seg["seq"] = i

        present_ids = {s.get("material_id") for s in segments}
        missing_after = [m for m in selected if m.get("id") not in present_ids]
        if missing_after:
            # 回滚素材状态，避免下一次工作流重试时 _fetch_materials 查不到 pending
            if selected_ids:
                try:
                    async with AsyncSessionLocal() as session:
                        await session.execute(
                            update(Material)
                            .where(Material.id.in_(selected_ids))
                            .values(status=MaterialStatus.pending.value)
                        )
                        await session.commit()
                    logger.warning(
                        "课程章节缺失，已回滚 {} 条素材状态为 pending workflow_id={}",
                        len(selected_ids), workflow_id,
                    )
                except Exception as rollback_err:  # noqa: BLE001
                    logger.error(
                        "回滚素材状态失败 workflow_id={}: {}",
                        workflow_id, rollback_err,
                    )
            missing_desc = "；".join(
                f"{m.get('id')}《{(m.get('title') or '')[:40]}》"
                for m in missing_after
            )
            raise LLMError(
                f"课程章节改写缺失 {len(missing_after)}/{len(selected)}：{missing_desc}。"
                "已重试一次仍失败，为避免缺章落库，本次工作流终止。",
                non_retryable=True,
            )

    if len(segments) < effective_min_segments:
        # 错误聚合：若多数失败属同一类型，透传根因异常而非笼统报"段数不足"
        # 避免掩盖真实问题（如全部 LLMAuthError 应明确报鉴权失败）
        # 回滚素材状态：改写前已把素材标记为 selected，段数不足抛错后 _run_step
        # 会重试（最多3次），但 _fetch_materials 只查 pending，不回滚会导致重试时
        # 查不到素材，错误从"段数不足"变为"无 pending 素材"，掩盖真实根因
        if selected_ids:
            try:
                async with AsyncSessionLocal() as session:
                    await session.execute(
                        update(Material)
                        .where(Material.id.in_(selected_ids))
                        .values(status=MaterialStatus.pending.value)
                    )
                    await session.commit()
                logger.warning(
                    "段数不足，已回滚 {} 条素材状态为 pending workflow_id={}",
                    len(selected_ids), workflow_id,
                )
            except Exception as rollback_err:
                # 回滚失败不影响原错误抛出，仅记录日志便于运维定位
                logger.error(
                    "回滚素材状态失败 workflow_id={}: {}",
                    workflow_id, rollback_err,
                )
        raise _build_aggregated_error(
            segments, failure_details, effective_min_segments,
            account_hint=account_hints[0] if account_hints else None,
        )

    # 4.5 限制最终段数，避免选题数增加后节目时长过长
    # 按 target_segments 截取，避免段数超出目标时长对应的需求
    if len(segments) > target_segments:
        logger.info(
            "成功段数 {} 超过目标段数 {}，截取前 {} 段",
            len(segments), target_segments, target_segments,
        )
        segments = segments[:target_segments]

    # 4.6 audiobook 超长段拆分 + 钩子重复告警（T01010 对标得到听书稿·工程层兜底）
    # 必须在 4.5 段数截断之后：拆分会增加段数，若在其之前执行，截断会误删
    # 拆分后靠后的章节段（截断按段数而非时长）；放在 5 组装之前，使
    # start_sec/end_sec 估算与文稿页分段直接受益于更细的播报粒度
    if channel_type in _AUDIOBOOK_CHANNEL_TYPES:
        segments = _split_overlong_audiobook_segments(segments, words_per_segment)
        for hook, n in _detect_repeated_audiobook_hooks(segments):
            logger.warning(
                "[钩子重复] 段首钩子「{}」出现 {} 次（阈值 2），钩子句式趋同，建议复核",
                hook, n,
            )

    # 5. 组装整稿（频道级开场白/结尾 + 改写段），用实际语速估算时长
    # 课程频道不注入日期播报（inject_date=False），保持讲解连贯性
    assembled = _assemble_script(
        segments,
        rate_multiplier=rate_multiplier,
        intro_text=channel_prompts["intro_prompt"] if channel_prompts else None,
        outro_text=channel_prompts["outro_prompt"] if channel_prompts else None,
        channel_type=channel_type,
    )

    # 5.5 字数上限校验：LLM 常不遵守 prompt 字数约束（中文 LLM 尤甚），
    # 超长时从末尾丢弃正文段，避免 TTS 合成后时长超出 stitch 校验上限
    # 安全边界：保留至少 effective_min_segments 段正文 + intro + outro
    # （素材稀缺场景 effective_min_segments 已下调，截断下限同步调整避免过度截断）
    max_allowed_duration = int(target_sec * 1.2)
    if assembled["estimated_duration"] > max_allowed_duration:
        segs = assembled["segments_json"]
        while len(segs) > effective_min_segments + 2 and assembled["estimated_duration"] > max_allowed_duration:
            segs.pop(-2)
            assembled["total_words"] = sum(len(s["content"]) for s in segs)
            assembled["estimated_duration"] = int(
                assembled["total_words"] / (WORDS_PER_MINUTE * rate_multiplier) * 60
            )
        assembled["full_text"] = "\n\n".join(s["content"] for s in segs)
        assembled["segments_json"] = segs
        logger.warning(
            "字数超限截断 target={}s max={}s 保留段数={} estimated={}s",
            target_sec, max_allowed_duration, len(segs), assembled["estimated_duration"],
        )

    # 5.6 字数下限补足：LLM 实际生成字数常低于 prompt 约束（中文 LLM 尤甚），
    # 不足时从 selected 中未使用的素材追加 LLM 改写，补到目标下限
    # 场景：LLM 生成 2400 字（目标 3300 字），stitch 拼接后 459s < 480s 下限
    # 安全边界：最多追加 2 段避免无限循环；selected 无未使用素材时跳过
    min_allowed_duration = int(target_sec * 0.80)
    if assembled["estimated_duration"] < min_allowed_duration:
        # 已使用的素材 ID（segments 中已改写的 material_id）
        used_material_ids = {seg["material_id"] for seg in segments if seg.get("material_id")}
        # 从 selected 中找未使用的素材（按热度降序已排好）
        unused_materials = [m for m in selected if m["id"] not in used_material_ids]

        if unused_materials:
            logger.warning(
                "字数不足补足 target={}s min={}s estimated={}s 待补素材 {} 条",
                target_sec, min_allowed_duration, assembled["estimated_duration"],
                len(unused_materials),
            )
            # 追加补充段：最多 2 段，避免 LLM 调用过多
            # 每段补足后立即检查是否达到下限，达到则停止
            max_supplement = min(2, len(unused_materials))
            for i in range(max_supplement):
                if assembled["estimated_duration"] >= min_allowed_duration:
                    break
                try:
                    sup_seg = await _rewrite_one_with_limit(unused_materials[i], i + 1)
                    sup_seg = _clean_audiobook_segment_content(sup_seg, channel_type)
                    segments.append({**sup_seg, "seq": len(segments) + 1})
                    # 重新组装以更新时长估算
                    assembled = _assemble_script(
                        segments,
                        rate_multiplier=rate_multiplier,
                    intro_text=channel_prompts["intro_prompt"] if channel_prompts else None,
                    outro_text=channel_prompts["outro_prompt"] if channel_prompts else None,
                    channel_type=channel_type,
                )
                    logger.info(
                        "补充段 {} 完成 material_id={} 重新估算 {}s",
                        i + 1, unused_materials[i]["id"], assembled["estimated_duration"],
                    )
                except Exception as e:
                    logger.warning(
                        "补充段 {} 改写失败 material_id={}: {}",
                        i + 1, unused_materials[i]["id"], e,
                    )
                    break

            logger.info(
                "字数补足结束 最终 estimated={}s segments={}",
                assembled["estimated_duration"], len(segments),
            )
        else:
            logger.warning(
                "字数不足 {}s < {}s 但 selected 无未使用素材，跳过补足",
                assembled["estimated_duration"], min_allowed_duration,
            )

    course_audit = {"issue_count": 0, "by_type": {}, "issues": []}
    if channel_type in _COURSE_CHANNEL_TYPES:
        _course_issues = _audit_course_script(segments)
        course_audit = _summarize_course_audit(_course_issues)
        if _course_issues:
            logger.warning(
                "[课程审计] 检出 {} 项问题 {}；前 3 项: {}",
                len(_course_issues), course_audit["by_type"], _course_issues[:3],
            )

    # 5.7 LLM 字数达成率监控：对比目标字数与实际字数
    # 场景：LLM 常不遵守 prompt ±10% 字数约束（中文 LLM 尤甚），
    # 实际生成 65-80% 字数是常见现象，达成率低于 80% 时 WARNING
    # 便于运维发现 LLM 模型质量问题或 prompt 约束力不足
    # 不阻断工作流：补足机制（5.6）已尽力兜底，监控仅告警
    target_total_words = _calc_target_words(target_sec, rate_multiplier)
    actual_total_words = assembled["total_words"]
    if target_total_words > 0:
        achievement_rate = actual_total_words / target_total_words
        if achievement_rate < 0.80:
            logger.warning(
                'LLM 字数达成率 {}% 低于 80% 阈值（实际 {} 字 / 目标 {} 字，segments={} estimated={}s）prompt ±10% 约束未被遵守，建议检查 LLM 模型或 prompt',
                achievement_rate * 100, actual_total_words, target_total_words,
                len(segments), assembled["estimated_duration"],
            )
        else:
            logger.info(
                "LLM 字数达成率 {}%（{} / {} 字）",
                achievement_rate * 100, actual_total_words, target_total_words,
            )

    # 6. 落库 script 表
    referenced_materials = [
        {"title": m["title"], "url": m["url"]} for m in selected
    ]
    categories = list({m.get("category") or "未分类" for m in selected})

    script = Script(
        workflow_id=workflow_id,
        episode_date=date.fromisoformat(date_str),
        full_text=assembled["full_text"],
        segments=assembled["segments_json"],
        total_words=assembled["total_words"],
        estimated_duration=assembled["estimated_duration"],
        referenced_materials=referenced_materials,
        categories=categories,
        status=ScriptStatus.draft,
    )
    async with AsyncSessionLocal() as session:
        async with session.begin():
            session.add(script)
            await session.flush()
            script_id = script.id

    logger.info(
        "改写完成 workflow_id={} script_id={} segments={} total_words={}",
        workflow_id,
        script_id,
        len(segments),
        assembled["total_words"],
    )

    # 7. LLM 字数重试指标采集与告警
    # 输出本轮 + 累计两个粒度的快照，便于运维观察单次工作流与长期趋势
    # 告警阈值：本轮触发率 > 50%（LLM 字数缩水严重）或改善率 < 30%（硬约束无效）
    _emit_word_count_retry_stats(workflow_id, _stats_before)

    return {
        "script_id": script_id,
        "segments": len(segments),
        "total_words": assembled["total_words"],
        "course_audit": course_audit,
    }
