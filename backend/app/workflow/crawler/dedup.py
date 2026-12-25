"""爬虫去重工具。

设计原因：爬虫需要在两个维度去重避免重复入库：
1. URL 精确去重 —— 不同源转发同一新闻时 URL 完全相同
2. 标题近似去重 —— 同一新闻不同源标题略改，URL 不同但内容重复

V1.2 改造：Redis Set → SQLite crawler_dedup 表。
- URL 精确去重：原 Redis SISMEMBER → SELECT url_hash（MD5 索引加速查询）
- SimHash 近似去重：原 Redis SSCAN 遍历 → SELECT simhash 全量遍历比较汉明距离
- TTL 清理：原 Redis EXPIRE 自动过期 → APScheduler 每日 03:00 清理（见 workflow_scheduler）

V2 改造（2026-07-30）：双源去重（dedup + material.url）。
- 背景：凌晨 03:00 _cleanup_crawler_dedup 清理 TTL 过期 dedup 记录，
  但 material 表中 url 仍保留（UNIQUE 约束）。05:00 cron crawl 时 dedup 未命中，
  INSERT material 触发 UNIQUE constraint failed，导致整批 insert_failures
  （wf-20260730-0005/0006/0008 故障根因）。
- 解法：is_duplicate 同时检查 material.url，任一命中即判重。
- 兼容性：dedup 表仍保留作为 SimHash 近似去重的索引源，material.url
  作为 URL 精确去重的兜底真相源，避免 dedup 清理后 INSERT 冲突。

MVP 规模 50-100 条/天，全量遍历可接受，无需构建 VP-Tree。
"""
import hashlib
import logging

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.simhash import is_similar
from app.models.crawler_dedup import CrawlerDedup
from app.models.material import Material

logger = logging.getLogger(__name__)


async def is_duplicate(
    url: str,
    title: str,
    simhash: str,
    db: AsyncSession,
    source_type: str | None = None,
    channel_id: int | None = None,
) -> bool:
    """判断素材是否重复。

    URL 命中 → 重复；SimHash 与已存指纹汉明距离 ≤3 → 重复。
    title 参数保留供未来扩展（如基于标题的额外规则），当前仅用 simhash。

    双源 URL 去重（R163 反向场景）：
    1. crawler_dedup.url_hash 命中 → 重复（dedup 表内命中）
    2. material.url 命中 → 重复（dedup 被清理但 material 仍存在）
    任一命中即跳过 INSERT，避免 UNIQUE constraint failed。

    source_type 例外（2026-08-18 修复）：book_rss（有声读物书籍源）豁免
    SimHash 近似去重，仅走 URL 精确去重。原因：书籍评论/书评标题风格相近
    （尤其豆瓣书评与豆瓣影评、不同书评之间），全局 SimHash 易误判为近似重复，
    导致有声读物频道抓取 0 素材而工作流失败。书籍内容按 URL 精确去重即可
    （material.url UNIQUE 兜底），不同 URL 的同类书评视为不同内容，允许入库。
    通用 RSS 仍走完整 SimHash 近似去重，避免重复新闻。

    2026-12-25 修复（频道级去重隔离）：
    - channel_id 非空时，URL 精确去重与 SimHash 近似去重都只在本频道范围查重：
      material 查 channel_id 相同的记录；crawler_dedup 查 channel_id 相同的记录。
      多频道共享同一批 RSS 源时，先抓到的频道不会再让后续频道全部命中"重复"
      而饿死（曾导致 4-8 号新闻频道 crawl 0 新增、rewrite 无素材或仅 1 条旧素材）。
    - channel_id 为空时保持历史全局语义（不限定频道，兼容旧调用与全局工作流）。
    - 历史 crawler_dedup 记录 channel_id 为 NULL，仅全局模式可见，不再阻塞各频道采集。

    Args:
        url: 素材 URL
        title: 素材标题（预留扩展）
        simhash: 标题 SimHash 指纹
        db: 异步会话
        source_type: 素材来源类型（rss/book_rss/...），book_rss 豁免 SimHash
        channel_id: 频道 ID；非空时按频道隔离去重，为空时全局去重
    """
    url_hash = hashlib.md5(url.encode()).hexdigest()

    # URL 精确去重源 1：crawler_dedup.url_hash（频道级/全局）
    dedup_stmt = select(CrawlerDedup.id).where(CrawlerDedup.url_hash == url_hash)
    if channel_id is not None:
        dedup_stmt = dedup_stmt.where(CrawlerDedup.channel_id == channel_id)
    url_result = await db.execute(dedup_stmt)
    if url_result.scalar_one_or_none() is not None:
        return True

    # URL 精确去重源 2：material.url（兜底真相源，dedup 被清理后仍能命中）
    # 背景：凌晨 03:00 _cleanup_crawler_dedup 清理 TTL 过期 dedup，
    # 但 material 表 url 仍保留。若不检查 material.url，
    # 05:00 cron crawl 会触发 UNIQUE constraint failed（wf-20260730-0005/0006/0008）
    material_stmt = select(Material.id).where(Material.url == url)
    if channel_id is not None:
        material_stmt = material_stmt.where(Material.channel_id == channel_id)
    material_result = await db.execute(material_stmt)
    if material_result.scalar_one_or_none() is not None:
        logger.debug("material.url 命中（dedup 已被 TTL 清理）: %s", url)
        return True

    # 书籍 RSS（有声读物）豁免 SimHash 近似去重：仅 URL 精确去重即足够，
    # 避免书评标题风格相近被全局 SimHash 误判为重复而抓取 0 素材。
    if source_type == "book_rss":
        return False

    # SimHash 近似去重：遍历已存指纹（同频道范围），任一相似即判重
    # 规模小（百级），全表遍历可接受
    simhash_stmt = select(CrawlerDedup.simhash).where(CrawlerDedup.simhash.isnot(None))
    if channel_id is not None:
        simhash_stmt = simhash_stmt.where(CrawlerDedup.channel_id == channel_id)
    simhash_result = await db.execute(simhash_stmt)
    for (existing,) in simhash_result.all():
        if is_similar(simhash, existing, threshold=3):
            logger.debug("SimHash 命中近似重复: %s vs %s", simhash, existing)
            return True

    return False


async def add_to_dedup(
    url: str, simhash: str, db: AsyncSession, channel_id: int | None = None,
) -> None:
    """将素材加入去重表。

    Args:
        url: 素材 URL
        simhash: 标题 SimHash 指纹
        db: 异步会话（由调用方控制 commit 事务边界）
        channel_id: 归属频道 ID；非空表示频道级去重记录，为空表示全局去重
    """
    url_hash = hashlib.md5(url.encode()).hexdigest()
    entry = CrawlerDedup(url=url, url_hash=url_hash, simhash=simhash, channel_id=channel_id)
    db.add(entry)
    # flush 让记录立即可见但不提交，事务边界交由调用方控制
    # （爬虫流程内通常一个 source 处理完后统一 commit）
    await db.flush()
