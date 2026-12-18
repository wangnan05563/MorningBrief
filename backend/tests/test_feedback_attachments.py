"""反馈附件上传/下载测试（T06375 / REQ-026 P1）。

覆盖两层：
- service 层：base64 解码、MIME 白名单、魔数嗅探、大小/数量上限、文件名清洗、
  落盘/解析/删除与路径穿越防护、脏数据容错。
- 路由层：POST /api/v1/feedbacks 带附件落库落盘、非法附件 400 且不写库、
  管理端列表返回附件元数据、附件下载鉴权与 404。

附件目录通过 monkeypatch 指向 pytest tmp_path，不触碰 backend/data 真实目录。
"""
import base64
import json

import pytest

from app.core.exceptions import BizError
from app.models import Feedback, User
from app.services import feedback_attachment_service as svc

PNG_BYTES = b"\x89PNG\r\n\x1a\n" + b"\x00" * 32
JPEG_BYTES = b"\xff\xd8\xff\xe0" + b"\x00" * 16
TEXT_BYTES = "崩溃日志：NullPointerException\n".encode("utf-8")


def _b64(data: bytes) -> str:
    return base64.b64encode(data).decode("ascii")


def _attach(name: str, mime: str, data: bytes | str) -> dict:
    raw = data.encode("utf-8") if isinstance(data, str) else data
    return {"name": name, "mime": mime, "content_base64": _b64(raw)}


@pytest.fixture(autouse=True)
def _bypass_blacklist(monkeypatch):
    """鉴权依赖会查真实 SQLite 的 jwt_blacklist；单测里直接放行，避免依赖开发库 schema。"""
    async def _not_blacklisted(_jti: str) -> bool:
        return False

    monkeypatch.setattr("app.core.auth.is_in_blacklist", _not_blacklisted)


@pytest.fixture
def attachment_dir(tmp_path, monkeypatch):
    """把反馈附件根目录重定向到 tmp_path，避免污染真实 data 目录。"""
    monkeypatch.setattr(svc, "resolve_feedback_attachment_dir", lambda: tmp_path)
    return tmp_path


@pytest.fixture
async def seeded_user(db_session):
    """预置 id=1 的 C 端用户，与 user_token fixture 的 user_id='1' 对齐。"""
    user = User(id=1, openid="openid-feedback-attach", nickname="反馈附件用户")
    db_session.add(user)
    await db_session.commit()
    return user


# ==========================================================================
# service 层
# ==========================================================================


class TestDecodeAttachments:
    async def test_accepts_png_and_text(self):
        decoded = svc.decode_attachments([
            _attach("shot.png", "image/png", PNG_BYTES),
            _attach("crash.txt", "text/plain", TEXT_BYTES),
        ])
        assert [d["mime"] for d in decoded] == ["image/png", "text/plain"]
        assert decoded[0]["data"] == PNG_BYTES
        assert decoded[1]["data"] == TEXT_BYTES

    async def test_empty_list_returns_empty(self):
        assert svc.decode_attachments([]) == []
        assert svc.decode_attachments(None) == []

    async def test_rejects_bad_base64(self):
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([{"name": "a.png", "mime": "image/png", "content_base64": "!!!not-b64"}])
        assert ei.value.code == 400

    async def test_rejects_unsupported_mime(self):
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([_attach("evil.sh", "application/x-sh", b"#!/bin/sh\n")])
        assert ei.value.code == 400
        assert "不支持" in ei.value.message

    async def test_rejects_mime_magic_mismatch(self):
        # 声明 image/jpeg 但内容实际是 PNG
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([_attach("fake.jpg", "image/jpeg", PNG_BYTES)])
        assert ei.value.code == 400

    async def test_rejects_oversized_single_file(self):
        big = PNG_BYTES + b"\x00" * svc.MAX_ATTACHMENT_BYTES
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([_attach("big.png", "image/png", big)])
        assert ei.value.code == 400

    async def test_rejects_too_many_attachments(self):
        one = _attach("a.png", "image/png", PNG_BYTES)
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([one] * (svc.MAX_ATTACHMENTS + 1))
        assert ei.value.code == 400

    async def test_rejects_total_over_limit(self):
        # 3 × 1.5MB PNG：单文件合法但累计超过 4MB
        chunk = PNG_BYTES + b"\x00" * (1536 * 1024 - len(PNG_BYTES))
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([_attach(f"{i}.png", "image/png", chunk) for i in range(3)])
        assert ei.value.code == 400

    async def test_rejects_binary_in_text(self):
        with pytest.raises(BizError) as ei:
            svc.decode_attachments([_attach("a.txt", "text/plain", b"abc\x00def")])
        assert ei.value.code == 400

    async def test_rejects_non_utf8_text(self):
        with pytest.raises(BizError):
            svc.decode_attachments([{"name": "a.txt", "mime": "text/plain", "content_base64": _b64(b"\xff\xfe\xfa")}])


