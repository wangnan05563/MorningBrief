"""B 端爬虫素材管理路由。

供运营后台工作流产物查看与维护使用：
- 列表查询：按 workflow_id 分页查询，不返回 content 全文
- 详情查询：返回单条素材全文
- 新增/编辑/删除：手动维护素材，需 admin 权限
"""
import asyncio
import csv
import io
import json
from datetime import datetime
from typing import List, Optional

from fastapi import APIRouter, Depends, Query, Response, UploadFile, File, Form
from pydantic import BaseModel
from sqlalchemy import select, func, case
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.cache.manager import cache
from app.core.audit_reason import audit_detail
from app.core.auth import AdminPayload, get_current_admin, require_admin
from app.core.exceptions import NotFoundError, BizError
from pathlib import Path

from app.core.response import success
from app.database import get_db
from app.models import AuditLog, Material, MaterialMediaType, MaterialSourceType, MaterialStatus
from app.services.document_ingest import parse_document, compute_content_hash, UnsupportedFormatError

router = APIRouter(prefix="/admin/api/v1/materials", tags=["B端-素材管理"])

# 素材不存在错误消息常量（统一字面量，避免 S1192 字符串重复告警）
_MATERIAL_NOT_FOUND_MSG = "素材不存在"


class MaterialCreateRequest(BaseModel):
    """手动新增素材请求体。

    source_type 取值（应用层校验，DB 层无 CHECK 约束）：
    - list：手动录入 / 文档上传（无真实 URL，用 content_hash 去重）
    - rss：通用资讯 RSS 爬取
    - book_rss：书籍 RSS 预制源（仅 audiobook 频道）
    - cos：云端对象存储导入
    - api：API / 网页 URL 拉取
    - qrcode：二维码 / 链接分享进入的手动录入门户
    - book_plan：找书工具「加入待讲书单」写入的占位素材（无正文，不进讲书稿生成链路）
    """
    workflow_id: str
    channel_id: Optional[int] = None
    source: str
    title: str
    content: str
    # url 对 list 类型无需提供（路由内部按 content_hash 合成）；
    # 非 list 类型（rss/book_rss/api/qrcode）缺失时由 _persist_material 返回 400
    url: Optional[str] = None
    category: Optional[str] = None
    source_type: str = "list"
    # T00716 多媒体扩展：文本素材不传（默认 text）；image/video 传 media_url（可选缩略图）
    media_type: Optional[str] = None
    media_url: Optional[str] = None
    media_thumb_url: Optional[str] = None


class MaterialUpdateRequest(BaseModel):
    """编辑素材请求体，所有字段可选。

    仅更新请求中显式提供的字段，避免误清空未传字段。

    `source` 此前不在模型字段里：编辑弹窗有「来源」输入框、提交也带上它，
    但 pydantic 默认 `extra='ignore'` 直接丢掉，接口回 success、前端提示「已保存」，
    书名却从来没改过（C56 的另一半——虚报成功的静默失效）。
    既然界面提供这个入口，就把它变成真能写的字段，并由下面的清空护栏一起管住。
    """
    title: Optional[str] = None
    source: Optional[str] = None
    content: Optional[str] = None
    summary: Optional[str] = None
    category: Optional[str] = None
    status: Optional[str] = None
    # T00716 多媒体扩展：编辑时允许更新类型与媒体 URL（文本素材不传则保持原值）
    media_type: Optional[str] = None
    media_url: Optional[str] = None
    media_thumb_url: Optional[str] = None


def _material_to_dict(m: Material) -> dict:
    """素材序列化（含 content 全文），供详情/新增/编辑响应复用。"""
    return {
        "id": m.id,
        "source": m.source,
        "source_type": m.source_type,
        "title": m.title,
        "content": m.content,
        "summary": m.summary,
        "url": m.url,
        "published_at": m.published_at.isoformat() if m.published_at else None,
        "crawled_at": m.crawled_at.isoformat() if m.crawled_at else None,
        "category": m.category,
        "status": m.status,
        "channel_id": m.channel_id,
        "workflow_id": m.workflow_id,
        "media_type": m.media_type,
        "media_url": m.media_url,
        "media_thumb_url": m.media_thumb_url,
        "cover_url": m.cover_url,
    }


