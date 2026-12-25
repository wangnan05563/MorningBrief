"""工作流可靠性加固测试：RSS 降级、内容安全本地兜底、质量审核阻断、
BGM 兜底、确定性错误免重试、每日失败聚合告警。
"""
from datetime import date, timedelta
from types import SimpleNamespace

import pytest
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

from app.core.timeutil import localnow_naive
from app.database import Base, normalize_metadata_for_sqlite
from app.models import Script, Workflow, WorkflowStep
from app.models.material import Material, MaterialStatus
from app.models.notification_log import NotificationLog
from app.models.workflow import WorkflowSource, WorkflowStatus
from app.services import quality_check_service as qc
from app.services import workflow_failure_digest as digest
from app.services.content_security_service import ContentSecurityService
from app.services.workflow_scheduler import (
    QualityCheckBlockedError,
    StepFailedError,
    WorkflowScheduler,
)


# ---------- RSS 源健康自动降级 ----------

class _FakeRssResp:
    def __init__(self, status_code=200, content_type="application/rss+xml"):
        self.status_code = status_code
        self.headers = {"content-type": content_type}
        self.text = "error" if status_code >= 400 else "<rss/>"


class _FakeRssClient:
    def __init__(self, status_code=500):
        self.status_code = status_code

    async def __aenter__(self):
        return self

    async def __aexit__(self, *exc):
        return False

    async def head(self, *args, **kwargs):
        return _FakeRssResp(self.status_code)

    async def get(self, *args, **kwargs):
        return _FakeRssResp(self.status_code)


@pytest.mark.asyncio
async def test_rss_source_auto_degrades_after_three_failures_and_recovers(monkeypatch):
    from app.services import rss_source_service as svc

    source = {"name": "坏源", "url": "https://bad.example/rss", "category_hint": "科技"}
    monkeypatch.setattr(svc, "load_rss_sources", lambda: [source])
    saved = dict(svc._SOURCE_STATUS)
    svc._SOURCE_STATUS.clear()
    try:
        monkeypatch.setattr(
            svc.httpx, "AsyncClient", lambda *a, **k: _FakeRssClient(500)
        )
        r1 = await svc.check_all_sources()
        r2 = await svc.check_all_sources()
        r3 = await svc.check_all_sources()
        assert r1["sources"][0]["degraded"] is False
        assert r2["sources"][0]["degraded"] is False
        assert r3["sources"][0]["degraded"] is True
        assert "连续巡检失败 3 次" in r3["sources"][0]["degraded_reason"]
        assert await svc.get_degraded_source_pairs() >= {
            ("坏源", "https://bad.example/rss")
        }

        monkeypatch.setattr(
            svc.httpx, "AsyncClient", lambda *a, **k: _FakeRssClient(200)
        )
        r4 = await svc.check_all_sources()
        assert r4["sources"][0]["degraded"] is False
        assert "坏源" not in {n for n, _ in await svc.get_degraded_source_pairs()}
    finally:
        svc._SOURCE_STATUS.clear()
        svc._SOURCE_STATUS.update(saved)


@pytest.mark.asyncio
async def test_rss_check_persists_only_when_requested(monkeypatch):
    from app.services import rss_source_service as svc

    source = {"name": "持久化源", "url": "https://ok.example/rss", "category_hint": "科技"}
    monkeypatch.setattr(svc, "load_rss_sources", lambda: [source])
    monkeypatch.setattr(
        svc.httpx, "AsyncClient", lambda *a, **k: _FakeRssClient(200)
    )
    calls = []

    async def fake_persist(rows):
        calls.append(rows)

    monkeypatch.setattr(svc, "_persist_statuses", fake_persist)
    await svc.check_all_sources()
    assert calls == []
    await svc.check_all_sources(persist=True)
    assert len(calls) == 1


# ---------- 内容安全本地敏感词兜底 ----------

@pytest.mark.asyncio
async def test_content_security_local_fallback_when_wx_unavailable(monkeypatch):
    async def no_token():
        return None

    monkeypatch.setattr(
        ContentSecurityService, "_get_access_token", staticmethod(no_token)
    )
    res = await ContentSecurityService.check_text("这是最佳的选择")
    assert res["skipped"] is True
    assert res["safe"] is False
    assert res["fallback_used"] is True
    assert res["detail"][0]["source"] == "local_sensitive_words"
    assert res["detail"][0]["word"] == "最佳"

    clean = await ContentSecurityService.check_text("今天天气很好")
    assert clean["skipped"] is True
    assert clean["safe"] is True
    assert clean["detail"] == []


@pytest.mark.asyncio
async def test_content_security_merges_local_hits_when_wx_passes(monkeypatch):
    async def token():
        return "fake"

    class _Resp:
        def json(self):
            return {"errcode": 0, "result": [{"suggest": "pass", "label": 0}]}

    class _Client:
        def __init__(self, *a, **k):
            pass

        async def __aenter__(self):
            return self

        async def __aexit__(self, *exc):
            return False

        async def post(self, *a, **k):
            return _Resp()

    import app.services.content_security_service as cs
    monkeypatch.setattr(ContentSecurityService, "_get_access_token", staticmethod(token))
    monkeypatch.setattr(cs.httpx, "AsyncClient", _Client)
    res = await ContentSecurityService.check_text("这是最佳的选择")
    assert res["safe"] is False
    assert res["skipped"] is False
    assert any(d.get("source") == "local_sensitive_words" for d in res["detail"])