class TestFileNameSanitize:
    async def test_strips_path_traversal(self):
        decoded = svc.decode_attachments([
            {"name": "../../etc/passwd", "mime": "text/plain", "content_base64": _b64(TEXT_BYTES)},
            {"name": "..\\..\\win.ini", "mime": "text/plain", "content_base64": _b64(TEXT_BYTES)},
        ])
        assert decoded[0]["name"] == "passwd"
        assert decoded[1]["name"] == "win.ini"

    async def test_empty_name_falls_back_and_reserved_name_prefixed(self):
        decoded = svc.decode_attachments([
            {"name": "///", "mime": "text/plain", "content_base64": _b64(TEXT_BYTES)},
            {"name": "CON.png", "mime": "image/png", "content_base64": _b64(PNG_BYTES)},
        ])
        assert decoded[0]["name"] == "attachment-1"
        assert decoded[1]["name"] == "_CON.png"


class TestStorage:
    async def test_save_parse_download_delete_roundtrip(self, attachment_dir):
        decoded = svc.decode_attachments([
            _attach("截图 1.png", "image/png", PNG_BYTES),
            _attach("crash.txt", "text/plain", TEXT_BYTES),
        ])
        stored = svc.save_attachments("fb001", decoded)
        assert [s["stored_name"] for s in stored] == ["0_截图_1.png", "1_crash.txt"]
        raw = json.dumps(stored, ensure_ascii=False)

        public = svc.public_attachments(raw)
        assert public == [
            {"index": 0, "name": "截图_1.png", "mime": "image/png", "size": len(PNG_BYTES)},
            {"index": 1, "name": "crash.txt", "mime": "text/plain", "size": len(TEXT_BYTES)},
        ]
        path = svc.attachment_path("fb001", stored[0]["stored_name"])
        assert path is not None and path.read_bytes() == PNG_BYTES
        # 路径穿越名一律拒绝
        assert svc.attachment_path("fb001", "../fb002/0_截图_1.png") is None
        assert svc.attachment_path("../fb001", "0_截图_1.png") is None

        svc.delete_attachments("fb001")
        assert not (attachment_dir / "fb001").exists()

    async def test_parse_corrupt_metadata_never_raises(self):
        assert svc.parse_attachments(None) == []
        assert svc.parse_attachments("not-json") == []
        assert svc.parse_attachments('{"a": 1}') == []
        dirty = json.dumps([
            "not-a-dict",
            {"name": "x", "mime": "image/png", "size": "NaN", "stored_name": "../escape.png"},
            {"name": "ok", "mime": "text/plain", "size": "bad", "stored_name": "0_ok.txt"},
        ])
        parsed = svc.parse_attachments(dirty)
        assert len(parsed) == 1
        assert parsed[0]["stored_name"] == "0_ok.txt"
        assert parsed[0]["size"] == 0
        assert parsed[0]["index"] == 2


# ==========================================================================
# 路由层
# ==========================================================================


def _user_headers(user_id=1):
    from app.core.security import create_access_token

    token, _, _ = create_access_token(str(user_id), token_type="user")
    return {"Authorization": f"Bearer {token}"}


