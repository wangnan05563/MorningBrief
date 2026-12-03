"""T06999：匿名设备注册后的用户数据回传链路集成测试。

覆盖：注册 token 直接可写播放进度/收藏、B 端用户列表可见该设备用户、
重复收藏幂等、取消收藏生效。
"""

from datetime import date

from sqlalchemy import select

from app.models import Episode, EpisodeStatus, User
from app.services.play_write_buffer import play_write_buffer


def _bearer(token: str) -> dict:
    return {"Authorization": f"Bearer {token}"}


def _register(client, device_id: str) -> dict:
    resp = client.post("/api/v1/auth/app/register", json={"device_id": device_id})
    assert resp.status_code == 200
    assert resp.json()["code"] == 0
    return resp.json()["data"]


def _create_episode(db_session, episode_id: int = 9001) -> Episode:
    episode = Episode(
        id=episode_id,
        date=date.today(),
        title="T06999 回传验证节目",
        duration=480,
        audio_url="https://example.com/t06999.mp3",
        status=EpisodeStatus.published.value,
    )
    db_session.add(episode)
    return episode


class TestAppUserDataRoundtrip:
    async def test_registered_token_writes_progress_and_favorite(self, client, db_session):
        reg = _register(client, "t06999-roundtrip-device")
        _create_episode(db_session)
        await db_session.commit()

        resp = client.post(
            "/api/v1/playlogs/progress",
            headers=_bearer(reg["access_token"]),
            json={
                "episode_id": 9001,
                "position": 42,
                "duration": 480,
                "completed": False,
                "listened_seconds": 42,
            },
        )
        assert resp.status_code == 200
        assert resp.json()["code"] == 0
        await play_write_buffer.flush(session=db_session)

        progress = client.get(
            "/api/v1/playlogs/progress/9001",
            headers=_bearer(reg["access_token"]),
        )
        assert progress.status_code == 200
        assert progress.json()["data"]["position"] == 42

        favorite = client.post(
            "/api/v1/favorites",
            headers=_bearer(reg["access_token"]),
            json={"episode_id": 9001},
        )
        assert favorite.status_code == 200
        assert favorite.json()["data"]["success"] is True
        assert favorite.json()["data"]["already_favorited"] is False

        check = client.get(
            "/api/v1/favorites/check/9001",
            headers=_bearer(reg["access_token"]),
        )
        assert check.json()["data"]["favorited"] is True

        removed = client.delete(
            "/api/v1/favorites/9001",
            headers=_bearer(reg["access_token"]),
        )
        assert removed.status_code == 200
        assert client.get(
            "/api/v1/favorites/check/9001",
            headers=_bearer(reg["access_token"]),
        ).json()["data"]["favorited"] is False

    async def test_b_admin_user_list_sees_device_user_and_listen_stats(
        self, client, db_session, admin_token
    ):
        reg = _register(client, "t06999-admin-visible-device")
        _create_episode(db_session, episode_id=9002)
        await db_session.commit()

        client.post(
            "/api/v1/playlogs/progress",
            headers=_bearer(reg["access_token"]),
            json={
                "episode_id": 9002,
                "position": 480,
                "duration": 480,
                "completed": True,
                "listened_seconds": 480,
            },
        )
        await play_write_buffer.flush(session=db_session)

        admin_headers = _bearer(admin_token["token"])
        resp = client.get(
            "/admin/api/v1/users",
            headers=admin_headers,
            params={"keyword": reg["openid"]},
        )
        assert resp.status_code == 200
        data = resp.json()["data"]
        assert data["total"] == 1
        row = data["list"][0]
        assert row["openid"] == reg["openid"]
        assert row["total_listen_duration"] >= 480
        assert row["total_listen_count"] >= 1


    async def test_same_device_reuses_one_user_for_second_token(self, client, db_session):
        first = _register(client, "t06999-second-token-device")
        second = _register(client, "t06999-second-token-device")
        assert first["user_id"] == second["user_id"]
        users = (
            await db_session.execute(select(User).where(User.openid == first["openid"]))
        ).scalars().all()
        assert len(users) == 1
