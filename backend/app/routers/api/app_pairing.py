"""T06370：安卓 App 配对码登录与多端同步接口。

流程（PRD 6.4.4 / FR-APP-05 / PRD-app-pairing-v1）：
1. App `POST /pair/create`：生成 6 位配对码 + 一次性 poll_token（120s 有效）；
2. 小程序 `POST /pair/confirm`：已登录用户输入 6 位码确认绑定（单码最多尝试 3 次）；
3. App `POST /pair/poll`：轮询；确认后原子消费并下发 access/app_refresh 双 token（仅一次）；
4. App `GET /sync/snapshot`：拉取该账号的收藏（含删除墓碑）与播放进度，用于配对后合并。

安全口径：配对码与 poll_token 只存 SHA-256 摘要；过期/已使用/不存在通过业务码区分；
expected_code 使用 HTTP 200 信封，便于 App 统一展示服务端文案。
"""
import hashlib
import hmac
import secrets
import time
import uuid
from collections import deque
from datetime import timedelta

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, Field
from sqlalchemy import delete, func, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import UserPayload, get_current_user
from app.core.exceptions import BizError
from app.core.response import success
from app.core.security import create_access_token
from app.core.timeutil import localnow_naive
from app.core.write_gate import write_lock
from app.database import get_db
from app.models import (
    AppDevice,
    AppFavoriteTombstone,
    AppPairTicket,
    Favorite,
    PlayProgress,
    User,
)
from app.services.user_service import get_user_openid

router = APIRouter(prefix="/api/v1/auth/app", tags=["C端-App配对登录"])

PAIR_CODE_TTL_SECONDS = 120
PAIR_MAX_ATTEMPTS = 3
PAIR_CREATE_WINDOW_MINUTES = 10
PAIR_CREATE_MAX_PER_WINDOW = 5
TOMBSTONE_RETENTION_DAYS = 30

# 单用户单 IP 在配对码有效期窗口内最多输错 3 次（NFR-SEC-06「单码最多尝试 3 次」）。
# 错码无法落到具体票据上，只能按「用户 + 来源 IP」在内存里计数；进程重启清零可接受。
_CONFIRM_FAILURES: dict[tuple[int, str], deque[float]] = {}


def _failure_key(user_id: int, request: Request) -> tuple[int, str]:
    host = (request.client.host if request.client else "") or ""
    return (user_id, host)


def _recent_failures(key: tuple[int, str], now_ts: float) -> deque[float]:
    bucket = _CONFIRM_FAILURES.setdefault(key, deque())
    while bucket and now_ts - bucket[0] > PAIR_CODE_TTL_SECONDS:
        bucket.popleft()
    return bucket


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _to_ms(dt) -> int:
    return int(dt.timestamp() * 1000) if dt is not None else 0


def _remaining_seconds(expires_at, now) -> int:
    return max(0, int((expires_at - now).total_seconds()))


class PairCreateRequest(BaseModel):
    device_name: str | None = Field(None, max_length=128)
    device_model: str | None = Field(None, max_length=128)
    app_version: str | None = Field(None, max_length=32)
    device_id: str | None = Field(None, max_length=128)


class PairConfirmRequest(BaseModel):
    pair_code: str = Field(pattern=r"^\d{6}$")


class PairPollRequest(BaseModel):
    pair_id: str = Field(min_length=8, max_length=64)
    poll_token: str = Field(min_length=16, max_length=256)