class TestFeedbackApi:
    async def test_submit_with_attachments_persists_and_downloads(
        self, client, db_session, attachment_dir, seeded_user, admin_token
    ):
        resp = client.post(
            "/api/v1/feedbacks",
            headers=_user_headers(),
            json={
                "category": "bug",
                "content": "提交反馈时页面偶发闪退，附上截图和日志",
                "contact": "13800000000",
                "attachments": [
                    _attach("shot.png", "image/png", PNG_BYTES),
                    _attach("crash-log.txt", "text/plain", TEXT_BYTES),
                ],
            },
        )
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["code"] == 0
        data = body["data"]
        assert data["success"] is True
        feedback_id = data["feedback_id"]
        assert [a["name"] for a in data["attachments"]] == ["shot.png", "crash-log.txt"]
        assert [a["mime"] for a in data["attachments"]] == ["image/png", "text/plain"]

        # 落盘文件存在且内容完整
        folder = attachment_dir / feedback_id
        assert (folder / "0_shot.png").read_bytes() == PNG_BYTES
        assert (folder / "1_crash-log.txt").read_bytes() == TEXT_BYTES

        # 落库 attachments JSON
        fb = await db_session.get(Feedback, feedback_id)
        assert fb is not None
        stored = json.loads(fb.attachments)
        assert stored[0]["stored_name"] == "0_shot.png"
        assert "stored_name" not in data["attachments"][0]

        # 管理端列表返回公开元数据（不含 stored_name）
        admin_headers = {"Authorization": f"Bearer {admin_token['token']}"}
        lst = client.get("/admin/api/v1/feedbacks", headers=admin_headers)
        assert lst.status_code == 200
        row = next(x for x in lst.json()["data"]["list"] if x["id"] == feedback_id)
        assert row["attachments"][1] == {
            "index": 1, "name": "crash-log.txt", "mime": "text/plain", "size": len(TEXT_BYTES)
        }

        # 管理端下载：鉴权 + 内容一致
        dl = client.get(f"/admin/api/v1/feedbacks/{feedback_id}/attachments/0", headers=admin_headers)
        assert dl.status_code == 200
        assert dl.content == PNG_BYTES
        assert dl.headers["content-type"].startswith("image/png")

        # 未鉴权不可下载
        no_auth = client.get(f"/admin/api/v1/feedbacks/{feedback_id}/attachments/0")
        assert no_auth.status_code in (401, 403)

        # 越界序号 / 不存在反馈 → 404
        miss_idx = client.get(f"/admin/api/v1/feedbacks/{feedback_id}/attachments/9", headers=admin_headers)
        assert miss_idx.status_code == 200 and miss_idx.json()["code"] == 404
        miss_fb = client.get("/admin/api/v1/feedbacks/no-such-id/attachments/0", headers=admin_headers)
        assert miss_fb.status_code == 200 and miss_fb.json()["code"] == 404

    async def test_submit_without_attachments_keeps_null_column(self, client, db_session, seeded_user):
        resp = client.post(
            "/api/v1/feedbacks",
            headers=_user_headers(),
            json={"category": "other", "content": "这是一条不带任何附件的普通反馈内容"},
        )
        assert resp.status_code == 200, resp.text
        data = resp.json()["data"]
        assert data["attachments"] == []
        fb = await db_session.get(Feedback, data["feedback_id"])
        assert fb is not None and fb.attachments is None

    async def test_invalid_attachment_rejected_without_writes(
        self, client, db_session, attachment_dir, seeded_user
    ):
        resp = client.post(
            "/api/v1/feedbacks",
            headers=_user_headers(),
            json={
                "category": "bug",
                "content": "附件内容非法时应当整条请求都被拒绝且不落库",
                "attachments": [{"name": "bad.png", "mime": "image/png", "content_base64": "@@@@@"}],
            },
        )
        assert resp.status_code == 400
        assert resp.json()["code"] == 400
        from sqlalchemy import func, select

        count = (await db_session.execute(select(func.count()).select_from(Feedback))).scalar_one()
        assert count == 0
        assert list(attachment_dir.iterdir()) == []

    async def test_too_many_attachments_rejected_by_schema(self, client, seeded_user):
        one = _attach("a.png", "image/png", PNG_BYTES)
        resp = client.post(
            "/api/v1/feedbacks",
            headers=_user_headers(),
            json={"category": "bug", "content": "超过最大附件数量时由请求体校验直接拦截", "attachments": [one] * 4},
        )
        assert resp.status_code == 400


class TestLegacySchemaMigration:
    async def test_migrate_adds_attachments_column_idempotently(self, tmp_path, monkeypatch):
        """老库 feedback 表缺 attachments 列时，启动迁移补列且可重复执行。"""
        import sqlite3

        db = tmp_path / "legacy.db"
        conn = sqlite3.connect(db)
        conn.execute("CREATE TABLE feedback (id TEXT PRIMARY KEY, content TEXT)")
        conn.commit()
        conn.close()

        monkeypatch.setattr("app.paths.resolve_db_path", lambda: db)
        from app.main import _migrate_feedback_attachments_column

        await _migrate_feedback_attachments_column()
        await _migrate_feedback_attachments_column()

        conn = sqlite3.connect(db)
        try:
            cols = [row[1] for row in conn.execute("PRAGMA table_info(feedback)")]
        finally:
            conn.close()
        assert "attachments" in cols