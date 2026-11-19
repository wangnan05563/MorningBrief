from contextlib import asynccontextmanager
from datetime import date
import pytest
from sqlalchemy import select

from app.core.exceptions import ParamError
from app.models import Workflow, WorkflowStep
from app.models.channel import Channel
from app.models.workflow import (
    WorkflowSource,
    WorkflowStatus,
    WorkflowStepName,
    WorkflowStepStatus,
)
from app.services.workflow_scheduler import WorkflowScheduler


def _patch_scheduler_session(monkeypatch, db_session):
    from app.services import workflow_scheduler as scheduler_module

    @asynccontextmanager
    async def session_factory():
        yield db_session

    monkeypatch.setattr(scheduler_module, "AsyncSessionLocal", session_factory)


async def _add_workflow(db_session, workflow_id="wf-original"):
    # conftest 启用了 PRAGMA foreign_keys=ON，需先插入 channel 记录满足外键约束
    channel = Channel(id=7, name="test-channel")
    db_session.add(channel)
    await db_session.flush()
    workflow = Workflow(
        id=workflow_id,
        episode_date=date(2026, 7, 12),
        source=WorkflowSource.manual,
        status=WorkflowStatus.failed,
        channel_id=7,
        priority=8,
    )
    db_session.add(workflow)
    await db_session.commit()
    return workflow


async def _add_step(db_session, workflow_id, name, status, result=None):
    step = WorkflowStep(
        workflow_id=workflow_id,
        step_name=name,
        status=status,
        result=result,
    )
    db_session.add(step)
    await db_session.commit()
    return step


@pytest.mark.asyncio
async def test_retry_tts_deletes_failed_step_and_preserves_prior_success(
    db_session, monkeypatch,
):
    """原工作流重跑：删除 from_step 及其之后的步骤，保留之前的成功步骤。"""
    _patch_scheduler_session(monkeypatch, db_session)
    scheduler = WorkflowScheduler()
    await _add_workflow(db_session)
    await _add_step(
        db_session, "wf-original", WorkflowStepName.crawl,
        WorkflowStepStatus.success, {"material_count": 6},
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.rewrite,
        WorkflowStepStatus.success, {"script_id": 42},
    )
    # T01712 起 rewrite 与 tts 之间插入 quality_check，从 tts 重跑时它属于
    # 保留步骤，须有成功记录
    await _add_step(
        db_session, "wf-original", WorkflowStepName.quality_check,
        WorkflowStepStatus.success,
        {"quality_check": {"passed": True, "issue_count": 0, "alert_count": 0,
                            "skipped": False, "skipped_reason": None}},
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.tts,
        WorkflowStepStatus.failed,
    )

    # mock 入队操作，避免触发真实 PriorityQueue
    class _FakeQueue:
        async def put(self, item):
            pass
    monkeypatch.setattr(scheduler, "_queue", _FakeQueue())
    returned_id = await scheduler.retry_workflow(
        "wf-original", "tts", "admin",
    )

    # 返回原 workflow_id，不创建新工作流
    assert returned_id == "wf-original"
    wf = await db_session.get(Workflow, "wf-original")
    assert wf.status == "queued"
    assert wf.error is None
    assert wf.finished_at is None
    # 保留 crawl/rewrite/quality_check 成功步骤，删除 failed 的 tts 步骤
    steps = (await db_session.execute(
        select(WorkflowStep).where(WorkflowStep.workflow_id == "wf-original")
        .order_by(WorkflowStep.id)
    )).scalars().all()
    assert [step.step_name for step in steps] == [
        "crawl", "rewrite", "quality_check",
    ]
    assert [step.status for step in steps] == ["success", "success", "success"]
    assert steps[1].result == {"script_id": 42}


@pytest.mark.asyncio
async def test_retry_tts_rejects_missing_rewrite_output(db_session, monkeypatch):
    _patch_scheduler_session(monkeypatch, db_session)
    scheduler = WorkflowScheduler()
    await _add_workflow(db_session)
    await _add_step(
        db_session, "wf-original", WorkflowStepName.crawl,
        WorkflowStepStatus.success, {"material_count": 6},
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.rewrite,
        WorkflowStepStatus.success,
    )
    # 补齐 quality_check 成功记录，让校验走到 rewrite 缺 result 的分支
    await _add_step(
        db_session, "wf-original", WorkflowStepName.quality_check,
        WorkflowStepStatus.success,
        {"quality_check": {"passed": True, "issue_count": 0, "alert_count": 0,
                            "skipped": False, "skipped_reason": None}},
    )

    with pytest.raises(ParamError, match="rewrite"):
        await scheduler.retry_workflow("wf-original", "tts", "admin")


@pytest.mark.asyncio
async def test_retry_tts_allows_empty_crawl_result_for_manual_trigger(
    db_session, monkeypatch,
):
    """手动触发 skip_crawl=true 时 crawl 成功但 result 为空，不应阻断断点续跑。"""
    _patch_scheduler_session(monkeypatch, db_session)
    scheduler = WorkflowScheduler()
    await _add_workflow(db_session)
    await _add_step(
        db_session, "wf-original", WorkflowStepName.crawl,
        WorkflowStepStatus.success, None,
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.rewrite,
        WorkflowStepStatus.success, {"script_id": 42},
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.quality_check,
        WorkflowStepStatus.success,
        {"quality_check": {"passed": True, "issue_count": 0, "alert_count": 0,
                            "skipped": False, "skipped_reason": None}},
    )
    await _add_step(
        db_session, "wf-original", WorkflowStepName.tts,
        WorkflowStepStatus.failed,
    )

    class _FakeQueue:
        async def put(self, item):
            pass
    monkeypatch.setattr(scheduler, "_queue", _FakeQueue())

    returned_id = await scheduler.retry_workflow("wf-original", "tts", "admin")

    assert returned_id == "wf-original"
    steps = (await db_session.execute(
        select(WorkflowStep).where(WorkflowStep.workflow_id == "wf-original")
        .order_by(WorkflowStep.id)
    )).scalars().all()
    assert [step.step_name for step in steps] == [
        "crawl", "rewrite", "quality_check",
    ]


@pytest.mark.asyncio
async def test_resumed_tts_workflow_restores_rewrite_context(db_session, monkeypatch):
    _patch_scheduler_session(monkeypatch, db_session)
    scheduler = WorkflowScheduler()
    await _add_workflow(db_session, workflow_id="wf-retry")
    await _add_step(
        db_session, "wf-retry", WorkflowStepName.crawl,
        WorkflowStepStatus.success, {"material_count": 6},
    )
    await _add_step(
        db_session, "wf-retry", WorkflowStepName.rewrite,
        WorkflowStepStatus.success, {"script_id": 42},
    )

    completed, context = await scheduler._load_completed_step_context("wf-retry")

    assert completed == {WorkflowStepName.crawl, WorkflowStepName.rewrite}
    assert context["script_id"] == 42
