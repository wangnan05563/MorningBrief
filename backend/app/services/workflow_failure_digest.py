"""每日工作流失败聚合告警。

背景：单频道失败只停留在步骤日志和单条 workflow.failed 通知里，日更后
无人汇总时容易遗漏「今天一共挂了几个频道、都挂在哪一步」。本模块在每日
工作流触发后（默认 06:20）汇总当日失败工作流，经 NotifierHub 与 admin
收件箱各发一条聚合告警；无失败时完全静默，当日成功发过则幂等跳过。

只读查询 + 复用现有通知设施，不引入新依赖。
"""
from __future__ import annotations

from dataclasses import dataclass, field
from datetime import date, datetime, time as dt_time, timedelta, timezone
from typing import Any, Optional

from loguru import logger
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.core.timeutil import localnow_naive
from app.database import AsyncSessionLocal
from app.services.notification.log_service import LogService
from app.services.notifier import NotificationEvent

EVENT_TYPE = "system.workflow_failure_digest"
_ERROR_MAX_CHARS = 160


@dataclass
class DailyFailureReport:
    """当日工作流失败聚合报告。"""

    day: date
    total: int
    failed: int
    success: int
    items: list[dict[str, Any]] = field(default_factory=list)

    @property
    def has_failures(self) -> bool:
        return self.failed > 0

    def summary(self) -> str:
        lines = [
            f"⚠️ {self.day.isoformat()} 工作流汇总：共 {self.total} 条，"
            f"成功 {self.success} 条，失败 {self.failed} 条"
        ]
        for item in self.items:
            lines.append(
                f"- [{item.get('channel') or '未分配频道'}] {item.get('workflow_id')} "
                f"失败于「{item.get('step') or 'unknown'}」：{item.get('error') or '无错误信息'}"
            )
        return "\n".join(lines)


def _first_line(value: Any) -> str:
    lines = str(value or "").strip().splitlines()
    return lines[0][:_ERROR_MAX_CHARS] if lines else ""


async def detect_daily_failures(
    session: AsyncSession,
    *,
    day: Optional[date] = None,
    now: Optional[datetime] = None,
) -> DailyFailureReport:
    """查询指定本地日期的失败工作流及最近失败环节（只读）。"""
    now = now or localnow_naive()
    target_day = day or now.date()
    start = datetime.combine(target_day, dt_time.min).strftime("%Y-%m-%d %H:%M:%S")
    end = datetime.combine(target_day + timedelta(days=1), dt_time.min).strftime(
        "%Y-%m-%d %H:%M:%S"
    )
    total = int((await session.execute(
        text(
            "SELECT COUNT(*) FROM workflow "
            "WHERE started_at >= :start AND started_at < :end"
        ),
        {"start": start, "end": end},
    )).scalar() or 0)
    success = int((await session.execute(
        text(
            "SELECT COUNT(*) FROM workflow "
            "WHERE status = 'success' AND started_at >= :start AND started_at < :end"
        ),
        {"start": start, "end": end},
    )).scalar() or 0)
    rows = (await session.execute(
        text(
            "SELECT w.id, COALESCE(c.name, '未分配频道') AS channel_name, w.error, "
            "(SELECT s.step_name FROM workflow_step s "
            " WHERE s.workflow_id = w.id AND s.status = 'failed' "
            " ORDER BY s.id DESC LIMIT 1) AS failed_step, "
            "(SELECT s.error FROM workflow_step s "
            " WHERE s.workflow_id = w.id AND s.status = 'failed' "
            " ORDER BY s.id DESC LIMIT 1) AS step_error "
            "FROM workflow w LEFT JOIN channel c ON c.id = w.channel_id "
            "WHERE w.status = 'failed' AND w.started_at >= :start AND w.started_at < :end "
            "ORDER BY w.id"
        ),
        {"start": start, "end": end},
    )).all()
    items = [
        {
            "workflow_id": row[0],
            "channel": row[1],
            "step": row[3] or "unknown",
            "error": _first_line(row[4] or row[2]) or "无错误信息",
        }
        for row in rows
    ]
    return DailyFailureReport(
        day=target_day,
        total=total,
        failed=len(items),
        success=success,
        items=items,
    )


