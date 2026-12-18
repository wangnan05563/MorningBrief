"""C 端反馈路由。

设计原因：
- Feedback 模型 id 字段为 uuid4 hex 字符串（与历史 SCF/COS 路径对齐），
  C 端写入时也生成 uuid4 hex 作为主键
- user_id 用 openid 字符串存储，与 favorites.py 一致
- 管理端已有 /admin/api/v1/feedbacks 查看接口，此处仅负责 C 端写入
- T06375 / REQ-026 P1：请求体可带 attachments（截图/崩溃日志，base64），
  校验与落盘统一走 feedback_attachment_service，附件仅由管理端鉴权接口读取
"""
import json
import uuid

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import UserPayload, get_current_user
from app.core.response import success
from app.core.write_gate import write_lock
from app.core.timeutil import localnow_naive
from app.database import get_db
from app.models import Feedback
from app.services import mobile_service
from app.services.feedback_attachment_service import (
    MAX_ATTACHMENTS,
    MAX_BASE64_LENGTH,
    decode_attachments,
    delete_attachments,
    public_attachments,
    save_attachments,
)
from app.services.user_service import get_user_openid

router = APIRouter(prefix="/api/v1/feedbacks", tags=["C端-反馈"])

# 反馈内容长度约束：与小程序 config.js 对齐，防止前端绕过校验
MIN_CONTENT_LENGTH = 10
MAX_CONTENT_LENGTH = 500
MAX_CONTACT_LENGTH = 50


class FeedbackAttachmentRequest(BaseModel):
    """反馈附件（REQ-026 P1）：截图或崩溃日志，base64 内联在反馈 JSON 中。"""
    name: str = Field(..., min_length=1, max_length=120)
    mime: str = Field(..., min_length=1, max_length=32)
    content_base64: str = Field(..., min_length=1, max_length=MAX_BASE64_LENGTH)


class FeedbackRequest(BaseModel):
    """用户反馈请求体。"""
    category: str = Field(..., min_length=1, max_length=32)
    content: str = Field(..., min_length=MIN_CONTENT_LENGTH, max_length=MAX_CONTENT_LENGTH)
    contact: str | None = Field(None, max_length=MAX_CONTACT_LENGTH)
    attachments: list[FeedbackAttachmentRequest] = Field(default_factory=list, max_length=MAX_ATTACHMENTS)


@router.post("")
async def submit_feedback(
    req: FeedbackRequest,
    user: UserPayload = Depends(get_current_user),
    db: AsyncSession = Depends(get_db),
):
    """提交用户反馈，写入 feedback 表；带附件时校验后落盘并记录元数据。

    id 用 uuid4 hex，与历史 SCF 端生成的 feedback_id 格式一致，便于管理端统一查看。
    附件先在请求进入时完成解码与校验（任何非法都直接 400，不写库不落盘）；落库失败时
    清理已写出的附件目录，避免留下孤儿文件。
    """
    openid = await get_user_openid(db, user.user_id)
    decoded = decode_attachments(req.attachments)

    feedback_id = uuid.uuid4().hex
    stored: list[dict] = []
    try:
        stored = save_attachments(feedback_id, decoded)
        feedback = Feedback(
            id=feedback_id,
            user_id=openid,
            category=req.category,
            content=req.content.strip(),
            contact=req.contact.strip() if req.contact else None,
            attachments=_attachments_json(stored),
            status="pending",
            created_at=localnow_naive(),
            synced_at=localnow_naive(),
        )
        async with write_lock():
            db.add(feedback)
            await db.commit()
    except Exception:
        delete_attachments(feedback_id)
        raise

    # 反馈已落库；收件箱通知失败不影响提交结果（T03329）
    await mobile_service.notify_isolated(
        db,
        lambda session: mobile_service.notify_feedback_created(
            session, feedback.id, feedback.category, feedback.content
        ),
    )

    return success(data={
        "success": True,
        "feedback_id": feedback.id,
        "attachments": public_attachments(_attachments_json(stored)),
    })


def _attachments_json(stored: list[dict]) -> str | None:
    """把落盘元数据序列化为 feedback.attachments 列文本；无附件保持 NULL。"""
    if not stored:
        return None
    return json.dumps(stored, ensure_ascii=False)