"""T06370：安卓 App 配对码登录与多端同步辅助表。

- AppPairTicket：一次性配对会话（6 位码与 poll_token 只存 SHA-256 摘要，120 秒过期）；
- AppDevice：已绑定安卓设备记录（用于设备列表/解绑与创建频控）；
- AppFavoriteTombstone：收藏删除墓碑（30 天内下发给其他端，避免旧端把已删收藏复活）。
"""
from datetime import datetime

from sqlalchemy import DateTime, Integer, String, UniqueConstraint
from sqlalchemy.orm import Mapped, mapped_column

from app.database import Base
from app.core.timeutil import localnow_naive


class AppPairTicket(Base):
    __tablename__ = "app_pair_tickets"

    id: Mapped[str] = mapped_column(String(36), primary_key=True)
    pair_code_hash: Mapped[str] = mapped_column(String(64), index=True)
    poll_token_hash: Mapped[str] = mapped_column(String(64))
    user_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    device_id: Mapped[str | None] = mapped_column(String(128), nullable=True)
    device_name: Mapped[str] = mapped_column(String(128), default="")
    device_model: Mapped[str] = mapped_column(String(128), default="")
    app_version: Mapped[str] = mapped_column(String(32), default="")
    status: Mapped[str] = mapped_column(String(16), default="pending", index=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime)
    confirmed_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    consumed_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    attempts: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=localnow_naive)


class AppDevice(Base):
    __tablename__ = "app_devices"
    __table_args__ = (UniqueConstraint("user_id", "device_id", name="uq_app_device_user_device"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(Integer, index=True)
    device_id: Mapped[str | None] = mapped_column(String(128), nullable=True, index=True)
    device_name: Mapped[str] = mapped_column(String(128), default="")
    device_model: Mapped[str] = mapped_column(String(128), default="")
    app_version: Mapped[str] = mapped_column(String(32), default="")
    last_seen_at: Mapped[datetime] = mapped_column(DateTime, default=localnow_naive)
    revoked_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=localnow_naive)


class AppFavoriteTombstone(Base):
    __tablename__ = "app_favorite_tombstones"
    __table_args__ = (UniqueConstraint("user_id", "episode_id", name="uq_app_fav_tombstone"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[str] = mapped_column(String(64), index=True)
    episode_id: Mapped[int] = mapped_column(Integer)
    deleted_at: Mapped[datetime] = mapped_column(DateTime, default=localnow_naive)