async def _make_material(
    db: AsyncSession,
    *,
    channel_id: int | None,
    source: str,
    title: str,
    content: str,
    category: str | None = None,
    source_type: str = MaterialSourceType.list.value,
    url: str | None = None,
    dedup_key: str | None = None,
    media: dict | None = None,
    check_dup: bool = True,
) -> Material:
    """查重并构造素材对象，**不写库、不提交**。

    单条入库由 `_persist_material` 紧接着提交；整本上传由 `_persist_materials_atomic`
    预检后统一提交——C91 的根因就是批量入口复用了「自带 commit」的单条函数。
    `check_dup=False` 仅供整本上传使用：它已一次性预检过整本的 dedup_key。
    `media` 聚合四个可选的媒体列（media_type/media_url/media_thumb_url/cover_url），
    text 素材整组不传即可。
    """
    media = media or {}
    media_type = media.get("media_type")
    media_url = media.get("media_url")
    media_thumb_url = media.get("media_thumb_url")
    cover_url = media.get("cover_url")
    if source_type in (MaterialSourceType.list.value, MaterialSourceType.cos.value):
        key = dedup_key or compute_content_hash(content)
        if check_dup:
            dup = await db.execute(
                select(Material.id).where(
                    Material.source_type == source_type,
                    Material.channel_id == channel_id,
                    Material.dedup_key == key,
                )
            )
            if dup.scalar_one_or_none() is not None:
                raise BizError(code=409, message="该频道已存在相同内容的素材（重复上传）")
        synthetic_url = f"{source_type}://{channel_id or 0}/{key[:16]}"
        return Material(
            channel_id=channel_id,
            source=source,
            source_type=source_type,
            title=title,
            content=content,
            url=synthetic_url,
            dedup_key=key,
            category=category,
            media_type=media_type or MaterialMediaType.text.value,
            media_url=media_url,
            media_thumb_url=media_thumb_url,
            cover_url=cover_url,
        )

    if not url:
        raise BizError(code=400, message="非 list 类型素材（rss/book_rss/cos/api/qrcode）必须提供 url")
    if check_dup:
        dup = await db.execute(select(Material.id).where(Material.url == url))
        if dup.scalar_one_or_none() is not None:
            raise BizError(code=409, message="URL 已存在")
    return Material(
        channel_id=channel_id,
        source=source,
        source_type=source_type,
        title=title,
        content=content,
        url=url,
        category=category,
        media_type=media_type or MaterialMediaType.text.value,
        media_url=media_url,
        media_thumb_url=media_thumb_url,
        cover_url=cover_url,
    )


async def _persist_material(
    db: AsyncSession,
    *,
    channel_id: int | None,
    source: str,
    title: str,
    content: str,
    category: str | None = None,
    source_type: str = MaterialSourceType.list.value,
    url: str | None = None,
    dedup_key: str | None = None,
    media_type: str | None = None,
    media_url: str | None = None,
    media_thumb_url: str | None = None,
    cover_url: str | None = None,
) -> Material:
    """入库单条素材，按 source_type 选择去重策略（list/cos 用 dedup_key，其余用 url）。

    list / cos 无真实 Web URL（cos 为对象存储 key，非可访问 URL），url 用合成值
    {source_type}://{channel_id}/{dedup_key[:16]} 满足 NOT NULL + 唯一约束；
    去重判定走 (source_type, channel_id, dedup_key)——T01521 频道级查重：
    同内容可录入不同频道（多频道分发），同频道内重复仍 409。
    rss/book_rss/api/qrcode 有真实 URL，走 url 唯一键（全局）。

    单条语义保持不变（提交失败即整条不落库）；批量入口请走
    `_persist_materials_atomic`，不要循环调用本函数。
    """
    m = await _make_material(
        db,
        channel_id=channel_id,
        source=source,
        title=title,
        content=content,
        category=category,
        source_type=source_type,
        url=url,
        dedup_key=dedup_key,
        media={
            "media_type": media_type,
            "media_url": media_url,
            "media_thumb_url": media_thumb_url,
            "cover_url": cover_url,
        },
    )
    db.add(m)
    await db.commit()
    await db.refresh(m)
    return m


# 预检分批大小：SQLite 单条语句的绑定变量有上限，整本几千章不能一次 IN。
_DEDUP_LOOKUP_CHUNK = 500
# 响应里回传的「已跳过章节标题」上限：前端提示只需要知道跳过几章、前几章叫什么。
SKIPPED_PREVIEW_LIMIT = 10


async def _existing_dedup_keys(
    db: AsyncSession,
    *,
    source_type: str,
    channel_id: int | None,
    keys: list[str],
) -> set[str]:
    """一次查出频道内已存在的 dedup_key（与单条入库同一去重口径）。"""
    existing: set[str] = set()
    for start in range(0, len(keys), _DEDUP_LOOKUP_CHUNK):
        rows = await db.execute(
            select(Material.dedup_key).where(
                Material.source_type == source_type,
                Material.channel_id == channel_id,
                Material.dedup_key.in_(keys[start:start + _DEDUP_LOOKUP_CHUNK]),
            )
        )
        existing.update(k for k in rows.scalars().all() if k)
    return existing


