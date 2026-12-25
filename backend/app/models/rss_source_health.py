"""RSS 源健康巡检状态模型。

每 2 小时巡检一次 rss.yaml 中的通用 RSS 源，连续失败达到阈值的源标记为
degraded（自动降级），crawler 加载源时跳过已降级源，避免每次采集都在
404/403/SSL 失效源上浪费超时与日志噪音。源恢复可达后自动解除降级。
"""
from datetime import datetime

from sqlalchemy import Boolean, DateTime, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column
from sqlalchemy.sql import func

from app.database import Base


class RssSourceHealth(Base):
    """RSS 源健康状态表（按源名称唯一，URL 变化时视为新源重新评估）。"""

    __tablename__ = "rss_source_health"
    __table_args__ = {"comment": "RSS 源健康巡检状态表"}

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(
        String(128), nullable=False, unique=True, index=True, comment="源名称",
    )
    url: Mapped[str] = mapped_column(String(512), nullable=False, default="", comment="源 URL")
    category_hint: Mapped[str | None] = mapped_column(
        String(32), nullable=True, comment="频道类别提示",
    )
    status: Mapped[str] = mapped_column(
        String(16), nullable=False, default="unknown", comment="ok / fail / unknown",
    )
    consecutive_failures: Mapped[int] = mapped_column(
        Integer, nullable=False, default=0, comment="连续失败次数",
    )
    degraded: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False, comment="是否自动降级（采集时跳过）",
    )
    degraded_reason: Mapped[str] = mapped_column(
        Text, nullable=False, default="", comment="降级原因",
    )
    last_check: Mapped[str | None] = mapped_column(
        String(32), nullable=True, comment="最近巡检时间（本地 naive ISO）",
    )
    latency_ms: Mapped[int] = mapped_column(Integer, nullable=False, default=0, comment="巡检延迟 ms")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True, comment="最近一次错误")
    updated_at: Mapped[datetime] = mapped_column(
        DateTime, server_default=func.now(), onupdate=func.now(), nullable=False,
    )