"""频道级去重隔离测试（2026-12-25 工作流批量失败修复）。

背景：8 个默认新闻频道均未配置 rss_sources/keywords 时共享全量 RSS 源，
旧实现 material.url / crawler_dedup.url_hash 全局唯一，先抓取的频道占走全部
新鲜条目，后续频道 crawl 0 新增/reuse 假成功，rewrite 无素材或只剩旧素材，
stitch 因节目时长严重不足失败。

覆盖：
- crawler_dedup 按 channel_id 隔离（URL 精确 + SimHash）
- material.url 按 channel_id 隔离（同 URL 可入不同频道，同频道仍判重）
- _insert_material 正确传递 channel_id
- 默认频道源白名单配置完整且引用的源都存在于 rss.yaml
"""
import hashlib

import pytest
from sqlalchemy import select

from app.models import Material, MaterialSourceType
from app.models.crawler_dedup import CrawlerDedup
from app.workflow.crawler.dedup import add_to_dedup, is_duplicate
from app.workflow.crawler.runner import _insert_material
from app.core.simhash import compute
from seed_channels import (
    DEFAULT_CHANNEL_RSS_SOURCES,
    DEFAULT_CHANNELS,
    default_rss_sources_json,
)


def _prepared(url: str, title: str = "测试标题") -> dict:
    return {
        "url": url,
        "title": title,
        "simhash": compute(title),
        "source": "测试源",
        "content": "测试正文内容，用于验证频道级去重入库。",
        "summary": "测试摘要",
        "published_at": None,
        "category_hint": "科技",
        "cover_url": None,
        "images": [],
    }


@pytest.mark.asyncio
async def test_dedup_table_url_scoped_by_channel(db_session):
    url = "https://example.com/news/channel-scoped-1"
    await add_to_dedup(url, compute("频道A的新闻"), db_session, channel_id=1)

    assert await is_duplicate(
        url, "频道A的新闻", compute("频道A的新闻"), db_session, channel_id=1
    ) is True
    # 同一 URL 在另一个频道应视为新素材，不得被频道 1 的去重记录拦截
    assert await is_duplicate(
        url, "频道B的新闻", compute("频道B的新闻"), db_session, channel_id=2
    ) is False


@pytest.mark.asyncio
async def test_dedup_table_simhash_scoped_by_channel(db_session):
    simhash = compute("完全相同的标题")
    await add_to_dedup(
        "https://example.com/news/simhash-a", simhash, db_session, channel_id=1
    )

    assert await is_duplicate(
        "https://example.com/news/simhash-a2", "完全相同的标题", simhash,
        db_session, channel_id=1,
    ) is True
    assert await is_duplicate(
        "https://example.com/news/simhash-b", "完全相同的标题", simhash,
        db_session, channel_id=2,
    ) is False


@pytest.mark.asyncio
async def test_material_url_scoped_by_channel(db_session):
    url = "https://example.com/news/material-url-scoped"
    db_session.add(Material(
        source="测试源",
        source_type=MaterialSourceType.rss.value,
        title="频道1素材",
        content="正文",
        url=url,
        channel_id=1,
        status="pending",
    ))
    await db_session.flush()

    assert await is_duplicate(
        url, "频道1素材", compute("频道1素材"), db_session, channel_id=1
    ) is True
    # 同 URL 可被不同频道各自入库（material 唯一约束为 (url, channel_id)）
    assert await is_duplicate(
        url, "频道2素材", compute("频道2素材"), db_session, channel_id=2
    ) is False


@pytest.mark.asyncio
async def test_insert_material_allows_same_url_across_channels(db_session):
    url = "https://example.com/news/insert-cross-channel"
    assert await _insert_material(
        _prepared(url, "科技频道新闻"), "wf-test", db_session, channel_id=1
    ) is True
    # 同频道再抓同 URL：判重跳过
    assert await _insert_material(
        _prepared(url, "科技频道新闻"), "wf-test", db_session, channel_id=1
    ) is False
    # 另一频道抓到同 URL：允许各自入库
    assert await _insert_material(
        _prepared(url, "财经频道新闻"), "wf-test", db_session, channel_id=2
    ) is True

    rows = (await db_session.execute(
        select(Material).where(Material.url == url).order_by(Material.channel_id)
    )).scalars().all()
    assert [m.channel_id for m in rows] == [1, 2]

    dedup_rows = (await db_session.execute(
        select(CrawlerDedup).where(
            CrawlerDedup.url_hash == hashlib.md5(url.encode()).hexdigest()
        )
    )).scalars().all()
    assert sorted(d.channel_id for d in dedup_rows) == [1, 2]


def test_default_channel_profiles_cover_all_channels_and_sources_exist():
    import yaml
    from app.paths import resolve_rss_sources_path
    from pathlib import Path

    data = yaml.safe_load(Path(resolve_rss_sources_path()).read_text(encoding="utf-8"))
    all_source_names = {s["name"] for s in data["sources"]}

    default_names = [name for name, _ in DEFAULT_CHANNELS]
    assert set(DEFAULT_CHANNEL_RSS_SOURCES) == set(default_names)
    # 健康频道此前 3 个源全部失效/停更，必须包含可用的中新网-健康源
    assert "中新网-健康" in DEFAULT_CHANNEL_RSS_SOURCES["健康养生"]
    assert "中新网-健康" in all_source_names
    for ch_name, source_names in DEFAULT_CHANNEL_RSS_SOURCES.items():
        assert source_names, f"{ch_name} 白名单不能为空"
        missing = [s for s in source_names if s not in all_source_names]
        assert not missing, f"{ch_name} 引用了 rss.yaml 中不存在的源: {missing}"
    assert default_rss_sources_json("不存在的频道") is None