"""T06373：频道订阅与课程进度后端契约测试（订阅幂等 + 完成度聚合 + 类型边界）。"""
from datetime import date, datetime, timedelta

import pytest
from sqlalchemy import select

from app.models import Channel, Episode, EpisodeStatus, PlayProgress, User


async def _seed(db_session):
    user = (await db_session.execute(select(User).where(User.id == 1))).scalar_one_or_none()
    if user is None:
        db_session.add(User(id=1, openid="wx-t06373-user", nickname="T06373 用户"))
    course = Channel(id=10, name="T06373 课程频道", channel_type="course", is_active=1)
    news = Channel(id=11, name="T06373 新闻频道", channel_type="news", is_active=1)
    ep1 = Episode(
        id=101, title="第 1 章", date=date.today(), duration=10,
        audio_url="http://example.com/101.mp3", status=EpisodeStatus.published.value, channel_id=10,
    )
    ep2 = Episode(
        id=102, title="第 2 章", date=date.today(), duration=10,
        audio_url="http://example.com/102.mp3", status=EpisodeStatus.published.value, channel_id=10,
    )
    ep3 = Episode(
        id=103, title="未发布章节", date=date.today(), duration=10,
        audio_url="http://example.com/103.mp3", status="draft", channel_id=10,
    )
    db_session.add_all([course, news, ep1, ep2, ep3])
    await db_session.commit()


@pytest.mark.asyncio
async def test_subscription_roundtrip_and_course_progress(db_session, client, user_token):
    await _seed(db_session)
    headers = {"Authorization": f"Bearer {user_token['token']}"}

    # 订阅幂等
    first = client.post("/api/v1/subscriptions/channels/10", headers=headers).json()
    assert first["code"] == 0, first
    assert first["data"]["success"] is True
    second = client.post("/api/v1/subscriptions/channels/10", headers=headers).json()
    assert second["data"]["already_subscribed"] is True

    mine = client.get("/api/v1/subscriptions/channels", headers=headers).json()
    assert [c["id"] for c in mine["data"]["list"]] == [10]

    # 进度聚合：ep1 完播、ep2 只到 0.5；draft 章节不计入 total；返回百分比 50
    now = datetime(2026, 12, 18, 12, 0, 0)
    db_session.add_all([
        PlayProgress(user_id=1, episode_id=101, position=10, duration=10, completed=1, updated_at=now),
        PlayProgress(user_id=1, episode_id=102, position=5, duration=10, completed=0, updated_at=now + timedelta(seconds=1)),
    ])
    await db_session.commit()

    progress = client.get("/api/v1/courses/10/progress", headers=headers).json()
    assert progress["code"] == 0, progress
    assert progress["data"]["total"] == 2
    assert progress["data"]["learned"] == 1
    assert progress["data"]["percent"] == 50
    assert progress["data"]["last_chapter_id"] == 102
    assert progress["data"]["last_position"] == 5

    # 非课程类型被拒绝
    assert client.get("/api/v1/courses/11/progress", headers=headers).status_code == 404

    # 取消订阅幂等
    removed = client.delete("/api/v1/subscriptions/channels/10", headers=headers).json()
    assert removed["code"] == 0, removed
    empty = client.get("/api/v1/subscriptions/channels", headers=headers).json()
    assert empty["data"]["list"] == []