@router.post("/pair/create")
async def create_pair_session(req: PairCreateRequest, db: AsyncSession = Depends(get_db)):
    now = localnow_naive()
    if req.device_id:
        window_start = now - timedelta(minutes=PAIR_CREATE_WINDOW_MINUTES)
        recent = (
            await db.execute(
                select(func.count(AppPairTicket.id)).where(
                    AppPairTicket.device_id == req.device_id,
                    AppPairTicket.created_at >= window_start,
                )
            )
        ).scalar() or 0
        if int(recent) >= PAIR_CREATE_MAX_PER_WINDOW:
            raise BizError(42901, "配对请求过于频繁，请稍后再试")

    # 活跃配对码去重：6 位码空间有限，避免同一时刻两个会话同码导致确认串会话
    pair_code = ""
    for _ in range(20):
        candidate = f"{secrets.randbelow(1_000_000):06d}"
        exists = (
            await db.execute(
                select(AppPairTicket.id).where(
                    AppPairTicket.pair_code_hash == _digest(candidate),
                    AppPairTicket.status == "pending",
                    AppPairTicket.expires_at > now,
                )
            )
        ).first()
        if exists is None:
            pair_code = candidate
            break
    if not pair_code:
        raise BizError(50301, "配对服务繁忙，请稍后重试", http_status=503)

    poll_token = secrets.token_urlsafe(32)
    ticket = AppPairTicket(
        id=str(uuid.uuid4()),
        pair_code_hash=_digest(pair_code),
        poll_token_hash=_digest(poll_token),
        device_id=(req.device_id or None),
        device_name=(req.device_name or "").strip()[:128],
        device_model=(req.device_model or "").strip()[:128],
        app_version=(req.app_version or "").strip()[:32],
        status="pending",
        expires_at=now + timedelta(seconds=PAIR_CODE_TTL_SECONDS),
        created_at=now,
    )
    db.add(ticket)
    await db.commit()
    return success(
        data={
            "pair_id": ticket.id,
            "pair_code": pair_code,
            "expires_in": PAIR_CODE_TTL_SECONDS,
            "poll_token": poll_token,
        }
    )


