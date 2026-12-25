# -*- coding: utf-8 -*-
"""频道种子数据初始化脚本。

参考 seed_admin.py 的设计：幂等执行，已存在的频道自动跳过。
默认内置 8 个常用新闻频道分类，覆盖主流播客新闻场景。

用法：
    python seed_channels.py [db_path]

不指定 db_path 时，使用 app.paths.resolve_db_path() 统一解析路径，
确保 dev/exe 模式下路径一致。
"""
import json
import sqlite3
import sys
from pathlib import Path

# 默认频道列表：覆盖播客新闻常见分类，按通用性与受众广度排序
# name 唯一，description 简明描述频道定位（≤256 字符，符合模型约束）
DEFAULT_CHANNELS = [
    ("科技前沿", "科技创新、人工智能、互联网行业动态与产品评测"),
    ("财经观察", "股市行情、宏观经济、金融政策与商业分析"),
    ("体育速递", "国内外体育赛事、运动员风采与赛场解读"),
    ("娱乐焦点", "影视、音乐、明星动态与文娱产业资讯"),
    ("国际视野", "国际时事、全球要闻与地缘政治深度解读"),
    ("社会民生", "社会热点、民生政策与公共事件追踪"),
    ("健康养生", "医疗健康、疾病预防与生活方式科普"),
    ("教育资讯", "教育政策、学习方法与升学留学指南"),
]

# 默认频道 RSS 源白名单（对应 rss.yaml 中的 source name）。
# 2026-12-25 修复：此前 8 个默认频道都没有配置 rss_sources/keywords，
# 所有频道都抓取全量全局源，第一个抓的频道把新鲜条目全部占走（全局 URL 去重），
# 后续频道 crawl 0 新增、rewrite 无素材或只剩 1 条旧素材，导致工作流批量失败，
# 且体育/科技等内容还会错配到财经/娱乐/教育等频道。按 rss.yaml 的 category_hint
# 为每个默认频道给出主题源白名单，既保证内容相关性，也避免跨频道抢占。
DEFAULT_CHANNEL_RSS_SOURCES = {
    "科技前沿": [
        "雷锋网", "量子位", "爱范儿", "钛媒体", "奇客Solidot", "IT之家",
        "小众软件", "异次元软件世界", "V2EX", "酷壳CoolShell", "美团技术团队",
        "有赞技术团队", "HelloGitHub", "36氪", "雷峰网", "极客公园-快讯",
        "月光博客", "Mac玩儿法", "云风的BLOG", "离别歌", "风雪之隅",
        "机器之心", "DeepTech", "PingWest品玩", "TheVerge-科技",
        "ArsTechnica", "少数派", "开源中国社区", "InfoQ中文站",
        "阮一峰的网络日志", "cnBeta业界资讯", "DZone技术聚合",
        "宝玉的博客-AI", "MacTalk池建强", "量子位-AI",
        "MachineLearningMastery", "AI前线", "中科院国家天文台", "中国航天科技集团",
    ],
    "财经观察": [
        "人民网-财经", "中新网-财经", "雪球今日话题", "财新网", "Bloomberg-中文",
        "东方财富网", "经济观察报", "界面新闻", "Investing财经", "MarketWatch财经",
        "FT金融时报中文", "亿邦动力网", "地产情报站", "东方财富网-楼市",
    ],
    "体育速递": [
        "人民网-体育", "中新网-体育", "虎扑体育", "ESPN-体育",
        "The Guardian足球", "The Guardian体育", "天空体育", "Yahoo体育", "RealGM篮球",
    ],
    "娱乐焦点": [
        "人民网-文化", "人民网-娱乐", "豆瓣影评", "豆瓣音乐", "Variety娱乐产业",
        "The Hollywood Reporter", "BangShowbiz娱乐新闻", "机核-资讯", "触乐-资讯",
        "17173-资讯", "游研社", "GameLook-游戏产业", "Gamersky游民星空",
        "GameSpot", "IGN-游戏", "PC Gamer",
    ],
    "国际视野": [
        "人民网-国际", "人民网-国际军事", "凤凰卫视", "BBC中文网", "中新网-国际",
        "国防部发布", "观察者网-军事", "人民网-国内", "澎湃新闻-时政",
    ],
    "社会民生": [
        "人民网-社会", "人民网-理论", "中国新闻网", "澎湃新闻", "有书", "读库小报",
        "理想生活实验室", "虎喧", "端传媒", "南方周末", "中国善莄联合会",
        "社会学视野网", "环球时报-社会", "中新网-社会", "人民网-国内", "澎湃新闻-时政",
        "中国安全生产协会", "绿色和平",
    ],
    "健康养生": [
        "人民网-健康", "环球科学", "医学界", "中新网-健康", "农视网",
        "中国农业信息网",
    ],
    "教育资讯": [
        "人民网-教育", "中新网-教育", "新浪教育", "芥末堆", "中国教育新闻网",
        "少年商学院", "汉语桥",
    ],
}