# ---------- 质量审核阻断 ----------

@pytest.fixture
async def qc_session(monkeypatch):
    normalize_metadata_for_sqlite()
    engine = create_async_engine("sqlite+aiosqlite:///:memory:", echo=False)
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    local = async_sessionmaker(engine, class_=AsyncSession, expire_on_commit=False)
    monkeypatch.setattr(qc, "AsyncSessionLocal", local)
    yield local
    await engine.dispose()


async def _seed_quality_script(local):
    async with local() as s:
        s.add(Workflow(
            id="wf-qc", episode_date=date.today(),
            source=WorkflowSource.manual.value, status=WorkflowStatus.running.value,
        ))
        mat = Material(
            id=101, source="src", source_type="list", title="t", content="原文",
            url="https://example.com/1", status=MaterialStatus.selected.value,
        )
        s.add(mat)
        script = Script(
            workflow_id="wf-qc", episode_date=date.today(), full_text="正文",
            segments=[
                {"seq": 1, "title": "一", "content": "正文一", "material_ids": [101]},
                {"seq": 2, "title": "二", "content": "正文二", "material_ids": [101]},
                {"seq": 3, "title": "三", "content": "正文三", "material_ids": [101]},
            ],
            total_words=9, status="draft",
        )
        s.add(script)
        await s.commit()
        return script.id


@pytest.mark.asyncio
async def test_quality_check_high_issue_blocks(qc_session, monkeypatch):
    from app.workflow.llm import rewriter

    script_id = await _seed_quality_script(qc_session)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_ENABLED", True)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_BLOCK_ENABLED", True)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_BLOCK_SEVERITY", "high")
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_ALERT_SEVERITY", "medium")

    async def fake_llm(prompt):
        return (
            '{"pass": false, "issues": [{"seq": 1, "issue_type": "fact_anchor",'
            ' "severity": "high", "evidence": "错配", "suggestion": "改"}]}'
        )

    monkeypatch.setattr(rewriter, "_call_llm", fake_llm)
    result = await qc.run_quality_check("wf-qc", script_id)
    summary = result["quality_check"]
    assert summary["blocked"] is True
    assert summary["block_count"] == 1
    assert summary["blocking_issues"][0]["issue_type"] == "fact_anchor"


@pytest.mark.asyncio
async def test_quality_check_medium_issue_only_alerts(qc_session, monkeypatch):
    from app.workflow.llm import rewriter

    script_id = await _seed_quality_script(qc_session)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_ENABLED", True)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_BLOCK_ENABLED", True)
    monkeypatch.setattr(qc.settings, "QUALITY_CHECK_BLOCK_SEVERITY", "high")

    async def fake_llm(prompt):
        return (
            '{"pass": false, "issues": [{"seq": 1, "issue_type": "hook",'
            ' "severity": "medium", "evidence": "一般", "suggestion": "改"}]}'
        )

    monkeypatch.setattr(rewriter, "_call_llm", fake_llm)
    result = await qc.run_quality_check("wf-qc", script_id)
    summary = result["quality_check"]
    assert summary["blocked"] is False
    assert summary["block_count"] == 0
    assert summary["issue_count"] == 1


# ---------- 确定性错误免重试 ----------

class _DeterministicError(Exception):
    non_retryable = True


@pytest.mark.asyncio
async def test_run_step_non_retryable_fails_immediately():
    scheduler = WorkflowScheduler()
    calls = {"func": 0, "status": []}

    async def fake_create(*a, **k):
        return SimpleNamespace(id=1)

    async def fake_update(step_id, status, **kwargs):
        calls["status"].append((status, kwargs))

    scheduler._create_step_record = fake_create
    scheduler._update_step_status = fake_update
    scheduler._publish_event = lambda *a, **k: None

    async def failing_func(ctx):
        calls["func"] += 1
        raise _DeterministicError("无 pending 素材")

    with pytest.raises(StepFailedError) as ei:
        await scheduler._run_step(
            "wf-1", SimpleNamespace(value="rewrite"), 2, failing_func, {},
        )
    assert calls["func"] == 1
    assert ei.value.step_name == "rewrite"
    assert any(s[0].value == "failed" for s in calls["status"])


def test_quality_anchor_keeps_full_material_and_marks_truncation(monkeypatch):
    """锚点默认保留 4000 字全文（避免 400 字截断误判 later 细节为编造），超长时标明截断。"""
    from app.services import quality_check_service as qc_mod  # noqa: F811

    monkeypatch.setattr(qc_mod.settings, "QUALITY_CHECK_ANCHOR_MAX_CHARS", 4000)
    full_text = "前文" * 1000 + "能元澎湃团队在做逐时供电承诺"
    short_material = SimpleNamespace(
        source="钛媒体", title="算力离网", content=full_text,
    )
    anchors = qc_mod._build_material_anchors({580: short_material})
    assert "能元澎湃团队在做逐时供电承诺" in anchors
    assert "原文在此处截断" not in anchors

    long_material = SimpleNamespace(
        source="测试", title="超长", content="字" * 4500,
    )
    truncated = qc_mod._build_material_anchors({581: long_material})
    assert "原文在此处截断" in truncated