async def _persist_materials_atomic(
    db: AsyncSession,
    items: list[dict],
) -> tuple[list[Material], list[str]]:
    """整本章节素材单事务入库，已存在的章节按章跳过（C91 预检 + 断点续传）。

    此前批量入口循环调用 `_persist_material`，每章各提交一次：第 N 章命中重复时
    前 N-1 章已落库，用户只收到一句与「整本上传」无关的 409，库里留下半本书。
    现在先把整本的 dedup_key 一次性预检，再只把缺的章节写进同一个事务：
      - 任一请求异常 → 整本回滚，不会出现「半本」；
      - 已存在的章节按章跳过并回报标题，重新上传即从断点补齐（断点续传）；
      - 批内重复（同一本书里正文完全相同的章）只入第一次出现的那条。
    每个 item 是 `_make_material` 的 kwargs；调用方保证整批同一
    source_type / channel_id（两个批量入口各自只有一种取值）。
    返回 (新建素材, 被跳过的章节标题)。
    """
    if not items:
        return [], []

    existing = await _existing_dedup_keys(
        db,
        source_type=items[0]["source_type"],
        channel_id=items[0].get("channel_id"),
        keys=[it["dedup_key"] for it in items if it.get("dedup_key")],
    )
    created: list[Material] = []
    skipped: list[str] = []
    seen: set[str] = set()
    for item in items:
        key = item.get("dedup_key")
        if key is not None:
            if key in existing or key in seen:
                skipped.append(item["title"])
                continue
            seen.add(key)
        created.append(await _make_material(db, check_dup=False, **item))

    for m in created:
        db.add(m)
    if not created:
        return created, skipped
    try:
        await db.commit()
    except IntegrityError:
        # 预检之后才被并发写入相同内容：靠唯一约束兜底，整本回滚而不是留半本
        await db.rollback()
        raise BizError(
            code=409,
            message="整本入库失败：上传期间该频道已写入相同内容，本次未写入任何章节，请重新上传",
        )
    for m in created:
        await db.refresh(m)
    return created, skipped


def _ensure_source_type_supported(source_type: str) -> None:
    """非法 source_type 显式报 400，不做静默忽略（否则前端以为筛选生效但结果未过滤）。"""
    allowed_types = {t.value for t in MaterialSourceType}
    if source_type not in allowed_types:
        raise BizError(
            code=400,
            message=f"不支持的 source_type: {source_type}（允许：{', '.join(sorted(allowed_types))}）",
        )


def _ensure_media_type_supported(media_type: str) -> None:
    """非法 media_type 显式报 400，不做静默忽略（T00716 媒体类型过滤）。"""
    allowed_media = {t.value for t in MaterialMediaType}
    if media_type not in allowed_media:
        raise BizError(
            code=400,
            message=f"不支持的 media_type: {media_type}（允许：{', '.join(sorted(allowed_media))}）",
        )


def _filtered_material_query(
    query,
    *,
    workflow_id: str | None = None,
    channel_id: int | None = None,
    keyword: str | None = None,
    status: str | None = None,
    material_id: int | None = None,
    source: str | None = None,
    source_type: str | None = None,
    media_type: str | None = None,
):
    """列表与导出共用同一套过滤条件（C117：导出口径必须与当前筛选一致）。"""
    if workflow_id:
        query = query.where(Material.workflow_id == workflow_id)
    if channel_id is not None:
        query = query.where(Material.channel_id == channel_id)
    if keyword and keyword.strip():
        like = f"%{keyword.strip()}%"
        query = query.where(Material.title.like(like) | Material.source.like(like))
    if status:
        query = query.where(Material.status == status)
    if material_id is not None:
        query = query.where(Material.id == material_id)
    if source and source.strip():
        query = query.where(Material.source == source.strip())
    if source_type:
        _ensure_source_type_supported(source_type)
        query = query.where(Material.source_type == source_type)
    if media_type:
        _ensure_media_type_supported(media_type)
        query = query.where(Material.media_type == media_type)
    return query