@router.post("/pair/confirm")
async def confirm_pair_session(
    req: PairConfirmRequest,
    request: Request,
    user: UserPayload = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    now = localnow_naive()
    failure_key = _failure_key(user.user_id, request)
    if len(_recent_failures(failure_key, time.monotonic())) >= PAIR_MAX_ATTEMPTS:
        raise BizError(42901, "尝试次数过多，请在 App 刷新配对码")
    async with write_lock():
        ticket = (
            await db.execute(
                select(AppPairTicket)
                .where(AppPairTicket.pair_code_hash == _digest(req.pair_code))
                .order_by(AppPairTicket.created_at.desc())
                .limit(1)
            )
        ).scalar_one_or_none()
        if ticket is None:
            _recent_failures(failure_key, time.monotonic()).append(time.monotonic())
            raise BizError(4404, "配对码不存在或已失效")
        if ticket.status in ("confirmed", "used"):
            raise BizError(41002, "配对码已使用，请在 App 刷新")
        if ticket.status == "expired" or ticket.expires_at <= now:
            ticket.status = "expired"
            await db.commit()
            raise BizError(41001, "配对码已过期，请在 App 刷新")
        if ticket.attempts >= PAIR_MAX_ATTEMPTS:
            raise BizError(42901, "尝试次数过多，请在 App 刷新配对码")
        ticket.attempts += 1
        ticket.user_id = user.user_id
        ticket.status = "confirmed"
        ticket.confirmed_at = now

        if ticket.device_id:
            device = (
                await db.execute(
                    select(AppDevice).where(
                        AppDevice.user_id == user.user_id,
                        AppDevice.device_id == ticket.device_id,
                    )
                )
            ).scalar_one_or_none()
            if device is None:
                db.add(
                    AppDevice(
                        user_id=user.user_id,
                        device_id=ticket.device_id,
                        device_name=ticket.device_name,
                        device_model=ticket.device_model,
                        app_version=ticket.app_version,
                        last_seen_at=now,
                        created_at=now,
                    )
                )
            else:
                device.device_name = ticket.device_name
                device.device_model = ticket.device_model
                device.app_version = ticket.app_version
                device.last_seen_at = now
                device.revoked_at = None
        await db.commit()
    _CONFIRM_FAILURES.pop(failure_key, None)
    return success(
        data={
            "bound": True,
            "pair_id": ticket.id,
            "expires_in": _remaining_seconds(ticket.expires_at, now),
        }
    )


@router.post("/pair/poll")
async def poll_pair_session(req: PairPollRequest, db: AsyncSession = Depends(get_db)):
    ticket = await db.get(AppPairTicket, req.pair_id)
    if ticket is None or not hmac.compare_digest(ticket.poll_token_hash, _digest(req.poll_token)):
        raise BizError(4404, "配对会话不存在或已失效")

    now = localnow_naive()
    if ticket.status == "used":
        return success(data={"status": "used", "pair_id": ticket.id})
    if ticket.status == "expired":
        return success(data={"status": "expired", "pair_id": ticket.id})
    if ticket.expires_at <= now:
        if ticket.status == "pending":
            ticket.status = "expired"
            await db.commit()
        elif ticket.status == "confirmed":
            # 用户已在小程序确认但 App 超过 120s 才来取 token：按过期处理，需重新生成
            ticket.status = "expired"
            await db.commit()
        return success(data={"status": "expired", "pair_id": ticket.id})
    if ticket.status == "pending":
        return success(
            data={
                "status": "pending",
                "pair_id": ticket.id,
                "expires_in": _remaining_seconds(ticket.expires_at, now),
            }
        )
    if ticket.status != "confirmed" or ticket.user_id is None:
        return success(data={"status": "expired", "pair_id": ticket.id})

    user = await db.get(User, ticket.user_id)
    if user is None or int(user.disabled or 0) == 1:
        raise BizError(40301, "账号不可用，无法绑定设备")

    async with write_lock():
        result = await db.execute(
            update(AppPairTicket)
            .where(AppPairTicket.id == ticket.id, AppPairTicket.status == "confirmed")
            .values(status="used", consumed_at=now)
        )
        if int(result.rowcount or 0) != 1:
            await db.rollback()
            return success(data={"status": "used", "pair_id": ticket.id})
        await db.commit()

    access_token, _, expires_in = create_access_token(str(user.id), token_type="user")
    refresh_token, _, _ = create_access_token(str(user.id), token_type="app_refresh")
    return success(
        data={
            "status": "confirmed",
            "pair_id": ticket.id,
            "access_token": access_token,
            "refresh_token": refresh_token,
            "expires_in": expires_in,
            "user": {
                "openid": user.openid,
                "nickname": user.nickname or "听友",
                "avatar": user.avatar or "",
            },
        }
    )


@router.get("/sync/snapshot")
async def get_sync_snapshot(
    user: UserPayload = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """T06370：多端合并快照（收藏含 30 天内删除墓碑 + 播放进度）。"""
    openid = await get_user_openid(db, user.user_id)

    favorite_rows = (
        await db.execute(
            select(Favorite.episode_id, Favorite.created_at)
            .where(Favorite.user_id == openid)
            .order_by(Favorite.episode_id.asc())
        )
    ).all()
    active_ids = {int(row.episode_id) for row in favorite_rows}

    tombstone_since = localnow_naive() - timedelta(days=TOMBSTONE_RETENTION_DAYS)
    tombstone_rows = (
        await db.execute(
            select(AppFavoriteTombstone.episode_id, AppFavoriteTombstone.deleted_at).where(
                AppFavoriteTombstone.user_id == openid,
                AppFavoriteTombstone.deleted_at >= tombstone_since,
            )
        )
    ).all()

    favorites = [
        {
            "episode_id": int(row.episode_id),
            "created_at": _to_ms(row.created_at),
            "updated_at": _to_ms(row.created_at),
            "deleted_at": None,
        }
        for row in favorite_rows
    ]
    for row in tombstone_rows:
        if int(row.episode_id) in active_ids:
            continue
        deleted_ms = _to_ms(row.deleted_at)
        favorites.append(
            {
                "episode_id": int(row.episode_id),
                "created_at": deleted_ms,
                "updated_at": deleted_ms,
                "deleted_at": deleted_ms,
            }
        )

    progress_rows = (
        await db.execute(
            select(PlayProgress)
            .where(PlayProgress.user_id == user.user_id)
            .order_by(PlayProgress.episode_id.asc())
        )
    ).scalars().all()
    progress = [
        {
            "episode_id": int(row.episode_id),
            "position_ms": int(row.position or 0) * 1000,
            "duration_ms": int(row.duration or 0) * 1000,
            "completed": bool(row.completed),
            "updated_at": _to_ms(row.updated_at),
            "listened_seconds": 0,
        }
        for row in progress_rows
    ]
    return success(data={"favorites": favorites, "progress": progress})