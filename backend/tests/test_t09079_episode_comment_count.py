"""T09079：节目接口 comment_count 与评论列表一致性（含缓存命中刷新）。"""
from datetime import date

import pytest
from sqlalchemy import select

from app.models import Channel, Episode, EpisodeStatus, User


async def _seed(db_session):
    user = (await db_session.execute(select(User).where(User.id == 1))).scalar_one_or_none()
    if user is None:
        db_session.add(User(id=1, openid="wx-t09079-user", nickname="T09079 用户"))
    channel = Channel(id=1, name="T09079 评论频道", channel_type="news")
    episode = Episode(
        title="T09079 评论数测试节目",
        date=date.today(),
        duration=600,
        audio_url="http://example.com/t09079.mp3",
        status=EpisodeStatus.published.value,
        channel_id=1,
    )
    db_session.add_all([channel, episode])
    await db_session.commit()
    await db_session.refresh(episode)
    return episode


def _auth(user_token):
    return {"Authorization": f"Bearer {user_token['token']}"}


@pytest.mark.asyncio
async def test_episode_comment_count_consistent_with_comments_and_cache(
    db_session, client, user_token
):
    episode = await _seed(db_session)
    headers = _auth(user_token)

    first = client.get(f"/api/v1/episodes/{episode.id}").json()
    assert first["code"] == 0, first
    assert first["data"]["comment_count"] == 0

    created_ids = []
    for content in ("第一条评论", "第二条评论"):
        resp = client.post(
            "/api/v1/comments",
            json={"episode_id": episode.id, "content": content},
            headers=headers,
        ).json()
        assert resp["code"] == 0, resp
        created_ids.append(resp["data"]["id"])

    # 详情此前已被缓存，评论新增后也必须返回实时计数（不能命中旧缓存返回 0）
    detail = client.get(f"/api/v1/episodes/{episode.id}").json()
    assert detail["data"]["comment_count"] == 2, detail

    comment_page = client.get(
        f"/api/v1/comments?episode_id={episode.id}"
    ).json()
    assert comment_page["data"]["total"] == 2

    # 列表接口（今日 / 历史）同样带 comment_count，避免刷新列表时把详情计数覆盖回 0
    today = client.get("/api/v1/episodes/today", headers=headers).json()
    target = next(e for e in today["data"] if e["id"] == episode.id)
    assert target["comment_count"] == 2, target

    history = client.get("/api/v1/episodes/history?page=1&size=10").json()
    target = next(e for e in history["data"]["list"] if e["id"] == episode.id)
    assert target["comment_count"] == 2, target

    # 删除一条评论后详情仍能实时反映为 1
    deleted = client.delete(
        f"/api/v1/comments/{created_ids[0]}", headers=headers
    ).json()
    assert deleted["code"] == 0, deleted
    detail_after_delete = client.get(f"/api/v1/episodes/{episode.id}").json()
    assert detail_after_delete["data"]["comment_count"] == 1, detail_after_delete