@router.get("")
async def list_materials(
    workflow_id: str = Query(None, description="按工作流 ID 过滤（运行期临时关联，终态后释放，详情页改用 channel_id）"),
    channel_id: int = Query(None, description="按频道 ID 过滤（素材本质是频道级素材库，详情页用此查询）"),
    keyword: str = Query(None, description="按标题/来源模糊搜索（素材库管理页用）"),
    status: str = Query(None, description="按状态过滤（pending/selected/skipped）"),
    # T00775：精确过滤（绕开 keyword 的 LIKE 语义，避免标题含 % / _ 时被当作通配符）
    material_id: int = Query(None, description="按素材 ID 精确过滤（讲书稿书单「素材 ID」深链定位用）"),
    source: str = Query(None, description="按来源（书名）精确过滤（按书聚合视图点书名进明细用）"),
    source_type: str = Query(None, description="按录入渠道过滤（list/cos=书稿文档，rss/book_rss=资讯与书评源，api/qrcode=外部拉取，book_plan=待讲书单占位，web_search=全网搜索采集）"),
    media_type: str = Query(None, description="按素材媒体类型过滤（text/image/video，T00716）"),
    page: int = Query(1, ge=1),
    size: int = Query(20, ge=1, le=100),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    """素材分页列表。

    列表仅返回摘要字段，content 全文走详情接口获取，避免单次响应过大。

    过滤策略：素材属于「频道级素材库」（channel_id 始终有值，workflow_id 仅为
    运行期临时关联，工作流终态后由调度器重置为 NULL）。详情页展示某工作流的
    爬虫素材时，应传 channel_id 查询该频道素材库，而非 workflow_id——否则已完成
    工作流的素材因 workflow_id 被释放而全部落空，导致面板空白。
    """
    # 基础查询条件：workflow_id / channel_id / 关键词 / 状态 / 精确 source / 类型等
    # （C117：与导出接口共用 _filtered_material_query，避免两处口径漂移）
    base_query = _filtered_material_query(
        select(Material),
        workflow_id=workflow_id,
        channel_id=channel_id,
        keyword=keyword,
        status=status,
        material_id=material_id,
        source=source,
        source_type=source_type,
        media_type=media_type,
    )
    count_query = _filtered_material_query(
        select(func.count(Material.id)),
        workflow_id=workflow_id,
        channel_id=channel_id,
        keyword=keyword,
        status=status,
        material_id=material_id,
        source=source,
        source_type=source_type,
        media_type=media_type,
    )

    total = (await db.execute(count_query)).scalar() or 0

    # 分页必须 LIMIT，防止全表扫描
    offset = (page - 1) * size
    result = await db.execute(
        base_query.order_by(Material.crawled_at.desc()).offset(offset).limit(size)
    )
    items = result.scalars().all()

    return success(data={
        "total": total,
        "list": [
            {
                "id": m.id,
                # T05733：明细行带频道与录入渠道——前端据此对 book_plan 占位行渲染
                # 「上传书稿」入口（跳素材录入页预填频道/书名）与「下载」书源链接按钮
                "channel_id": m.channel_id,
                "source": m.source,
                "source_type": m.source_type,
                "title": m.title,
                "summary": m.summary,
                "category": m.category,
                "status": m.status,
                "crawled_at": m.crawled_at.isoformat() if m.crawled_at else None,
                "url": m.url,
                "media_type": m.media_type,
                "media_url": m.media_url,
                "media_thumb_url": m.media_thumb_url,
            }
            for m in items
        ],
    })


@router.get("/export")
async def export_materials_csv(
    workflow_id: str = Query(None, description="按工作流 ID 过滤"),
    channel_id: int = Query(None, description="按频道 ID 过滤"),
    keyword: str = Query(None, description="按标题/来源模糊搜索"),
    status: str = Query(None, description="按状态过滤"),
    material_id: int = Query(None, description="按素材 ID 精确过滤"),
    source: str = Query(None, description="按来源（书名）精确过滤"),
    source_type: str = Query(None, description="按录入渠道过滤"),
    media_type: str = Query(None, description="按素材媒体类型过滤"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    """按当前筛选导出素材 CSV（C117）。

    与列表接口共用 `_filtered_material_query`，保证「导出」不会悄悄放宽/收窄筛选；
    不分页，一次导出全部命中行。UTF-8 BOM 开头，Excel 直接双击不乱码。
    """
    query = _filtered_material_query(
        select(Material),
        workflow_id=workflow_id,
        channel_id=channel_id,
        keyword=keyword,
        status=status,
        material_id=material_id,
        source=source,
        source_type=source_type,
        media_type=media_type,
    )
    rows = (await db.execute(query.order_by(Material.crawled_at.desc()))).scalars().all()

    buf = io.StringIO()
    writer = csv.writer(buf)
    writer.writerow(["素材ID", "标题", "来源", "来源类型", "媒体类型", "状态", "分类", "频道ID", "发布时间", "入库时间", "URL"])
    for m in rows:
        writer.writerow([
            m.id,
            m.title,
            m.source,
            m.source_type,
            m.media_type,
            m.status,
            m.category,
            m.channel_id,
            m.published_at.isoformat() if m.published_at else "",
            m.crawled_at.isoformat() if m.crawled_at else "",
            m.url,
        ])

    filename = f"materials_{datetime.now().strftime('%Y%m%d_%H%M')}.csv"
    return Response(
        content="\ufeff" + buf.getvalue(),
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": f'attachment; filename="{filename}"'},
    )


# 聚合视图缓存：全表 GROUP BY 不适合按请求执行；15s 陈旧对素材管理页可接受
_AGGREGATE_CACHE_TTL = 15
_aggregate_cache_lock = asyncio.Lock()


@router.get("/aggregate")
async def aggregate_materials(
    channel_id: int = Query(None, description="按频道 ID 过滤（素材是频道级素材池，聚合视图须先选频道）"),
    keyword: str = Query(None, description="按书名（来源）模糊搜索"),
    status: str = Query(None, description="按状态过滤（pending/selected/skipped），仅统计命中该状态的章节"),
    page: int = Query(1, ge=1),
    size: int = Query(20, ge=1, le=100),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    """按书聚合浏览素材（T00775 遗留建议）：一行一本书，解决「章节零散找不到整本书」。

    聚合键 = `Material.source`（文档上传时后端已自动写为书名，与讲书稿 book_key 同源）。
    返回每本书的：书名、分类、章节数、待消费章节数、最近入库时间、代表素材 ID
    （点书名进入明细时用 ?source=书名 精确过滤，列表项据此全部命中同一本书）。

    注意：本路由必须声明在 `/{material_id}` 之前，否则路径会被当作素材 ID 解析。

    性能：count(distinct) + group_by 是两次全表聚合（压测单并发 p50 130ms、50 并发
    p95 2.3s），运营浏览允许 15s 陈旧，故加短 TTL 缓存；写路径不主动失效，
    15s 内看到旧聚合对素材管理页可接受。
    """
    cache_key = (
        f"materials:aggregate:{channel_id}:{keyword or ''}:{status or ''}:{page}:{size}"
    )
    data = await cache.get(cache_key)
    if data is None:
        # 单飞：TTL 到期时有 N 个并发同时 miss，不加锁会各跑一遍全表聚合
        async with _aggregate_cache_lock:
            data = await cache.get(cache_key)
            if data is None:
                data = await _load_material_aggregate(db, channel_id, keyword, status, page, size)
                await cache.set(cache_key, data, ttl=_AGGREGATE_CACHE_TTL)
    return success(data=data)


async def _load_material_aggregate(
    db: AsyncSession,
    channel_id: Optional[int],
    keyword: Optional[str],
    status: Optional[str],
    page: int,
    size: int,
) -> dict:
    """执行聚合查询（缓存未命中时调用）。"""
    conds = []
    if channel_id is not None:
        conds.append(Material.channel_id == channel_id)
    if keyword and keyword.strip():
        like = f"%{keyword.strip()}%"
        conds.append(Material.title.like(like) | Material.source.like(like))
    if status:
        conds.append(Material.status == status)

    total = (await db.execute(
        select(func.count(func.distinct(Material.source))).where(*conds)
    )).scalar() or 0

    pending_expr = func.sum(case((Material.status == MaterialStatus.pending.value, 1), else_=0))
    rows = (await db.execute(
        select(
            Material.source,
            func.count(Material.id).label("chapters"),
            pending_expr.label("pending"),
            func.min(Material.id).label("sample_id"),
            func.max(Material.category).label("category"),
            func.max(Material.crawled_at).label("latest_at"),
            # T05733：聚合行带频道（同书同频道，取 min 兜底）与「全部为占位」标记——
            # 前端据此对空书单（book_plan 占位、尚无正文章节）渲染「上传书稿」入口
            func.min(Material.channel_id).label("channel_id"),
            (func.max(Material.source_type) == MaterialSourceType.book_plan.value).label("all_placeholder"),
        )
        .where(*conds)
        .group_by(Material.source)
        .order_by(func.max(Material.crawled_at).desc())
        .offset((page - 1) * size)
        .limit(size)
    )).all()

    return {
        "total": int(total),
        "list": [
            {
                "source": src,
                "category": cat,
                "chapters": int(ch),
                "pending_chapters": int(pd or 0),
                "sample_material_id": int(sid),
                "latest_at": latest.isoformat() if latest else None,
                "channel_id": int(cid) if cid is not None else None,
                "all_placeholder": bool(ap),
            }
            for src, ch, pd, sid, cat, latest, cid, ap in rows
        ],
    }


@router.get("/{material_id}")
async def get_material(
    material_id: int,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    """查询单条素材详情（含 content 全文）。"""
    result = await db.execute(select(Material).where(Material.id == material_id))
    m = result.scalar_one_or_none()
    if m is None:
        raise NotFoundError(_MATERIAL_NOT_FOUND_MSG)
    return success(data=_material_to_dict(m))


@router.post("")
async def create_material(
    req: MaterialCreateRequest,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """手动新增素材。

    去重按 source_type 分流：list 走 dedup_key（合成 url），其余类型走 url 唯一约束。
    workflow_id 为运行期临时关联，可空。
    """
    # 应用层校验 source_type 合法性（DB 层已无 CHECK 约束，枚举扩展无需迁移）
    allowed_types = {t.value for t in MaterialSourceType}
    if req.source_type not in allowed_types:
        raise BizError(
            code=400,
            message=f"不支持的 source_type: {req.source_type}（允许：{', '.join(sorted(allowed_types))}）",
        )
    # list 类型无真实 URL（合成 url + dedup_key），其余类型必须提供真实 url
    is_list = req.source_type == MaterialSourceType.list.value
    # T00716：校验媒体类型取值（应用层，DB 无 CHECK 约束）
    if req.media_type is not None:
        allowed_media = {t.value for t in MaterialMediaType}
        if req.media_type not in allowed_media:
            raise BizError(
                code=400,
                message=f"不支持的 media_type: {req.media_type}（允许：{', '.join(sorted(allowed_media))}）",
            )
    m = await _persist_material(
        db,
        channel_id=req.channel_id,
        source=req.source,
        title=req.title,
        content=req.content,
        category=req.category,
        source_type=req.source_type,
        url=None if is_list else req.url,
        dedup_key=compute_content_hash(req.content) if is_list else None,
        media_type=req.media_type,
        media_url=req.media_url,
        media_thumb_url=req.media_thumb_url,
    )
    # 回填运行期关联（文档上传场景无 workflow，留空）
    if req.workflow_id:
        m.workflow_id = req.workflow_id
        await db.commit()
        await db.refresh(m)
    return success(data=_material_to_dict(m))


@router.put("/{material_id}")
async def update_material(
    material_id: int,
    req: MaterialUpdateRequest,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """编辑素材。

    status 仅允许 pending/selected/skipped（与模型 CheckConstraint 对齐），
    违反返回 BizError 而非等到数据库报错。

    content / source 不允许从非空改成空白（C56 / FR-UX-202）：`source` 就是讲书稿的
    按书聚合键（`book_pool_service.list_candidates`），清空它等于把这本书从书单候选里
    抹掉；`content` 清空则让已选素材再也进不了改写。两者都不是「字段没填」而是
    「用户把内容删光了」，所以前端挡一次、这里再挡一次——绕过界面直接调接口也一样拒。
    """
    result = await db.execute(select(Material).where(Material.id == material_id))
    m = result.scalar_one_or_none()
    if m is None:
        raise NotFoundError(_MATERIAL_NOT_FOUND_MSG)

    if req.status is not None and req.status not in ("pending", "selected", "skipped"):
        raise BizError(code=400, message="status 仅允许 pending/selected/skipped")

    # exclude_unset 确保 PATCH 语义：仅更新请求中显式提供的字段
    updates = req.model_dump(exclude_unset=True)
    _reject_blanking_critical_field(m, updates)

    for field, value in updates.items():
        setattr(m, field, value)

    await db.commit()
    await db.refresh(m)
    return success(data=_material_to_dict(m))


# C56：清空即破坏下游的列，以及各自的后果文案（写进错误明细，前端不必切字符串）
_BLANK_CRITICAL_REASONS = {
    "title": "标题是素材列表与讲书稿章节的展示名",
    "content": "正文被清空后该素材无法进入改写流程",
    "source": "来源（书名）是讲书稿的按书聚合键，清空后整本书会从书单候选中消失",
}


def _reject_blanking_critical_field(m: Material, updates: dict) -> None:
    """把「非空 → 空白」的提交拦在写库之前（原值本来就是空的行不受影响）。"""
    errors = []
    for field, reason in _BLANK_CRITICAL_REASONS.items():
        if field not in updates:
            continue
        new_value = updates[field]
        if new_value is not None and str(new_value).strip():
            continue
        if not str(getattr(m, field, "") or "").strip():
            continue
        errors.append(
            {"field": field, "message": f"{field} 不能清空：{reason}；请保留原值或填入新内容"}
        )
    if errors:
        fields = "、".join(e["field"] for e in errors)
        raise BizError(
            code=400,
            message=f"素材 {fields} 被清空，已拒绝保存",
            data={"errors": errors},
        )


@router.delete("")
async def delete_materials_by_source(
    source: str = Query(..., min_length=1, max_length=64,
                        description="按书名（来源）精确删除该本书的全部章节素材"),
    channel_id: int = Query(None, description="限定频道，聚合视图删除应传当前筛选频道"),
    reason: str = Query("", max_length=200, description="删除原因（可选，写入审计）"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """按书名（source）批量删除整本书的素材（T00895）。

    素材库「按书聚合」视图一行对应一本书的多条章节素材；为保证事务一致，
    用一条 DELETE 按 source 精确删除，而非前端逐条调用 DELETE /{material_id}。
    与单条删除一致采用硬删除（Material 无被引用外键），并记录删除总数的审计日志。
    注意：本空路径路由须在 /{material_id} 之前声明，避免路径被当作素材 ID 解析。
    """
    conds = [Material.source == source]
    if channel_id is not None:
        conds.append(Material.channel_id == channel_id)
    ids = (await db.execute(select(Material.id).where(*conds))).scalars().all()
    if not ids:
        return success(data={"deleted": 0, "message": "该书名下无关联素材"})
    for mid in ids:
        await db.delete(await db.get(Material, mid))
    db.add(AuditLog(
        category="material", action="delete", target=source, operator=admin.username,
        detail=audit_detail({"source": source, "deleted_count": len(ids)}, reason=reason),
    ))
    await db.commit()
    return success(data={"deleted": len(ids)})


@router.delete("/{material_id}")
async def delete_material(
    material_id: int,
    reason: str = Query("", max_length=200, description="删除原因（可选，写入审计）"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """删除素材（硬删除）。

    Material 表无外键被其他表引用，可直接物理删除；
    若后续有外键依赖需改为软删除或级联检查。
    """
    result = await db.execute(select(Material).where(Material.id == material_id))
    m = result.scalar_one_or_none()
    if m is None:
        raise NotFoundError(_MATERIAL_NOT_FOUND_MSG)

    await db.delete(m)
    # 审计日志：硬删除不可恢复，记录操作人与素材标题便于事后追溯
    db.add(AuditLog(
        category="material",
        action="delete",
        target=str(material_id),
        operator=admin.username,
        detail=audit_detail({"material_id": material_id, "title": m.title}, reason=reason),
    ))
    await db.commit()
    return success(data={"deleted": material_id})


# 单次批量删除的目标上限（条或本），超过即拒绝，让调用方分批，而不是一次把整表行数级别的删除塞进一个事务里。
_BATCH_DELETE_MAX = 200


class MaterialBatchDeleteRequest(BaseModel):
    """批量删除请求体（T02517 / C52，素材库勾选批量删）。

    ids：明细视图勾选的素材 ID；
    sources：聚合视图勾选的书名（配 channel_id 收窄到当前筛选频道）；
    两者至少提供一个。action=批量删除不可逆，故上限与审计明细都按「可回溯」口径写。
    """
    ids: List[int] = []
    sources: List[str] = []
    channel_id: Optional[int] = None
    reason: str = ""


@router.post("/batch-delete")
async def batch_delete_materials(
    req: MaterialBatchDeleteRequest,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """按素材 ID / 书名批量删除素材（T02517，FR-UX-703 / C52）。

    与单条 DELETE /{material_id}、按书名 DELETE /materials 一致采用硬删除
    （Material 无被引用外键）；ids 与 sources 是**或**的关系——勾选可能横跨
    明细视图与聚合视图，按书名那一路必须带 channel_id 才收窄（与
    delete_materials_by_source 同口径），否则同名书会波及其他频道。
    一条审计日志记录本次范围与总数（NFR-UX-05：关键失败/破坏性操作留结构化痕迹，不含正文）。
    """
    ids = [int(i) for i in (req.ids or []) if int(i) > 0]
    sources = [s.strip() for s in (req.sources or []) if s and s.strip()]
    if not ids and not sources:
        raise BizError(code=400, message="ids 与 sources 至少提供一个")
    if len(ids) + len(sources) > _BATCH_DELETE_MAX:
        raise BizError(
            code=400,
            message=f"单次最多删除 {_BATCH_DELETE_MAX} 条/本，当前 {len(ids) + len(sources)}",
        )

    target_ids: set = set()
    if ids:
        rows = (await db.execute(select(Material.id).where(Material.id.in_(ids)))).scalars().all()
        target_ids.update(rows)
    if sources:
        conds = [Material.source.in_(sources)]
        if req.channel_id is not None:
            conds.append(Material.channel_id == req.channel_id)
        rows = (await db.execute(select(Material.id).where(*conds))).scalars().all()
        target_ids.update(rows)

    if not target_ids:
        # 一条都没命中不报错：勾选后数据已被他人删除是正常并发场景，
        # 前端按 deleted=0 提示「已无匹配素材」并刷新列表即可
        return success(data={"deleted": 0, "requested": len(ids) + len(sources)})

    for mid in sorted(target_ids):
        obj = await db.get(Material, mid)
        if obj is not None:
            await db.delete(obj)
    db.add(AuditLog(
        category="material",
        action="batch_delete",
        target=f"count={len(target_ids)}",
        operator=admin.username,
        detail=audit_detail(
            {
                "ids": ids,
                "sources": sources,
                "channel_id": req.channel_id,
                "deleted_count": len(target_ids),
            },
            reason=req.reason,
        ),
    ))
    await db.commit()
    return success(data={"deleted": len(target_ids), "requested": len(ids) + len(sources)})


@router.post("/upload")
async def upload_document(
    file: UploadFile = File(...),
    channel_id: int = Form(..., description="目标课程/资料频道 ID"),
    source: str = Form("文档上传", description="素材来源名称（即书名，用于按书聚合）"),
    category: Optional[str] = Form(None, description="可选分类"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """上传专业资料文档，解析为章节素材批量入库（MVP 输入适配器）。

    支持 .txt / .md；.pdf / .docx / .html 需安装对应解析库（见 UnsupportedFormatError 提示）。
    每个章节作为一条 source_type=list 素材入库，按 content_hash 去重，避免重复上传。
    整本**单事务**写入，频道内已存在的章节按章跳过并在响应里回报 skipped（C91），
    中途失败不会留下「半本书」。
    """
    raw = await file.read()
    fname = file.filename or "document.txt"
    try:
        chapters = parse_document(fname, raw)
    except UnsupportedFormatError as e:
        raise BizError(code=400, message=str(e))

    # T00656 用户反馈：整本书按章节拆分后"零散难辨、无法整本挑选"。
    # 以文件名（去扩展名）作为**书名**：「来源」自动置为书名（用户显式填写非默认来源时尊重输入）、
    # 章节 title 加「书名 · 」前缀——素材库/讲书候选列表据此按书聚合（book_pool 的 book_key＝source），
    # 实现整本挑选与讲解顺序聚合。去重键为章节 content_hash，不受影响（重复上传仍会被跳过）。
    book_name = Path(fname).stem.strip() or "未命名书稿"
    if source in ("", "文档上传"):
        source = book_name

    created, skipped = await _persist_materials_atomic(
        db,
        [
            {
                "channel_id": channel_id,
                "source": source,
                "title": f"{book_name} · {ch.title}"[:256],
                "content": ch.content,
                "category": category,
                "source_type": MaterialSourceType.list.value,
                "dedup_key": compute_content_hash(ch.content),
            }
            for ch in chapters
        ],
    )
    return success(
        data={
            "count": len(created),
            "skipped": len(skipped),
            "skipped_titles": skipped[:SKIPPED_PREVIEW_LIMIT],
            "list": [_material_to_dict(m) for m in created],
        }
    )


class ImportUrlRequest(BaseModel):
    """从 URL / API 拉取素材请求体。

    适用于「API 接口拉取」与「二维码/链接分享」两条渠道：
    - source_type=api：对接 CMS / 知识库 / 第三方接口返回的文章页或 JSON
    - source_type=qrcode：分享链接（运营扫码后在此拉取并人工复核）
    """
    url: str
    channel_id: int
    source: str = "URL拉取"
    category: Optional[str] = None
    source_type: str = MaterialSourceType.api.value


@router.post("/import-url")
async def import_from_url(
    req: ImportUrlRequest,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """从 URL / API 拉取并解析为单条素材入库（课程/有声读物频道均可用）。

    复用 article_parser.extract 抓取正文（支持文章页与多数 API 返回内容），
    source_type 默认 api（API 拉取），分享场景可传 qrcode。
    解析失败（无正文）返回 400，由运营改用「手动录入」补充。
    """
    if req.source_type not in (MaterialSourceType.api.value, MaterialSourceType.qrcode.value):
        raise BizError(code=400, message="import-url 仅支持 source_type=api 或 qrcode")
    from app.workflow.crawler.article_parser import extract as extract_article
    try:
        article = await extract_article(req.url)
    except Exception as e:
        raise BizError(code=400, message=f"URL 拉取失败：{str(e)[:200]}")
    content = article.get("content")
    if not content:
        raise BizError(code=400, message="无法从该 URL 提取正文，请确认链接为文章页或有效 API")
    title = article.get("title") or req.url
    m = await _persist_material(
        db,
        channel_id=req.channel_id,
        source=req.source,
        title=title,
        content=content,
        category=req.category,
        source_type=req.source_type,
        url=req.url,
        cover_url=article.get("cover_url"),
    )
    return success(data=_material_to_dict(m))


class ImportCosRequest(BaseModel):
    """从云端对象存储（COS）导入素材请求体。

    适用于「云端存储导入」渠道：团队素材已存对象存储，按 key 取回后解析为章节素材。
    """
    key: str
    channel_id: int
    source: str = "COS导入"
    category: Optional[str] = None


@router.post("/import-cos")
async def import_from_cos(
    req: ImportCosRequest,
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(require_admin),
):
    """从 COS 对象导入并解析为章节素材批量入库（source_type=cos）。

    每个章节作为一条素材入库，按 content_hash 去重，避免重复导入。
    与文档上传同一口径（C91）：整本单事务写入，已存在的章节按章跳过并回报 skipped。
    COS 未配置时返回 400 提示先配置；不支持的扩展名返回 400。
    """
    from app.services.cos_storage_service import CosStorageService
    from app.services.document_ingest import parse_document, compute_content_hash, UnsupportedFormatError

    svc = CosStorageService()
    try:
        raw = await svc.get_object_bytes(req.key)
    except BizError:
        raise
    except Exception as e:
        raise BizError(code=400, message=f"COS 对象读取失败：{str(e)[:200]}")

    filename = req.key.rsplit("/", 1)[-1] or "cos_object"
    try:
        chapters = parse_document(filename, raw)
    except UnsupportedFormatError as e:
        raise BizError(code=400, message=str(e))

    created, skipped = await _persist_materials_atomic(
        db,
        [
            {
                "channel_id": req.channel_id,
                "source": req.source,
                "title": ch.title,
                "content": ch.content,
                "category": req.category,
                "source_type": MaterialSourceType.cos.value,
                "dedup_key": compute_content_hash(ch.content),
            }
            for ch in chapters
        ],
    )
    return success(
        data={
            "count": len(created),
            "skipped": len(skipped),
            "skipped_titles": skipped[:SKIPPED_PREVIEW_LIMIT],
            "list": [_material_to_dict(m) for m in created],
        }
    )


class SharePreviewRequest(BaseModel):
    """二维码/链接分享预览请求体。

    分享进入后先拉取链接内容预览，运营人工复核后再通过手动录入（source_type=qrcode）正式入库。
    """
    url: str
    channel_id: int


@router.post("/share")
async def share_preview(
    req: SharePreviewRequest,
    admin: AdminPayload = Depends(require_admin),
):
    """二维码/链接分享进入的预览门户（不直接入库）。

    拉取分享链接的正文预览，返回 title/content 供前端预填「手动录入」表单
    （source_type=qrcode），由运营复核后提交，避免自动入库脏数据。
    """
    from app.workflow.crawler.article_parser import extract as extract_article
    try:
        article = await extract_article(req.url)
    except Exception as e:
        return success(data={"url": req.url, "available": False, "error": str(e)[:200]})
    content = article.get("content")
    title = article.get("title") or req.url
    return success(data={
        "url": req.url,
        "title": title,
        "content": content,
        "source_type": MaterialSourceType.qrcode.value,
        "available": bool(content),
    })
