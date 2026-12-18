"""T06370：安卓 App 配对码登录 + 多端同步快照后端契约测试。"""
from datetime import date, datetime, timedelta

from sqlalchemy import select

from app.core.timeutil import localnow_naive
from app.models import (
    AppDevice,
    AppFavoriteTombstone,
    AppPairTicket,
    Episode,
    EpisodeStatus,
    Favorite,
    PlayProgress,
    User,
)
from app.routers.api import app_pairing


def _bearer(token: str) -> dict:
    return {"Authorization": f"Bearer {token}"}


def _create_pair(client, device_id: str = "t06370-device") -> dict:
    resp = client.post(
        "/api/v1/auth/app/pair/create",
        json={
            "device_name": "Pixel 8",
            "device_model": "Android 14",
            "app_version": "1.0.0-debug",
            "device_id": device_id,
        },
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["code"] == 0, body
    data = body["data"]
    assert len(data["pair_code"]) == 6 and data["pair_code"].isdigit()
    assert data["expires_in"] == 120
    assert data["poll_token"]
    return data


def _seed_user_and_episode(db_session) -> None:
    db_session.add(User(id=1, openid="pair-openid", nickname="配对测试用户", avatar="https://x/a.png"))
    db_session.add(
        Episode(
            id=9101,
            date=date.today(),
            title="T06370 配对同步节目",
            duration=60,
            audio_url="https://example.com/9101.mp3",
            status=EpisodeStatus.published.value,
        )
    )


async def _seed_and_commit(db_session) -> None:
    _seed_user_and_episode(db_session)
    await db_session.commit()


class TestPairingLogin:
    async def test_create_confirm_poll_one_time_token_and_device(self, client, db_session, user_token):
        await _seed_and_commit(db_session)
        app_pairing._CONFIRM_FAILURES.clear()
        session = _create_pair(client, "t06370-happy-device")

        pending = client.post(
            "/api/v1/auth/app/pair/poll",
            json={"pair_id": session["pair_id"], "poll_token": session["poll_token"]},
        )
        assert pending.json()["data"]["status"] == "pending"

        confirmed = client.post(
            "/api/v1/auth/app/pair/confirm",
            headers=_bearer(user_token["token"]),
            json={"pair_code": session["pair_code"]},
        )
        assert confirmed.status_code == 200
        assert confirmed.json()["data"]["bound"] is True

        polled = client.post(
            "/api/v1/auth/app/pair/poll",
            json={"pair_id": session["pair_id"], "poll_token": session["poll_token"]},
        )
        data = polled.json()["data"]
        assert data["status"] == "confirmed"
        assert data["access_token"] and data["refresh_token"]
        assert data["user"] == {
            "openid": "pair-openid",
            "nickname": "配对测试用户",
            "avatar": "https://x/a.png",
        }

        # 单次消费：同一 poll_token 再轮询只返回 used，不再下发 token
        again = client.post(
            "/api/v1/auth/app/pair/poll",
            json={"pair_id": session["pair_id"], "poll_token": session["poll_token"]},
        )
        assert again.json()["data"]["status"] == "used"
        assert "access_token" not in again.json()["data"]

        # 下发 token 可直接访问受保护快照接口
        snapshot = client.get(
            "/api/v1/auth/app/sync/snapshot",
            headers=_bearer(data["access_token"]),
        )
        assert snapshot.status_code == 200 and snapshot.json()["code"] == 0

        device = (
            await db_session.execute(select(AppDevice).where(AppDevice.user_id == 1))
        ).scalar_one_or_none()
        assert device is not None and device.device_id == "t06370-happy-device"

        # 已使用的配对码不可被二次确认
        re_confirm = client.post(
            "/api/v1/auth/app/pair/confirm",
            headers=_bearer(user_token["token"]),
            json={"pair_code": session["pair_code"]},
        )
        assert re_confirm.json()["code"] == 41002

    async def test_poll_invalid_token_and_expired_code_distinguished(self, client, db_session, user_token):
        await _seed_and_commit(db_session)
        app_pairing._CONFIRM_FAILURES.clear()
        session = _create_pair(client, "t06370-expire-device")

        wrong = client.post(
            "/api/v1/auth/app/pair/poll",
            json={"pair_id": session["pair_id"], "poll_token": "x" * 32},
        )
        assert wrong.json()["code"] == 4404

        ticket = await db_session.get(AppPairTicket, session["pair_id"])
        ticket.expires_at = localnow_naive() - timedelta(seconds=1)
        await db_session.commit()

        expired = client.post(
            "/api/v1/auth/app/pair/poll",
            json={"pair_id": session["pair_id"], "poll_token": session["poll_token"]},
        )
        assert expired.json()["data"]["status"] == "expired"

        confirm = client.post(
            "/api/v1/auth/app/pair/confirm",
            headers=_bearer(user_token["token"]),
            json={"pair_code": session["pair_code"]},
        )
        assert confirm.json()["code"] == 41001

    async def test_wrong_code_three_attempts_locks_confirm(self, client, db_session, user_token):
        await _seed_and_commit(db_session)
        app_pairing._CONFIRM_FAILURES.clear()
        session = _create_pair(client, "t06370-lock-device")

        # 找一个与真实码不同的 6 位码
        wrong_code = "000000" if session["pair_code"] != "000000" else "000001"
        for _ in range(3):
            resp = client.post(
                "/api/v1/auth/app/pair/confirm",
                headers=_bearer(user_token["token"]),
                json={"pair_code": wrong_code},
            )
            assert resp.json()["code"] == 4404

        locked = client.post(
            "/api/v1/auth/app/pair/confirm",
            headers=_bearer(user_token["token"]),
            json={"pair_code": session["pair_code"]},
        )
        assert locked.json()["code"] == 42901
        app_pairing._CONFIRM_FAILURES.clear()


class TestPairingSnapshotAndTombstone:
    async def test_snapshot_contains_favorite_tombstone_and_progress(self, client, db_session, user_token):
        await _seed_and_commit(db_session)
        now = localnow_naive()
        db_session.add(Favorite(user_id="pair-openid", episode_id=9101, created_at=now))
        db_session.add(
            AppFavoriteTombstone(user_id="pair-openid", episode_id=9202, deleted_at=now)
        )
        db_session.add(
            PlayProgress(
                user_id=1,
                episode_id=9101,
                position=30,
                duration=60,
                completed=0,
                updated_at=now,
            )
        )
        await db_session.commit()

        resp = client.get(
            "/api/v1/auth/app/sync/snapshot",
            headers=_bearer(user_token["token"]),
        )
        assert resp.status_code == 200
        data = resp.json()["data"]
        by_id = {item["episode_id"]: item for item in data["favorites"]}
        assert set(by_id) == {9101, 9202}
        assert by_id[9101]["deleted_at"] is None
        assert by_id[9101]["updated_at"] > 0
        assert by_id[9202]["deleted_at"] == by_id[9202]["updated_at"] > 0
        progress = data["progress"][0]
        assert progress["episode_id"] == 9101
        assert progress["position_ms"] == 30_000
        assert progress["duration_ms"] == 60_000
        assert progress["completed"] is False
        assert progress["updated_at"] > 0

    async def test_favorite_delete_writes_tombstone_and_readd_clears_it(self, client, db_session, user_token):
        await _seed_and_commit(db_session)
        headers = _bearer(user_token["token"])

        added = client.post("/api/v1/favorites", headers=headers, json={"episode_id": 9101})
        assert added.json()["data"]["success"] is True
        removed = client.delete("/api/v1/favorites/9101", headers=headers)
        assert removed.json()["data"]["success"] is True

        tomb = (
            await db_session.execute(
                select(AppFavoriteTombstone).where(
                    AppFavoriteTombstone.user_id == "pair-openid",
                    AppFavoriteTombstone.episode_id == 9101,
                )
            )
        ).scalar_one_or_none()
        assert tomb is not None

        re_added = client.post("/api/v1/favorites", headers=headers, json={"episode_id": 9101})
        assert re_added.json()["data"]["success"] is True
        cleared = (
            await db_session.execute(
                select(AppFavoriteTombstone).where(
                    AppFavoriteTombstone.user_id == "pair-openid",
                    AppFavoriteTombstone.episode_id == 9101,
                )
            )
        ).scalar_one_or_none()
        assert cleared is None
        snapshot = client.get("/api/v1/auth/app/sync/snapshot", headers=headers).json()["data"]
        assert [f["episode_id"] for f in snapshot["favorites"]] == [9101]