def default_rss_sources_json(name: str) -> str | None:
    """返回默认频道对应的 rss_sources JSON 字符串；非默认频道返回 None。"""
    sources = DEFAULT_CHANNEL_RSS_SOURCES.get(name)
    if not sources:
        return None
    return json.dumps(sources, ensure_ascii=False)


def seed(db_path: str, channels=None) -> int:
    """向 channel 表插入种子数据。返回实际新增的频道数量。

    幂等设计：按 name 唯一约束判断，已存在的频道跳过，不重复插入。
    表结构由 ORM 模型在应用启动时自动创建，此处仅做数据填充。
    """
    if channels is None:
        channels = DEFAULT_CHANNELS

    db_file = Path(db_path)
    if not db_file.exists():
        # 数据库不存在时仅提示，不自动建表（避免 schema 不一致）
        # 应用首次启动会通过 Base.metadata.create_all 建表
        print(f"  [seed] 数据库不存在: {db_path}，请先启动一次应用以初始化表结构")
        return 0

    conn = sqlite3.connect(db_path)
    cur = conn.cursor()

    # 检查 channel 表是否存在（避免应用未启动时误操作）
    cur.execute("SELECT name FROM sqlite_master WHERE type='table' AND name='channel'")
    if cur.fetchone() is None:
        print("  [seed] channel 表不存在，请先启动一次应用以初始化表结构")
        conn.close()
        return 0

    inserted = 0
    skipped = 0
    for name, description in channels:
        # 幂等检查：按 name 判断是否已存在
        cur.execute("SELECT COUNT(*) FROM channel WHERE name = ?", (name,))
        if cur.fetchone()[0] > 0:
            skipped += 1
            continue
        cur.execute(
            "INSERT INTO channel (name, description, is_active, rss_sources) VALUES (?, ?, 1, ?)",
            (name, description, default_rss_sources_json(name)),
        )
        inserted += 1
        print(f"  [seed] 新增频道: {name}")

    conn.commit()
    conn.close()
    print(f"  [seed] 完成：新增 {inserted} 个，跳过 {skipped} 个已存在频道")
    return inserted


def _resolve_db_path() -> str:
    """解析数据库路径：命令行参数优先，否则使用 app.paths.resolve_db_path()。

    统一使用 app.paths 的路径解析逻辑，确保 dev/exe 模式一致。
    """
    if len(sys.argv) > 1:
        return sys.argv[1]
    # 使用 app.paths 统一路径解析，避免 dev/exe 模式路径不一致
    try:
        from app.paths import resolve_db_path
        return str(resolve_db_path())
    except Exception:
        # fallback：app.paths 不可用时回退到 backend/data/news.db
        backend_dir = Path(__file__).resolve().parent
        return str(backend_dir / "data" / "news.db")


def main():
    db_path = _resolve_db_path()
    print(f"  [seed] 数据库路径: {db_path}")
    seed(db_path)


if __name__ == "__main__":
    main()
