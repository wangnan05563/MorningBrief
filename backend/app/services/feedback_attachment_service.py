"""反馈附件校验、落盘与读取（T06375 / REQ-026 P1）。

设计原因：
- PRD 要求「反馈页可附加日志/截图」「上传前预览」「上传前用户确认」，接口契约是
  `POST /api/v1/feedbacks` 增加附件字段；Android 客户端用 JSON + base64 随反馈一起提交。
- 服务端不信任客户端声明：MIME 白名单 + base64 严格解码 + 单文件/总大小上限 +
  魔数嗅探（图片）/ UTF-8 校验（文本日志），防止把任意二进制或超限内容写进磁盘。
- 文件落在 `data/feedback_attachments/<feedback_id>/<index>_<safe_name>`，元数据 JSON 存
  `feedback.attachments` 列；附件只由管理端鉴权接口读取，不挂静态目录。
"""
import base64
import binascii
import json
import re
import shutil
from pathlib import Path

from app.core.exceptions import BizError
from app.paths import resolve_feedback_attachment_dir

MAX_ATTACHMENTS = 3
MAX_ATTACHMENT_BYTES = 2 * 1024 * 1024
MAX_TOTAL_ATTACHMENT_BYTES = 4 * 1024 * 1024
MAX_TEXT_ATTACHMENT_BYTES = 256 * 1024
ALLOWED_ATTACHMENT_MIME = ("image/png", "image/jpeg", "image/webp", "text/plain")
# base64 长度上界：2MB 原文编码后约 2.8M 字符，留给 pydantic 字段级拦截避免先收超大 body
MAX_BASE64_LENGTH = ((MAX_ATTACHMENT_BYTES + 2) // 3) * 4 + 16

# 文件名只保留常见安全字符（中英数字、点、下划线、连字符），路径分隔符与控制字符一律替换
_UNSAFE_NAME = re.compile(r"[^0-9A-Za-z._\-\u4e00-\u9fff]+")


def _field(item, key: str) -> str:
    """兼容 pydantic 对象与 dict 两种入参（便于 service 单测直接传 dict）。"""
    if isinstance(item, dict):
        return item.get(key) or ""
    return getattr(item, key, "") or ""


# Windows 保留设备名：即便加了前缀序号，某些组合仍可能撞上，统一加下划线规避
_WIN_RESERVED = {"CON", "PRN", "AUX", "NUL", *(f"COM{i}" for i in range(1, 10)), *(f"LPT{i}" for i in range(1, 10))}


def _safe_name(raw: str, index: int) -> str:
    """去掉路径前缀与危险字符，返回可同时用于展示与磁盘存储的文件名。"""
    name = (raw or "").replace("\\", "/").rsplit("/", 1)[-1].strip()
    name = _UNSAFE_NAME.sub("_", name).strip("._ ")
    name = name[:80].rstrip("._ ")
    if not name:
        name = f"attachment-{index + 1}"
    if name.split(".", 1)[0].upper() in _WIN_RESERVED:
        name = f"_{name}"
    return name


def _sniff_mime(data: bytes) -> str:
    """只按文件头识别图片类型；未命中返回空串（交给调用方拒绝）。"""
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    return ""


def _decode_one(item) -> dict:
    name = _field(item, "name")
    mime = _field(item, "mime").strip().lower()
    content = _field(item, "content_base64")
    if mime not in ALLOWED_ATTACHMENT_MIME:
        raise BizError(code=400, message=f"不支持的附件类型：{mime or '空'}", http_status=400)
    try:
        data = base64.b64decode(content, validate=True)
    except (binascii.Error, ValueError):
        raise BizError(code=400, message="附件内容不是合法的 base64 编码", http_status=400)
    if not data:
        raise BizError(code=400, message="附件内容为空", http_status=400)
    if len(data) > MAX_ATTACHMENT_BYTES:
        raise BizError(
            code=400,
            message=f"单个附件不能超过 {MAX_ATTACHMENT_BYTES // (1024 * 1024)}MB",
            http_status=400,
        )
    if mime == "text/plain":
        if len(data) > MAX_TEXT_ATTACHMENT_BYTES:
            raise BizError(code=400, message="文本附件不能超过 256KB", http_status=400)
        if b"\x00" in data:
            raise BizError(code=400, message="文本附件不能包含二进制内容", http_status=400)
        try:
            data.decode("utf-8")
        except UnicodeDecodeError:
            raise BizError(code=400, message="文本附件必须是 UTF-8 文本", http_status=400)
    elif _sniff_mime(data) != mime:
        raise BizError(code=400, message="附件内容与声明的图片类型不符", http_status=400)
    return {"name": name, "mime": mime, "data": data}


def decode_attachments(attachments) -> list[dict]:
    """解码并校验请求附件，返回 [{name, mime, data}]；非法输入抛 BizError(400)。"""
    items = list(attachments or [])
    if len(items) > MAX_ATTACHMENTS:
        raise BizError(code=400, message=f"最多上传 {MAX_ATTACHMENTS} 个附件", http_status=400)
    decoded: list[dict] = []
    total = 0
    for item in items:
        one = _decode_one(item)
        total += len(one["data"])
        if total > MAX_TOTAL_ATTACHMENT_BYTES:
            raise BizError(
                code=400,
                message=f"附件总大小不能超过 {MAX_TOTAL_ATTACHMENT_BYTES // (1024 * 1024)}MB",
                http_status=400,
            )
        one["name"] = _safe_name(one["name"], len(decoded))
        decoded.append(one)
    return decoded


def save_attachments(feedback_id: str, decoded: list[dict]) -> list[dict]:
    """把已解码附件写入 `data/feedback_attachments/<feedback_id>/`，返回入库元数据列表。

    每个附件元数据：`{name, mime, size, stored_name}`；落盘中途失败会清理该反馈的附件目录。
    """
    if not decoded:
        return []
    folder = resolve_feedback_attachment_dir() / feedback_id
    folder.mkdir(parents=True, exist_ok=False)
    stored: list[dict] = []
    try:
        for idx, item in enumerate(decoded):
            stored_name = f"{idx}_{item['name']}"
            (folder / stored_name).write_bytes(item["data"])
            stored.append({
                "name": item["name"],
                "mime": item["mime"],
                "size": len(item["data"]),
                "stored_name": stored_name,
            })
    except Exception:
        shutil.rmtree(folder, ignore_errors=True)
        raise
    return stored


def delete_attachments(feedback_id: str) -> None:
    """删除某条反馈的附件目录（落库失败回滚时调用，尽力而为）。"""
    shutil.rmtree(resolve_feedback_attachment_dir() / feedback_id, ignore_errors=True)


def parse_attachments(raw: str | None) -> list[dict]:
    """解析 feedback.attachments 列里的 JSON 元数据；脏数据按空处理，不让列表接口 500。"""
    if not raw:
        return []
    try:
        data = json.loads(raw)
    except (TypeError, ValueError):
        return []
    if not isinstance(data, list):
        return []
    items: list[dict] = []
    for idx, entry in enumerate(data):
        if not isinstance(entry, dict):
            continue
        stored_name = str(entry.get("stored_name") or "")
        # stored_name 只允许纯文件名，防止历史脏数据带路径穿越
        if not stored_name or stored_name != Path(stored_name).name or stored_name in (".", ".."):
            continue
        try:
            size = int(entry.get("size") or 0)
        except (TypeError, ValueError):
            size = 0
        items.append({
            "index": idx,
            "name": str(entry.get("name") or f"attachment-{idx + 1}"),
            "mime": str(entry.get("mime") or "application/octet-stream"),
            "size": max(size, 0),
            "stored_name": stored_name,
        })
    return items


def public_attachments(raw: str | None) -> list[dict]:
    """对外元数据（不含磁盘 stored_name）：[{index, name, mime, size}]。"""
    return [
        {"index": it["index"], "name": it["name"], "mime": it["mime"], "size": it["size"]}
        for it in parse_attachments(raw)
    ]


def attachment_path(feedback_id: str, stored_name: str) -> Path | None:
    """按 feedback_id + 纯文件名定位附件；名字非法或越出目录返回 None。"""
    if not feedback_id or feedback_id != Path(feedback_id).name:
        return None
    if not stored_name or stored_name != Path(stored_name).name:
        return None
    folder = resolve_feedback_attachment_dir() / feedback_id
    candidate = folder / stored_name
    try:
        if candidate.resolve().parent != folder.resolve():
            return None
    except OSError:
        return None
    return candidate