def _as_local_dt(value: Any) -> datetime:
    """把 notification_log.created_at（SQLite UTC naive）转为本地 tz-aware。"""
    dt = value if isinstance(value, datetime) else datetime.fromisoformat(str(value))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone()


async def _already_sent_today(session: AsyncSession, now: datetime) -> bool:
    row = (await session.execute(
        text(
            "SELECT created_at FROM notification_log "
            "WHERE event_type = :et AND status = 'success' "
            "ORDER BY created_at DESC LIMIT 1"
        ),
        {"et": EVENT_TYPE},
    )).scalar()
    if not row:
        return False
    return _as_local_dt(row).date() == now.date()


async def _write_admin_inbox(session: AsyncSession, report: DailyFailureReport) -> None:
    """同步写入 admin 站内收件箱（失败不影响外部告警主流程）。"""
    try:
        from app.services import mobile_service
        await mobile_service.notify_admins(
            session,
            "alert",
            "critical",
            f"今日工作流失败汇总（{report.failed} 条）",
            report.summary(),
            {"path": "/m/manage/queue"},
            f"workflow.failure_digest:{report.day.isoformat()}",
        )
        await session.commit()
    except Exception as e:
        logger.warning("[daily_failure_digest] 写入 admin 收件箱失败（忽略）: {}", e)
        try:
            await session.rollback()
        except Exception:
            pass


async def check_and_alert(
    session: Optional[AsyncSession] = None,
    *,
    day: Optional[date] = None,
    now: Optional[datetime] = None,
) -> dict[str, Any]:
    """检测当日失败聚合并在有失败时告警（幂等：当日成功发过即跳过）。"""
    settings = get_settings()
    if not settings.DAILY_FAILURE_ALERT_ENABLED:
        return {"status": "disabled"}
    own_session = session is None
    if own_session:
        session = AsyncSessionLocal()
    try:
        now = now or localnow_naive()
        report = await detect_daily_failures(session, day=day, now=now)
        if not report.has_failures:
            return {"status": "ok", "report": report}
        if await _already_sent_today(session, now):
            logger.info("[daily_failure_digest] 当日已发送过，跳过")
            return {"status": "skipped", "reason": "今日已告警", "report": report}

        await _write_admin_inbox(session, report)
        title = f"【MorningBrief】每日工作流失败汇总（{report.failed} 条）"
        event = NotificationEvent(
            title=title,
            message=report.summary(),
            severity="critical",
            source="daily_failure_digest",
            extra={"event_type": EVENT_TYPE},
        )
        from app.services.notifier.hub import get_notifier_hub
        result = await get_notifier_hub().send(event)
        status, err = _send_status(result)
        payload = {
            "day": report.day.isoformat(),
            "total": report.total,
            "failed": report.failed,
            "success": report.success,
            "summary": report.summary(),
            "items": report.items,
            "channels": [
                {
                    "channel": getattr(r, "channel", ""),
                    "success": bool(getattr(r, "success", False)),
                    "error": getattr(r, "error", "") or "",
                }
                for r in (result.get("results") or [])
            ],
        }
        await LogService(session).create_log(
            event_type=EVENT_TYPE,
            channel="multi",
            title=title,
            status=status,
            error=err,
            payload=payload,
        )
        logger.warning(
            "[daily_failure_digest] {} status={} result={}", title, status, result,
        )
        return {"status": status, "report": report, "send": result}
    finally:
        if own_session:
            await session.close()


def _send_status(result: dict[str, Any]) -> tuple[str, str]:
    """把 NotifierHub 发送结果折算为 (status, error)。"""
    if result.get("total", 0) == 0:
        return "failed", "未配置任何通知渠道"
    if result.get("suppressed", 0) > 0:
        return "suppressed", "免打扰时段静默"
    if result.get("success", 0) > 0:
        return "success", ""
    return "failed", "所有渠道发送失败"