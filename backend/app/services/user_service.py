"""用户服务：微信登录、匿名设备注册、登出、用户信息。"""
import hashlib
from datetime import datetime, timezone

import httpx
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.cache.manager import cache as cache_manager
from app.core.security import create_access_token
from app.core.exceptions import BizError, AuthError, NotFoundError, ParamError
from app.models import User
from app.services.blacklist_service import add_to_blacklist

settings = get_settings()

# openid 对同一 user_id 稳定不变，但调用点在每个 C 端写/读请求上都会二次查库，
# 因此这里加进程内 TTL 缓存；TTL 取配置默认值，足够覆盖「改资料后快速生效」窗口
_OPENID_CACHE_PREFIX = "user:openid:"


async def get_user_openid(db: AsyncSession, user_id: int) -> str:
    """根据 User.id 查询 openid，未找到抛 NotFoundError。

    作为公共辅助函数供 C 端路由（favorites/comments/feedbacks）复用，
    统一异常类型，避免每个路由各自定义导致行为不一致。

    命中进程内缓存时不回源；未命中（含负缓存不生效）才查库，且只缓存 openid。
    """
    cache_key = f"{_OPENID_CACHE_PREFIX}{user_id}"
    cached = await cache_manager.get(cache_key)
    if cached is not None:
        return cached

    result = await db.execute(select(User.openid).where(User.id == user_id))
    openid = result.scalar_one_or_none()
    if openid is None:
        raise NotFoundError("用户不存在")
    await cache_manager.set(cache_key, openid, ttl=settings.CACHE_DEFAULT_TTL_SEC)
    return openid


class UserService:
    def __init__(self, db: AsyncSession):
        self.db = db
        # V1.2 起 Redis 移除，黑名单改用 blacklist_service 全局服务（SQLite + COS 双写）

    async def login_by_code(self, code: str) -> dict:
        """微信 code 换 openid 登录，不存在则新建用户。"""
        if not code:
            raise BizError(code=400, message="code 不能为空")

        # 小程序登录态由微信签发，必须回源校验 code 有效性
        # URL 从 settings.WX_API_BASE 派生，避免硬编码（与 content_security_service 共用配置）
        async with httpx.AsyncClient(timeout=10) as client:
            resp = await client.get(
                f"{settings.WX_API_BASE}/sns/jscode2session",
                params={
                    "appid": settings.WX_APPID,
                    "secret": settings.WX_SECRET,
                    "js_code": code,
                    "grant_type": "authorization_code",
                },
            )
            data = resp.json()

        # 微信接口错误返回 errcode，0 才是成功
        if data.get("errcode", 0) != 0:
            raise BizError(
                code=400, message=f"微信登录失败: {data.get('errmsg', '')}"
            )

        openid = data["openid"]
        unionid = data.get("unionid")

        # 按 openid 查用户，不存在则新建（首次登录即注册）
        result = await self.db.execute(select(User).where(User.openid == openid))
        user = result.scalar_one_or_none()
        if user is None:
            user = User(openid=openid, unionid=unionid)
            self.db.add(user)
            await self.db.flush()
        elif unionid and not user.unionid:
            # 之前缺失的 unionid 现在补全
            user.unionid = unionid

        # subject 用 user_id 字符串，token_type=user 标识 C 端 token
        token, _jti, expires_in = create_access_token(
            str(user.id), token_type="user"
        )

        await self.db.commit()

        return {
            "token": token,
            "expires_in": expires_in,
            "user": {
                "openid": user.openid,
                "nickname": user.nickname,
                "avatar": user.avatar,
            },
        }

    async def register_device(self, device_id: str) -> dict:
        """匿名设备注册：device_id 稳定映射到同一个 C 端游客账号，返回双令牌。

        为什么要哈希：device_id 是客户端安装标识，原样落库会扩大可识别面；用
        SHA-256 派生 openid 后，服务端只保留不可逆标识，且同一设备重复注册幂等。
        access token 用 user 型（现有接口鉴权口径），refresh token 用 app_refresh 型
        （T06958 已支持刷新），让 app 首次拿到可轮换凭据。
        与微信账号的合并：本期不做自动合并，游客账号 openid 前缀固定为 app_，
        后续如接入微信绑定，可按 openid 映射或显式迁移，不在此处隐式合并。
        """
        raw = device_id.strip()
        if len(raw) < 8:
            raise ParamError("device_id 不能为空且至少 8 位")
        openid = "app_" + hashlib.sha256(raw.encode("utf-8")).hexdigest()[:32]
        result = await self.db.execute(select(User).where(User.openid == openid))
        user = result.scalar_one_or_none()
        created = user is None
        if user is None:
            user = User(openid=openid)
            self.db.add(user)
            await self.db.flush()

        access_token, _access_jti, access_expires_in = create_access_token(
            str(user.id), token_type="user"
        )
        refresh_token, _refresh_jti, _refresh_expires_in = create_access_token(
            str(user.id), token_type="app_refresh"
        )
        await self.db.commit()
        return {
            "access_token": access_token,
            "refresh_token": refresh_token,
            "expires_in": access_expires_in,
            "user_id": user.id,
            "openid": user.openid,
            "created": created,
        }

    async def logout(self, jti: str, exp: int, user_id: int) -> None:
        """登出：把 jti 写入黑名单（SQLite + COS 双写），TTL 与 JWT 剩余有效期一致。

        V1.2 改造：新增 user_id 参数，供新 add_to_blacklist 写入关联用户与过期时间。
        """
        now = int(datetime.now(timezone.utc).timestamp())
        remaining_ttl = exp - now
        # token 已过期则无需写黑名单，避免无意义记录残留
        if remaining_ttl <= 0:
            return
        # expires_at 从 JWT exp 还原，供 SQLite/COS 按过期时间清理
        # SQLite DateTime 不存时区，统一用 naive UTC 与 blacklist_service 一致
        expires_at = datetime.fromtimestamp(exp, tz=timezone.utc).replace(tzinfo=None)
        await add_to_blacklist(jti, "user", user_id, expires_at, remaining_ttl)

    async def get_user_info(self, user_id: int) -> dict:
        """获取用户信息：累计收听时长、期数。"""
        result = await self.db.execute(select(User).where(User.id == user_id))
        user = result.scalar_one_or_none()
        if user is None:
            raise AuthError("用户不存在")
        return {
            "user_id": user.id,
            "openid": user.openid,
            "nickname": user.nickname,
            "avatar": user.avatar,
            "total_listen_duration": user.total_listen_duration or 0,
            "total_listen_count": user.total_listen_count or 0,
        }
