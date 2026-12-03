"""T06999：Android 匿名设备注册 POST /api/v1/auth/app/register 集成测试。

覆盖：首次签发双令牌、同设备幂等复用、refresh_token 可轮换、device_id 校验、
响应字段与 app TokenPair 契约对齐、openid 不暴露原始 device_id。
"""

import hashlib

import pytest
from sqlalchemy import select

from app.core.security import decode_token
from app.models.user import User


class TestAppRegister:
    @pytest.mark.asyncio
    async def test_first_register_issues_token_pair(self, client, db_session):
        resp = client.post(
            "/api/v1/auth/app/register",
            json={"device_id": "t06999-device-0001"},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["code"] == 0
        data = body["data"]
        assert {"access_token", "refresh_token", "expires_in"} <= set(data.keys())
        assert data["created"] is True
        assert data["openid"].startswith("app_")
        assert "t06999-device-0001" not in data["openid"]

        access = decode_token(data["access_token"])
        refresh = decode_token(data["refresh_token"])
        assert access["type"] == "user"
        assert refresh["type"] == "app_refresh"
        assert access["sub"] == refresh["sub"] == str(data["user_id"])
        assert data["expires_in"] > 0

        expected_openid = "app_" + hashlib.sha256(
            b"t06999-device-0001"
        ).hexdigest()[:32]
        user = (
            await db_session.execute(select(User).where(User.id == data["user_id"]))
        ).scalar_one()
        assert user.openid == expected_openid

    @pytest.mark.asyncio
    async def test_same_device_is_idempotent(self, client, db_session):
        first = client.post(
            "/api/v1/auth/app/register", json={"device_id": "t06999-device-0002"}
        ).json()["data"]
        second = client.post(
            "/api/v1/auth/app/register", json={"device_id": "t06999-device-0002"}
        ).json()["data"]
        assert first["user_id"] == second["user_id"]
        assert first["openid"] == second["openid"]
        assert second["created"] is False
        users = (
            await db_session.execute(
                select(User).where(User.openid == first["openid"])
            )
        ).scalars().all()
        assert len(users) == 1

    def test_refresh_token_from_register_can_rotate(self, client):
        registered = client.post(
            "/api/v1/auth/app/register", json={"device_id": "t06999-device-0003"}
        ).json()["data"]
        resp = client.post(
            "/api/v1/auth/app/refresh",
            json={"refresh_token": registered["refresh_token"]},
        )
        assert resp.status_code == 200
        rotated = resp.json()["data"]
        assert rotated["access_token"] and rotated["refresh_token"]

    @pytest.mark.parametrize("device_id", ["", "short", "  1234567  "])
    def test_rejects_invalid_device_id(self, client, device_id):
        resp = client.post(
            "/api/v1/auth/app/register", json={"device_id": device_id}
        )
        assert resp.status_code == 400
        assert resp.json()["code"] != 0