def test_quality_blocked_error_is_non_retryable():
    assert QualityCheckBlockedError.non_retryable is True
    err = QualityCheckBlockedError("x", [{"seq": 1}])
    assert err.failure_details == [{"seq": 1}]


# ---------- BGM 兜底 ----------

def test_default_bgm_fallback_exists():
    from app.workflow.stitch.concat import _resolve_fallback_bgm_path
    path = _resolve_fallback_bgm_path()
    assert path is not None and path.is_file() and path.stat().st_size > 1000


@pytest.mark.asyncio
async def test_resolve_channel_bgm_never_silent_when_assets_missing(monkeypatch):
    from app.workflow.stitch import concat
    monkeypatch.setattr(concat.settings, "BGM_PATH", "assets/does-not-exist.mp3")
    _slug, bgm_path, *_ = await concat._resolve_channel_bgm(None)
    assert bgm_path is not None and bgm_path.is_file()


# ---------- 每日工作流失败聚合告警 ----------

class _FakeHub:
    def __init__(self):
        self.calls = []

    async def send(self, event):
        self.calls.append(event)
        return {
            "total": 1, "success": 1, "failed": 0, "suppressed": 0,
            "results": [SimpleNamespace(channel="webhook", success=True, error="")],
        }


@pytest.mark.asyncio
async def test_daily_failure_digest_aggregates_and_dedups(db_session, monkeypatch):
    now = localnow_naive()
    today = now.date()
    db_session.add_all([
        Workflow(
            id="wf-ok", episode_date=today, source=WorkflowSource.cron.value,
            status=WorkflowStatus.success.value, started_at=now,
        ),
        Workflow(
            id="wf-fail-1", episode_date=today, source=WorkflowSource.cron.value,
            status=WorkflowStatus.failed.value, started_at=now,
        ),
        Workflow(
            id="wf-fail-2", episode_date=today, source=WorkflowSource.cron.value,
            status=WorkflowStatus.failed.value, started_at=now,
            channel_id=None,
        ),
        WorkflowStep(
            workflow_id="wf-fail-1", step_name="rewrite", status="failed",
            error="当日无 pending 素材\n第二行细节",
        ),
        WorkflowStep(
            workflow_id="wf-fail-2", step_name="stitch", status="failed",
            error="节目时长 100s 严重不足",
        ),
    ])
    await db_session.commit()

    report = await digest.detect_daily_failures(db_session, day=today, now=now)
    assert report.total == 3
    assert report.success == 1
    assert report.failed == 2
    assert {i["workflow_id"] for i in report.items} == {"wf-fail-1", "wf-fail-2"}
    assert any(i["step"] == "rewrite" and i["error"] == "当日无 pending 素材"
               for i in report.items)

    hub = _FakeHub()
    monkeypatch.setattr("app.services.notifier.hub.get_notifier_hub", lambda: hub)
    monkeypatch.setattr(digest.get_settings(), "DAILY_FAILURE_ALERT_ENABLED", True)
    res1 = await digest.check_and_alert(session=db_session, now=now)
    assert res1["status"] == "success"
    assert len(hub.calls) == 1
    assert "失败 2 条" in hub.calls[0].message
    assert "rewrite" in hub.calls[0].message and "stitch" in hub.calls[0].message

    res2 = await digest.check_and_alert(session=db_session, now=now)
    assert res2["status"] == "skipped"
    assert len(hub.calls) == 1
    logs = (await db_session.execute(
        __import__("sqlalchemy").select(NotificationLog).where(
            NotificationLog.event_type == digest.EVENT_TYPE
        )
    )).scalars().all()
    assert len(logs) == 1 and logs[0].status == "success"


@pytest.mark.asyncio
async def test_daily_failure_digest_silent_when_no_failures(db_session, monkeypatch):
    now = localnow_naive()
    db_session.add(Workflow(
        id="wf-good", episode_date=now.date(), source=WorkflowSource.cron.value,
        status=WorkflowStatus.success.value, started_at=now,
    ))
    await db_session.commit()
    hub = _FakeHub()
    monkeypatch.setattr("app.services.notifier.hub.get_notifier_hub", lambda: hub)
    res = await digest.check_and_alert(session=db_session, now=now)
    assert res["status"] == "ok"
    assert hub.calls == []
    # 昨天失败不计入今天
    db_session.add(Workflow(
        id="wf-old", episode_date=(now.date() - timedelta(days=1)),
        source=WorkflowSource.cron.value, status=WorkflowStatus.failed.value,
        started_at=now - timedelta(days=1),
    ))
    await db_session.commit()
    report = await digest.detect_daily_failures(db_session, day=now.date(), now=now)
    assert report.failed == 0