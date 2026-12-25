"""音频拼接主入口:分段音频 → 主音频 → 广告插入 → 最终节目音频。

流程(LLD 第 4 步 stitch):
1. 下载 TTS 分段音频,按段间模式拼接为主音频:
   - continuous(默认):段间交叉淡化直连,无静音空档(双人播报切换丝滑)
   - silence / bridge:段间插入 SEGMENT_GAP_SEC 静音过渡
2. (可选)叠加低音量 BGM 垫底;BGM 处理方式由 bgm_gap_mode 决定:
   - continuous(默认):单条连续 BGM 铺满整期,段间不中断
   - silence:按 TTS 分段切片,段间为纯静音(真实停顿)
   - bridge:循环 BGM 均匀铺满整段(旧版)
3. 查询当日广告投放,中间位置插入广告
4. 开头/结尾广告与主音频最终拼接,加静音过渡
5. 时长校验(目标时长 ±20%)后上传 COS,key 含频道名+workflow_id 防覆盖

编码代际（T01870）：下载的分段/广告素材在入口处统一解码为 16bit PCM，
其后所有拼接/混音/插广告/变速/补足都在 PCM 上进行，**整期只在最终输出编一次 MP3**；
HLS 也从同一份 PCM 编 AAC。此前每步都重编 MP3，同一段语音最多有损 4~5 代
（T01845 实测 1 代→4 代 segSNR 掉 4.6dB 且零体积收益）。
"""
import asyncio
import logging
import os
import re
import shutil
import sys
import tempfile
from datetime import date
from pathlib import Path

from sqlalchemy import select

from app.workflow.duration import duration_range_sec, resolve_channel_min_duration_sec
from app.config import get_settings
from app.core.audio_modes import DEFAULT_GAP_MODE, normalize_gap_mode
from app.database import AsyncSessionLocal
from app.models import Channel
from app.paths import resolve_ffmpeg_path
from app.services.ad_service import AdService
from app.workflow.stitch.ffmpeg_wrapper import (
    StitchError,
    _encode_args,
    adjust_tempo,
    build_amix_cmd,
    build_concat_cmd,
    build_crossfade_cmd,
    build_full_concat_cmd,
    build_hls_cmd,
    build_mid_ad_cmd,
    download_file,
    generate_bgm_tail,
    generate_silence,
    get_audio_duration,
    get_audio_duration_f,
    build_bgm_overlay,
    build_bgm_bridge,
    build_bgm_continuous,
    run_ffmpeg,
    to_pcm,
)
from app.workflow.tts.uploader import upload_to_cos, upload_hls_directory

logger = logging.getLogger(__name__)
settings = get_settings()

# 混音后主音频临时文件名（BGM 三种铺法共用，S1192：避免重复字面量）
# 扩展名必须是 .wav：ffmpeg 按输出扩展名选 muxer，PCM 写进 .mp3 会直接失败
_MAIN_BGM_FILENAME = "main_bgm.wav"

# 时长校验区间按 settings.TARGET_DURATION_SEC 动态计算:
#   允许范围 = [target × 0.80, target × 1.20]
# 即默认 600s → [480, 720]，用户调整 target_sec 后范围自动跟随
# ±20% 容差覆盖 LLM 字数波动(±10% prompt 约束实际可达 ±15-20%)+ TTS 语速波动 + 段间静音累加
# 绝对下限 180s 兜底防止目标时长配置异常导致范围过宽
ABSOLUTE_MIN_DURATION_SEC = 180
# 频道级最短时长默认值（秒）：当频道未配置 min_duration_sec 时由 _get_duration_range 动态计算
# 中间广告插入位置(秒):默认 5 分钟处,避开开场白与首条新闻
# 若目标时长 < 600s，按目标时长的中点插入
MID_AD_INSERT_AT_DEFAULT = 300
# 广告与主音频之间的静音过渡时长(秒)
SILENCE_DURATION = 0.5

# 段间 BGM / 拼接模式的合法取值与默认值：统一从 app/core/audio_modes.py 引入，
# 与频道写入校验、全局配置默认值共用同一套定义（避免两处白名单漂移）



