"""C 端认证路由。"""
from datetime import datetime, timezone

from fastapi import APIRouter, Depends
from loguru import logger
from pydantic import BaseModel, Field
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import UserPayload, get_current_user
from app.core.exceptions import BizError
from app.core.response import success
from app.core.security import create_access_token, decode_token
from app.database import get_db
from app.models.user import User
from app.services.blacklist_service import add_to_blacklist, is_in_blacklist
from app.services.user_service import UserService

router = APIRouter(prefix="/api/v1/auth", tags=["C端-认证"])


class AppRegisterRequest(BaseModel):
    """Android 匿名设备注册请求体。"""
    device_id: str = Field(
        ..., min_length=8, max_length=128, description="客户端稳定安装标识"
    )


@router.post("/app/register")
async def app_register(req: AppRegisterRequest, db: AsyncSession = Depends(get_db)):
    """Android 首次签发：device_id 幂等换取 TokenPair（T06999）。

    响应 data 与 app `TokenPair` 字段对齐；额外返回 user_id/openid/created 便于
    B 端核对与客户端日志，客户端可忽略。
    """
    svc = UserService(db)
    data = await svc.register_device(req.device_id)
    return success(data=data)


class LoginRequest(BaseModel):
    """微信登录请求体。code 来自小程序 wx.login 调用。"""
    # 微信 wx.login 返回的 code 长度约 128 字符以内、5 分钟有效
    # 加长度约束避免前端误传超大字符串或空值穿透到微信 API 调用
    code: str = Field(..., min_length=1, max_length=128, description="微信登录 code")


@router.post("/login")
async def login(req: LoginRequest, db: AsyncSession = Depends(get_db)):
    # 微信登录涉及外部调用，任何异常统一包装为业务错误码 1001
    try:
        svc = UserService(db)
        data = await svc.login_by_code(req.code)
        return success(data=data)
    except BizError:
        raise
    except Exception:
        # 不把底层异常详情返回给客户端（可能含 URL/SQL/密钥片段），
        # 完整堆栈记录到日志便于排障；客户端只看到通用 message
        logger.exception("微信登录失败 code={}", req.code)
        raise BizError(code=1001, message="微信登录失败，请稍后重试")


@router.post("/logout")
async def logout(
    db: AsyncSession = Depends(get_db),
    user: UserPayload = Depends(get_current_user),
):
    # 登出仅写黑名单，无需事务；jti+exp 已在鉴权时从 JWT 解析
    svc = UserService(db)
    await svc.logout(jti=user.jti, exp=user.exp, user_id=user.user_id)
    return success(data={"success": True})


class AppRefreshRequest(BaseModel):
    """Android 端刷新令牌请求体（app core/network/TokenModels.kt 契约）。"""
    refresh_token: str = Field(..., min_length=20, max_length=2048)


@router.post("/app/refresh")
async def app_refresh(req: AppRefreshRequest, db: AsyncSession = Depends(get_db)):
    """Android 端刷新令牌（T06958 补齐契约）：校验旧 refresh_token → 轮换铸新 TokenPair。

    响应 data：{"access_token", "refresh_token", "expires_in"}，与 app TokenPair 字段对齐。

    设计要点：
    - 接受 type ∈ {user, app_refresh} 的有效 JWT。app 登录链路落地前 C 端仅有 user 型
      token，两种类型等权（bearer 凭据本身即信任锚，接受 user 型不引入提权面）；
      app_refresh 供后续 app 专属登录链路签发专用刷新令牌。
    - 轮换即一次性使用：旧 token 的 jti 立即入黑名单，防重放。
    - 失败统一 http_status=401，与 app 侧 TokenAuthenticator 的失败处理对齐。
    """
    try:
        payload = decode_token(req.refresh_token)
    except Exception:
        # PyJWTError 系（过期/签名错）与格式错误统一按 401 处理，不回显细节
        raise BizError(code=401, message="refresh_token 无效或已过期", http_status=401)

    token_type = payload.get("type")
    jti = payload.get("jti")
    sub = payload.get("sub")
    if token_type not in ("user", "app_refresh") or not jti or sub is None:
        raise BizError(code=401, message="token 类型不支持刷新", http_status=401)

    if await is_in_blacklist(str(jti)):
        raise BizError(code=401, message="refresh_token 已被使用或已失效", http_status=401)

    try:
        user_id = int(sub)
    except (TypeError, ValueError):
        raise BizError(code=401, message="refresh_token 无效", http_status=401)
    user = await db.get(User, user_id)
    if user is None:
        raise BizError(code=401, message="用户不存在", http_status=401)

    # 轮换：旧 token 一次性作废（黑名单 TTL 对齐其剩余有效期；SQLite 存 naive UTC）
    exp_ts = int(payload["exp"])
    expires_at = datetime.fromtimestamp(exp_ts, tz=timezone.utc).replace(tzinfo=None)
    remaining_ttl = max(exp_ts - int(datetime.now(timezone.utc).timestamp()), 1)
    await add_to_blacklist(str(jti), "user", user.id, expires_at, remaining_ttl)

    access_token, _access_jti, access_expires_in = create_access_token(
        str(user.id), token_type="user"
    )
    refresh_token, _refresh_jti, _ = create_access_token(
        str(user.id), token_type="user"
    )
    logger.info("[app_refresh] 轮换成功 user_id={} old_jti={}", user.id, jti)
    return success(data={
        "access_token": access_token,
        "refresh_token": refresh_token,
        "expires_in": access_expires_in,
    })
