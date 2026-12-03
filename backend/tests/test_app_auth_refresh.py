"""T06958：Android 端刷新令牌接口 POST /api/v1/auth/app/refresh 集成测试。

覆盖：有效 user 型 token 轮换成功、app_refresh 型成功、非法/过期/黑名单/用户不存在
各失败分支、响应字段与 app TokenPair 契约对齐、轮换一次性使用（旧 token 重放被拒）。
"""

from datetime import date

import pytest

from app.core.security import create_access_token, decode_token


async def _seed_user(db_session):
    """造一个最小 C 端用户并返回。"""
    from app.models.user import User

    user = User(openid=f"t06958-refresh-{date.today().isoformat()}-{id(db_session) % 9999}")
    db_session.add(user)
    await db_session.commit()
    await db_session.refresh(user)
    return user


def _refresh_body(token: str):
    return {"refresh_token": token}


class TestAppRefresh:
    @pytest.mark.asyncio
    async def test_refresh_with_user_token_rotates(self, client, db_session):
        """user 型 token 可刷新：返回双 token，且字段与 app TokenPair 对齐。"""
        user = await _seed_user(db_session)
        old_token, old_jti, _ = create_access_token(str(user.id), token_type="user")

        resp = client.post("/api/v1/auth/app/refresh", json=_refresh_body(old_token))
        assert resp.status_code == 200
        body = resp.json()
        assert body["code"] == 0
        data = body["data"]
        assert set(data.keys()) == {"access_token", "refresh_token", "expires_in"}

        # 新 access token 可解析且 subject 不变、type=user
        new_payload = decode_token(data["access_token"])
        assert new_payload["sub"] == str(user.id)
        assert new_payload["type"] == "user"
        assert new_payload["jti"] != old_jti
        # 轮换出的 refresh token 也是有效可刷新的凭据
        assert decode_token(data["refresh_token"])["sub"] == str(user.id)
        assert data["expires_in"] > 0

    @pytest.mark.asyncio
    async def test_old_token_replay_rejected(self, client, db_session):
        """一次性使用：轮换后旧 token 的 jti 已入黑名单，重放被 401 拒绝。"""
        user = await _seed_user(db_session)
        old_token, _, _ = create_access_token(str(user.id), token_type="user")

        first = client.post("/api/v1/auth/app/refresh", json=_refresh_body(old_token))
        assert first.status_code == 200 and first.json()["code"] == 0

        replay = client.post("/api/v1/auth/app/refresh", json=_refresh_body(old_token))
        assert replay.status_code == 401
        assert replay.json()["code"] == 401

    @pytest.mark.asyncio
    async def test_refresh_with_app_refresh_type(self, client, db_session):
        """app_refresh 型（预留链路）同样可刷新。"""
        user = await _seed_user(db_session)
        token, _, _ = create_access_token(str(user.id), token_type="app_refresh")

        resp = client.post("/api/v1/auth/app/refresh", json=_refresh_body(token))
        assert resp.status_code == 200
        assert resp.json()["code"] == 0

    def test_refresh_rejects_garbage_token(self, client):
        """格式非法/签名错误的 token → 401。"""
        resp = client.post("/api/v1/auth/app/refresh", json=_refresh_body("x" * 40))
        assert resp.status_code == 401
        assert resp.json()["code"] == 401

    def test_refresh_rejects_wrong_type(self, client):
        """admin 型 token 不允许走 C 端刷新。"""
        token, _, _ = create_access_token("1", token_type="admin")
        resp = client.post("/api/v1/auth/app/refresh", json=_refresh_body(token))
        assert resp.status_code == 401

    @pytest.mark.asyncio
    async def test_refresh_rejects_missing_user(self, client):
        """token 有效但用户已被删除 → 401。"""
        token, _, _ = create_access_token("999999999", token_type="user")
        resp = client.post("/api/v1/auth/app/refresh", json=_refresh_body(token))
        assert resp.status_code == 401

    def test_refresh_requires_body_field(self, client):
        """缺 refresh_token 字段 → 参数校验失败（项目统一 422→400）。"""
        resp = client.post("/api/v1/auth/app/refresh", json={})
        assert resp.status_code == 400
        assert resp.json()["code"] != 0