def _resolve_crossfade_sec(seg_durations: list[float]) -> float:
    """计算实际可用的段间交叉淡化时长。

    上限收敛到最短分段时长的 1/3：acrossfade 的 d 大于等于输入时长会让 ffmpeg 失败，
    而超短段（LLM 输出的单句分段）确实存在。同时设 0.01s 下界防止 0 值被当作无效参数。
    """
    cfg = float(getattr(settings, "SEGMENT_CROSSFADE_SEC", 0.12) or 0.12)
    cfg = max(0.01, cfg)
    if not seg_durations:
        return cfg
    shortest = min(float(d) for d in seg_durations)
    return max(0.01, min(cfg, shortest / 3.0))


def _slugify_channel_name(name: str | None) -> str:
    """将频道名转换为 URL/COS key 友好的 slug。

    中文频道名保留原样（COS key 支持 UTF-8），仅清理路径分隔符和特殊字符。
    空名或 None 返回 "default"，保证 key 始终有可读的频道标识段。
    """
    if not name or not name.strip():
        return "default"
    # 清理 COS key 不允许的字符：/ : * ? " < > | 及控制字符
    cleaned = re.sub(r'[/:\*\?"<>|\x00-\x1f]', '_', name.strip())
    return cleaned[:32] or "default"


async def _resolve_channel_bgm(channel_id: int | None) -> tuple[str, Path | None, float, float, int | None, str]:  # NOSONAR
    """解析频道级配置（BGM + 段间静音 + 最短时长 + 段间 BGM 模式，频道未配置时回退全局 settings）。

    一次查询同时取 name + bgm_path + bgm_volume + segment_gap_sec + bgm_gap_mode，避免多次 DB 往返。

    Returns:
        slug: 频道名 slug（用于 COS key 命名）
        bgm_path: BGM 文件绝对路径，None 表示无可用 BGM
        bgm_volume: BGM 音量（0.0-1.0），频道未配时取全局值
        gap_sec: 段间静音时长（秒），频道未配时取全局值
        bgm_gap_mode: 段间 BGM 模式（"silence"/"bridge"），频道未配时取全局值
    """
    slug = "default"
    bgm_rel = (settings.BGM_PATH or "").strip()
    bgm_volume = float(getattr(settings, "BGM_VOLUME", 0.15) or 0.15)
    # 段间静音时长：优先用全局配置。
    # 注意：必须区分"未配置(None)"与"显式配置为 0"——`or 0.5` 会把合法的 0.0
    # 兜底成 0.5，导致"段间静音=0 无停顿"在全局配置下失效。
    _gap_cfg = getattr(settings, "SEGMENT_GAP_SEC", None)
    gap_sec = 0.5 if _gap_cfg is None else float(_gap_cfg)
    # 段间 BGM 模式：频道级优先，未配置回退全局 settings.BGM_GAP_MODE（默认 continuous）
    gap_mode = normalize_gap_mode(getattr(settings, "BGM_GAP_MODE", DEFAULT_GAP_MODE))
    # 频道级最短时长：未配置时回退全局 target×0.80，初始化避免 channel_id=None 时 NameError
    channel_min_duration: int | None = None

    if channel_id:
        try:
            async with AsyncSessionLocal() as db:
                ch = await db.get(Channel, channel_id)
                if ch:
                    slug = _slugify_channel_name(ch.name)
                    # 频道级 BGM 优先于全局配置
                    if ch.bgm_path:
                        bgm_rel = ch.bgm_path
                    if ch.bgm_volume is not None:
                        bgm_volume = float(ch.bgm_volume)
                    # 频道级段间静音优先于全局配置
                    if ch.segment_gap_sec is not None:
                        gap_sec = float(ch.segment_gap_sec)
                    # 频道级最短时长优先于全局配置（听书频道未配置时按 30 分钟保底，
                    # 口径与 rewriter 的字数反算共用 app.workflow.duration）
                    channel_min_duration = resolve_channel_min_duration_sec(
                        getattr(ch, "channel_type", None), ch.min_duration_sec
                    )
                    # 频道级段间 BGM 模式优先于全局配置
                    if ch.bgm_gap_mode is not None:
                        gap_mode = normalize_gap_mode(ch.bgm_gap_mode)
        except Exception as e:
            logger.warning("查询频道配置失败 channel_id=%s: %s", channel_id, e)

    # 解析 BGM 路径：频道级为相对 data/bgm/ 的路径，全局可能为绝对路径或相对 cwd
    bgm_path = None
    if bgm_rel:
        # 先尝试作为 data/bgm/ 下的相对路径解析（频道级 BGM）
        from app.paths import resolve_bgm_dir
        bgm_root = resolve_bgm_dir()
        p1 = bgm_root / bgm_rel
        if p1.is_file():
            bgm_path = p1
        else:
            # 回退到作为绝对路径或 cwd 相对路径解析（全局 BGM_PATH）
            p2 = Path(bgm_rel)
            if not p2.is_absolute():
                p2 = Path.cwd() / p2
            if p2.is_file():
                bgm_path = p2
            else:
                logger.warning("BGM 文件不存在，降级为无 BGM 模式: %s", bgm_rel)

    # 全局默认 BGM 缺失兜底：依次尝试 app 根目录相对路径、打包内置 assets、
    # 预制 BGM（data/bgm/preset/knowledge_light.mp3），确保配置漏拷时仍有背景音乐
    if bgm_path is None and not bgm_rel:
        bgm_path = _resolve_fallback_bgm_path()
    elif bgm_path is None and bgm_rel == (settings.BGM_PATH or "").strip():
        bgm_path = _resolve_fallback_bgm_path()

    return slug, bgm_path, bgm_volume, gap_sec, channel_min_duration, gap_mode


