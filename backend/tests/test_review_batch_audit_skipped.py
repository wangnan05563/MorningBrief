"""批量审核审计摘要必须带上 skipped 明细与计数（M2 回归）。

前端 `reviewAuditSummary` 在 `detail.review_ids` 存在时读 `skipped` / `skipped_count`；
后端此前只写 succeeded/failed，导致「跳过 N 条」永远显示 0。
"""
import json
from types import SimpleNamespace

import pytest
from sqlalchemy import select

from app.models import AuditLog
from app.routers.admin.reviews import BatchActionRequest, batch_handle_action
from app.services.review_service import ReviewService


@pytest.mark.asyncio
async def test_batch_reject_audit_records_skipped_entries(db_session, monkeypatch):
    async def fake_batch(self, **kwargs):
        return {
            "succeeded": [],
            "skipped": [{"id": 2, "reason": "已审核过"}],
            "failed": [{"id": 3, "reason": "记录不存在"}],
        }

    monkeypatch.setattr(ReviewService, "batch_handle_action", fake_batch)
    req = BatchActionRequest(review_ids=[1, 2, 3], action="reject", reason="内容不合规")
    resp = await batch_handle_action(
        req=req,
        db=db_session,
        admin=SimpleNamespace(username="admin", admin_id=1),
    )

    assert resp["data"]["skipped"] == [{"id": 2, "reason": "已审核过"}]

    row = (
        await db_session.execute(select(AuditLog).where(AuditLog.action == "batch_reject"))
    ).scalars().one()
    detail = json.loads(row.detail)
    assert detail["review_ids"] == [1, 2, 3]
    assert detail["skipped"] == [{"id": 2, "reason": "已审核过"}]
    assert detail["skipped_count"] == 1
    assert detail["succeeded_count"] == 0
    assert detail["failed_count"] == 1