def _resolve_fallback_bgm_path() -> Path | None:
    """按优先级查找内置默认 BGM，全部缺失时返回 None（降级静音）。"""
    from app.paths import get_app_root, resolve_bgm_dir

    candidates = [
        get_app_root() / "assets" / "bgm.mp3",
        Path(__file__).resolve().parents[2] / "assets" / "bgm.mp3",
        resolve_bgm_dir() / "preset" / "knowledge_light.mp3",
    ]
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.insert(0, Path(meipass) / "assets" / "bgm.mp3")
    for candidate in candidates:
        if candidate.is_file():
            logger.info("默认 BGM 使用兜底路径: %s", candidate)
            return candidate
    return None


def _get_duration_range(min_duration_sec: int | None = None) -> tuple[int, int]:
    """按目标时长动态计算允许的成品时长范围，见 app.workflow.duration.duration_range_sec。

    保留本函数名与「未配置时 [target×0.80, target×1.20]」的既有语义；
    频道级最短时长口径与 rewriter 的字数反算统一收敛到 duration 模块。
    """
    return duration_range_sec(getattr(settings, "TARGET_DURATION_SEC", 600) or 600,
                              min_duration_sec)

def _read_file(path: str) -> bytes:
    """同步读取文件(由 asyncio.to_thread 调用,避免阻塞事件循环)。"""
    with open(path, "rb") as f:
        return f.read()


def _drop(*paths: str) -> None:
    """删除已被后续步骤取代的中间 PCM 文件，容忍不存在。

    为什么必须逐步清理：PCM 无损中间体的体积是同内容 MP3 的 8~11 倍
    （单声道 16bit 按档位采样率 32k≈64KB/s、44.1k≈86KB/s），一期 30 分钟听书
    单个中间文件就 115~155MB，
    拼接链上先后有分段、主音频、BGM 叠加轨、混音、插广告、时间线等多份，
    只靠流程结束时的 rmtree 会让峰值磁盘占用翻若干倍。
    """
    for p in paths:
        try:
            os.unlink(p)
        except OSError:
            pass


async def _to_pcm_asset(file_url: str, tmp_dir: Path, name: str) -> str:
    """下载音频素材并统一解码为 16bit PCM，返回 wav 路径。

    拼接链路上所有素材（TTS 分段、头/中/尾广告）都走这个入口，
    之后各步只在 PCM 上操作，避免每步重编 MP3 累积代际损失。
    解码本身不引入新的有损代际（源文件的那一代编码已经发生）。
    原编码文件转 PCM 后立即删除，控制临时磁盘占用。
    """
    raw_path = str(tmp_dir / f"{name}.src.mp3")
    await download_file(file_url, raw_path)
    pcm_path = str(tmp_dir / f"{name}.wav")
    await to_pcm(raw_path, pcm_path)
    _drop(raw_path)  # 原编码文件已并入 PCM，尽早回收临时磁盘
    return pcm_path


async def _encode_timeline(timeline_path: str, output_path: str) -> None:
    """把 PCM 时间线编码为成品 mp3——整期节目唯一一次有损编码。"""
    await run_ffmpeg([
        resolve_ffmpeg_path(), "-y", "-i", timeline_path,
        *_encode_args(), output_path,
    ])


async def concat(  # NOSONAR
    workflow_id: str,
    episode_date,
    audio_segments: list,
    channel_id: int | None = None,
) -> dict:
    """音频拼接主入口。

    Args:
        workflow_id: 工作流 ID,用于日志关联与临时目录命名 + COS key 防覆盖
        episode_date: 节目日期(date 对象或 ISO 字符串),用于查询广告投放与生成 COS key
        audio_segments: TTS 分段列表 [{"seg_seq": 1, "audio_url": "...", "duration": 90}]
        channel_id: 频道 ID,用于生成频道级 COS key,避免不同频道产物互相覆盖

    Returns:
        {"final_audio_url": str, "duration": int}

    Raises:
        StitchError: 拼接失败或时长越界
    """
    # 兼容 date 对象与 ISO 字符串两种入参,上层调用方可能传任一形式
    if isinstance(episode_date, str):
        episode_date = date.fromisoformat(episode_date)

    logger.info(
        "拼接启动 workflow_id=%s date=%s segments=%d channel_id=%s",
        workflow_id, episode_date, len(audio_segments), channel_id,
    )

    # 临时目录前缀含 workflow_id,便于排查时定位
    tmp_dir = Path(tempfile.mkdtemp(prefix=f"stitch_{workflow_id}_"))
    try:
        # 1. 按 seg_seq 排序,确保分段顺序与稿件一致
        segments = sorted(audio_segments, key=lambda s: s["seg_seq"])

        # 2. 下载所有分段音频到本地并统一解码为 PCM
        seg_paths: list[str] = []
        for seg in segments:
            seg_paths.append(
                await _to_pcm_asset(seg["audio_url"], tmp_dir, f"seg_{seg['seg_seq']}")
            )

        # 2.5 探测各分段实际时长（浮点秒）+ 预估拼接总时长
        # 关键：BGM 叠加轨切片必须用主音频实际分段时长（ffprobe 实测浮点值），
        # 不能用 TTS 上报的 duration（math.ceil 整数秒）——整数取整与实际时长
        # 每段最多差 1s 且逐段累积，叠加轨相对主音频漂移，表现为段边界
        # （双人音色切换点）处 BGM 空白后突然跳回。实测值同时让总时长预估更准。
        seg_durations = [await get_audio_duration_f(p) for p in seg_paths]
        channel_slug, bgm_path, bgm_volume, gap_sec, _min_dur, bgm_gap_mode = await _resolve_channel_bgm(channel_id)
        # 段间开销：continuous 走交叉淡化（相邻段重叠，总时长减少），其余模式走静音（总时长增加）
        join_count = max(0, len(seg_durations) - 1)
        if bgm_gap_mode == "continuous":
            crossfade_sec = _resolve_crossfade_sec(seg_durations)
            estimated_total = sum(seg_durations) - join_count * crossfade_sec
            gap_desc = f"段间交叉淡化={crossfade_sec:.2f}s"
        else:
            crossfade_sec = 0.0
            estimated_total = sum(seg_durations) + join_count * gap_sec
            gap_desc = f"段间静音={gap_sec:.1f}s"
        target_sec = getattr(settings, "TARGET_DURATION_SEC", 600) or 600
        logger.info(
            "时长预估 workflow_id=%s 段数=%d 段时长=%.2fs×%d %s 预估总时长=%ds 目标=%ds",
            workflow_id, len(seg_durations), sum(seg_durations), len(seg_durations),
            gap_desc, estimated_total, target_sec,
        )

        # 3. 主音频拼接
        # 两种段间策略：
        # - continuous（默认）：acrossfade 交叉淡化直连，段间无静音空档 → 双人播报切换丝滑
        # - silence / bridge：交替插入静音 gap（段间停顿可被听觉感知）
        gap_path = str(tmp_dir / "gap.wav")
        main_path = str(tmp_dir / "main.wav")
        if bgm_gap_mode == "continuous":
            await run_ffmpeg(
                build_crossfade_cmd(seg_paths, crossfade_sec, main_path)
            )
            logger.info(
                "段间交叉淡化拼接 workflow_id=%s d=%.3fs（无静音空档）",
                workflow_id, crossfade_sec,
            )
        else:
            await generate_silence(gap_sec, gap_path)
            # 交替排列 [seg1, gap, seg2, gap, seg3, ...]，concat demuxer 顺序拼接
            interleaved: list[str] = []
            for i, p in enumerate(seg_paths):
                if i > 0:
                    interleaved.append(gap_path)
                interleaved.append(p)
            await run_ffmpeg(build_concat_cmd(interleaved, main_path))
        # 分段 PCM 已并入主音频，立即回收（PCM 体积是同内容 MP3 的 10 倍以上，
        # 一期 30 分钟听书仅分段 PCM 就 ~160MB，不清理会把临时盘挤爆）
        _drop(*seg_paths)

        # 3.5 (可选)叠加低音量 BGM 垫底
        # 频道级 BGM 优先（channel.bgm_path + channel.bgm_volume），回退到全局配置
        # bgm_gap_mode 控制 BGM 的铺法：
        #   "continuous"（默认）= 单条连续 BGM 铺满整期，段间不中断（配合交叉淡化切换丝滑）
        #   "silence"           = 按 TTS 分段切片 BGM，段间复用 gap_path 纯静音 → 真实停顿
        #   "bridge"            = 旧版：循环 BGM 均匀铺满整段（含段间静音）→ BGM 桥接
        if bgm_path and bgm_gap_mode == "continuous":
            # 连续模式：BGM 只生成一条流，铺满主音频实际时长，全程不断
            bgm_overlay_path = str(tmp_dir / "bgm_overlay.wav")
            main_dur = await get_audio_duration_f(main_path)
            await build_bgm_continuous(
                str(bgm_path), main_dur, bgm_volume, bgm_overlay_path,
            )
            bgm_mix_path = str(tmp_dir / _MAIN_BGM_FILENAME)
            await run_ffmpeg(build_amix_cmd(main_path, bgm_overlay_path, bgm_mix_path))
            _drop(main_path, bgm_overlay_path)
            main_path = bgm_mix_path
            logger.info(
                "BGM 连续模式 workflow_id=%s volume=%.2f 时长=%.2fs（段间 BGM 不中断）",
                workflow_id, bgm_volume, main_dur,
            )
        elif bgm_path and bgm_gap_mode == "bridge":
            # 旧版 BGM 桥接：整段循环 BGM 均匀叠加，段间静音处表现为 BGM 桥接
            bgm_mix_path = str(tmp_dir / _MAIN_BGM_FILENAME)
            prev_main = main_path
            await build_bgm_bridge(
                main_path, str(bgm_path), bgm_volume, bgm_mix_path, str(tmp_dir),
            )
            _drop(prev_main)
            main_path = bgm_mix_path
            logger.info(
                "BGM 桥接模式 workflow_id=%s volume=%.2f（段间为 BGM 桥接）",
                workflow_id, bgm_volume,
            )
        elif bgm_path:
            # silence：段间真实静音（BGM 按段切片，段间复用纯静音）
            bgm_overlay_path = str(tmp_dir / "bgm_overlay.wav")
            await build_bgm_overlay(
                str(bgm_path), seg_durations, gap_path,
                bgm_volume, bgm_overlay_path, str(tmp_dir),
            )
            bgm_mix_path = str(tmp_dir / _MAIN_BGM_FILENAME)
            await run_ffmpeg(build_amix_cmd(main_path, bgm_overlay_path, bgm_mix_path))
            _drop(main_path, bgm_overlay_path)
            main_path = bgm_mix_path
            logger.info(
                "BGM 段间静音模式 workflow_id=%s volume=%.2f（段间静音处为纯静音）",
                workflow_id, bgm_volume,
            )
        else:
            logger.info("无 BGM 配置,跳过混音 workflow_id=%s", workflow_id)

        # 4. 查询当日广告投放,需独立 db session(本模块不在请求上下文中)
        # 课程/资料频道 enable_ad=0 时跳过广告查询，实现零广告（业务范围扩展 T8）
        placements = {}
        enable_ad = 1
        if channel_id:
            try:
                async with AsyncSessionLocal() as db:
                    ch = await db.get(Channel, channel_id)
                    # None/缺失 → 默认投放(1)，兼容存量频道；仅显式 0 才关广告
                    enable_ad = ch.enable_ad if (ch and ch.enable_ad is not None) else 1
            except Exception as e:
                logger.warning("查询频道 enable_ad 失败 channel_id=%s: %s", channel_id, e)
                enable_ad = 1
        if enable_ad:
            async with AsyncSessionLocal() as db:
                ad_service = AdService(db)
                placements = await ad_service.get_active_placements(episode_date)
        else:
            logger.info("频道关闭广告(enable_ad=0),跳过广告插入 workflow_id=%s", workflow_id)

        # 5. 中间广告插入(insert_at=300s),缺位则跳过
        mid_ad = placements.get("mid")
        if mid_ad:
            mid_ad_path = await _to_pcm_asset(mid_ad["file_url"], tmp_dir, "mid_ad")
            mid_inserted_path = str(tmp_dir / "main_with_mid.wav")
            prev_main = main_path
            await run_ffmpeg(
                build_mid_ad_cmd(main_path, mid_ad_path, mid_inserted_path)
            )
            _drop(prev_main, mid_ad_path)
            main_path = mid_inserted_path
            logger.info("中间广告已插入 workflow_id=%s", workflow_id)
        else:
            logger.info("无中间广告,跳过插入 workflow_id=%s", workflow_id)

        # 6. 生成 0.5s 静音过渡文件（广告与主音频之间的过渡,与段间 gap 区分）
        silence_path = str(tmp_dir / "silence.wav")
        await generate_silence(SILENCE_DURATION, silence_path)

        # 7. 开头/结尾广告与主音频最终拼接,广告缺位则跳过该广告位
        head_ad = placements.get("head")
        tail_ad = placements.get("tail")
        final_inputs: list[str] = []
        if head_ad:
            head_ad_path = await _to_pcm_asset(head_ad["file_url"], tmp_dir, "head_ad")
            final_inputs.append(head_ad_path)
            final_inputs.append(silence_path)
        final_inputs.append(main_path)
        if tail_ad:
            final_inputs.append(silence_path)
            tail_ad_path = await _to_pcm_asset(tail_ad["file_url"], tmp_dir, "tail_ad")
            final_inputs.append(tail_ad_path)

        # 广告与主音频先在 PCM 时间线上汇合，随后整期只做一次有损编码出成品 mp3
        timeline_path = str(tmp_dir / "timeline.wav")
        if len(final_inputs) == 1:
            # 无任何广告:主音频时间线即成品时间线，省去一次无谓的 PCM 拷贝
            timeline_path = main_path
        else:
            await run_ffmpeg(build_full_concat_cmd(final_inputs, timeline_path))
            _drop(*final_inputs)

        final_path = str(tmp_dir / "final.mp3")
        await _encode_timeline(timeline_path, final_path)

        # 8. 时长校验 + 双向兜底（超长 atempo 加速 / 不足 BGM 补足）
        # 正常范围 [target×0.80, target×1.20]：
        # - 超长但在 1.15x atempo 可修复范围内时，自动轻微加速（不改变音高）
        # - 不足时优先用 BGM 自然延续兜底，无 BGM 时降级静音填充
        # 安全边界：atempo 最多 1.15x；补足最多追加 min_allowed×0.20 秒，避免无限补
        duration = await get_audio_duration(final_path)
        # 传入频道级最短时长（_min_dur）而非 channel_id：
        # _resolve_channel_bgm 已解析频道 min_duration_sec，此处应透传该值，
        # 原实现误把 channel_id（小整数）当作 min_duration_sec 传入，导致
        # 频道级最短时长配置完全失效（且 channel_id 大小被当成秒数下限）。
        min_allowed, max_allowed = _get_duration_range(_min_dur)
        # 时长改造留痕（T02028）：成品时长可能是改造后的值，原始实测与补足秒数一并带出，
        # 由 _create_review 落库，供运营区分「内容真有这么长」与「被 BGM 凑到下限」
        original_duration = duration
        supplement_sec = 0
        if duration > max_allowed:
            tempo_needed = duration / max_allowed
            if tempo_needed <= 1.15:
                # 变速在 PCM 时间线上做，成品仍从时间线重新编码一次
                # （不是对已编码 mp3 二次有损——旧实现此处是第 3~4 代）
                adjusted_path = str(tmp_dir / "timeline_adjusted.wav")
                await adjust_tempo(timeline_path, adjusted_path, tempo_needed)
                _drop(timeline_path)
                timeline_path = adjusted_path
                await _encode_timeline(timeline_path, final_path)
                duration = await get_audio_duration(final_path)
                logger.info(
                    "atempo 加速兜底 workflow_id=%s tempo=%.3f 原时长=%ds 调整后=%ds",
                    workflow_id, tempo_needed, original_duration, duration,
                )
            else:
                raise StitchError(
                    f"最终音频时长 {duration}s 超出允许范围 "
                    f"[{min_allowed}, {max_allowed}]（目标时长 "
                    f"{getattr(settings, 'TARGET_DURATION_SEC', 600)}s ±20%），"
                    f"超长 {tempo_needed:.2f}x 超过 atempo 安全上限 1.15x",
                    non_retryable=True,
                )
        elif duration < min_allowed:
            # 时长不足兜底：补到 min_allowed + 2s 缓冲（防 ffprobe 取整再次落入下限以下）
            # 优先用 BGM 尾段延续（与主节目 BGM 音量一致，听众感知为"节目在 BGM 中结束"）
            # 无 BGM 时降级静音填充（最后选择，仅保证不失败，体验略差）
            # 场景：rewriter 5.6 字数补足仍不够（LLM 严重不遵守字数约束 / selected 素材耗尽）
            shortfall = (min_allowed - duration) + 2
            # 严重失效检测：原时长不足下限的一半，说明 rewriter 严重失效
            # （素材极度稀缺 / 字数严重不足），应直接失败暴露问题，而非用大量 BGM 静音硬凑。
            # 否则一律补足到下限 + 2s 缓冲，保证拼接不失败：
            # - 频道级 min_duration_sec 已下调下限的冷门频道，自然只补到更低的下限，
            #   不会出现"短节目被大量 BGM 硬凑"；
            # - 素材稀缺日（如本例 247s vs 480s 下限）也不会因 padding 上限而拼接失败。
            if duration < min_allowed * 0.5:
                raise StitchError(
                    f"节目时长 {duration}s 严重不足（< 下限 {min_allowed}s 的 50%），"
                    f"疑似 rewriter 严重失效或素材极度稀缺，已停止拼接",
                    non_retryable=True,
                )
            supplement_sec = shortfall

            logger.warning(
                "时长不足兜底 workflow_id=%s 时长=%ds < 下限=%ds，补足 %ds（BGM=%s）",
                workflow_id, duration, min_allowed, supplement_sec,
                "有" if bgm_path else "无（降级静音）",
            )

            tail_path = str(tmp_dir / "tail_filler.wav")
            if bgm_path:
                await generate_bgm_tail(
                    str(bgm_path), supplement_sec, tail_path, volume=bgm_volume,
                )
            else:
                await generate_silence(supplement_sec, tail_path)

            # 时间线 + 尾段拼接（仍在 PCM 上），随后重新编码成品
            padded_path = str(tmp_dir / "timeline_padded.wav")
            await run_ffmpeg(build_full_concat_cmd([timeline_path, tail_path], padded_path))
            _drop(timeline_path, tail_path)
            timeline_path = padded_path
            await _encode_timeline(timeline_path, final_path)
            original_duration = duration
            duration = await get_audio_duration(final_path)

            # 补足后仍不足则报错（不应发生，除非 ffprobe 测量异常）
            if duration < min_allowed:
                raise StitchError(
                    f"BGM/静音补足后时长仍不足: 原时长={original_duration}s "
                    f"补足 {supplement_sec}s 后={duration}s < 下限={min_allowed}s",
                    non_retryable=True,
                )

            logger.info(
                "时长补足完成 workflow_id=%s 原时长=%ds 补足=%ds 最终=%ds",
                workflow_id, original_duration, supplement_sec, duration,
            )

        # 9. 上传 COS:key 含日期+频道名+workflow_id,避免同日多频道/重试覆盖
        # channel_slug 已在步骤 3.5 获取（与 BGM 配置同时查询），避免重复 DB 往返
        data = await asyncio.to_thread(_read_file, final_path)
        cos_key = (
            f"episodes/{episode_date.strftime('%Y%m%d')}/"
            f"{channel_slug}_{workflow_id}.mp3"
        )
        final_url = await upload_to_cos(data, cos_key)

        # 10. 生成 HLS 分片（V1.3 新增）：开启 HLS_ENABLE 时同步生成 m3u8 + ts 分片
        # 为什么放在 upload_to_cos 之后：mp3 是主交付物，HLS 失败不应阻塞主流程
        # 失败时仅记录日志，hls_url 留空，客户端回退到 mp3 播放
        hls_url = None
        if settings.HLS_ENABLE:
            try:
                hls_dir = str(tmp_dir / "hls")
                # 从 PCM 时间线编 AAC，而不是从成品 mp3 转码
                # （mp3→AAC 是两次有损，同一节目会在 HLS 播放路径上多一代失真）
                hls_cmd, _ = build_hls_cmd(timeline_path, hls_dir)
                await run_ffmpeg(hls_cmd)
                hls_key_prefix = (
                    f"episodes/{episode_date.strftime('%Y%m%d')}/"
                    f"{channel_slug}_{workflow_id}"
                )
                hls_url = await upload_hls_directory(hls_dir, hls_key_prefix)
                logger.info(
                    "HLS 生成完成 workflow_id=%s url=%s",
                    workflow_id, hls_url,
                )
            except Exception as hls_err:
                # HLS 失败不阻塞主流程：mp3 已上传，客户端可降级播放
                logger.warning(
                    "HLS 生成失败，回退到 mp3 播放 workflow_id=%s err=%s",
                    workflow_id, hls_err,
                )

        logger.info(
            "拼接完成 workflow_id=%s duration=%ds channel=%s url=%s hls=%s",
            workflow_id, duration, channel_slug, final_url,
            hls_url or "（未生成）",
        )
        return {
            "final_audio_url": final_url,
            "hls_url": hls_url,
            "duration": duration,
            # T02028：改造前实测与补入秒数，_create_review 落 review 表
            "original_duration": original_duration,
            "supplement_sec": supplement_sec,
        }
    finally:
        # 10. 清理临时目录:无论成功失败都回收磁盘空间
        # 用 to_thread 包装避免阻塞事件循环（rmtree 在大目录下耗时）
        await asyncio.to_thread(shutil.rmtree, tmp_dir, ignore_errors=True)
