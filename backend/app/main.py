"""
FastAPI 应用入口

单体应用架构：业务服务 + APScheduler + AI 工作流模块在同一进程内。
启动顺序：FastAPI 应用初始化 → 建表（首次启动）→ 注册异常处理 → 挂载路由 → 启动调度器。

V1.2 起：
- 数据库改为 SQLite（嵌入式，无需外部容器）
- 缓存改为进程内 TTLCache（无需外部 Redis）
- 启动时通过 SQLAlchemy Base.metadata.create_all 自动建表（开发态）
"""
import asyncio
import mimetypes
import os
import re
from contextlib import asynccontextmanager
from email.utils import formatdate
from pathlib import Path

from loguru import logger

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from starlette.responses import Response




_PRAGMA_MATERIAL_INFO = "PRAGMA table_info(material)"
# 启动期迁移常用 SQL 片段（S1192：避免重复字面量）
_SQL_INT_NOT_NULL_DEFAULT0 = "INTEGER NOT NULL DEFAULT 0"
def _read_range_sync(full_path: str, start: int, content_length: int) -> bytes:
    """同步读取文件指定字节范围（供 async 上下文通过 asyncio.to_thread 调用，避免阻塞事件循环）。"""
    with open(full_path, "rb") as f:
        f.seek(start)
        return f.read(content_length)


class CORSStaticFiles(StaticFiles):
    """支持 Range 请求 + CORS 头的 StaticFiles 子类。

    用于 /audio 和 /bgm 路径，解决真机 BackgroundAudioManager 播放失败问题：
    1. 真机系统音频播放器需要 Range 请求支持（用于流式播放和 seek），
       Starlette StaticFiles 默认不支持 Range，导致 src:null errCode:0
    2. 开发者工具走 webview 受 CORS 限制，缺少头会 ERR_BLOCKED_BY_RESPONSE
    音频/封面属公开资源，允许跨域无安全风险；API 路径不受影响。
    """

    async def get_response(self, path: str, scope) -> Response:  # NOSONAR S3776: Range 请求分块响应逻辑不可再拆分
        # 优先处理 Range 请求：真机 BackgroundAudioManager 必须依赖 Range 才能流式播放
        # Starlette StaticFiles 不支持 Range，需自行实现 RFC 7233 分块响应
        request_headers = scope.get("headers", [])
        range_header = None
        for k, v in request_headers:
            if k.decode("latin-1").lower() == "range":
                range_header = v.decode("latin-1")
                break

        if range_header and range_header.startswith("bytes="):
            full_path = os.path.join(self.directory, path)
            if os.path.isfile(full_path):
                file_size = os.path.getsize(full_path)
                file_mtime = os.path.getmtime(full_path)
                # 解析 Range: bytes=start-end（end 可省略，表示到文件末尾）
                range_spec = range_header[6:].split(",")[0].strip()
                range_match = re.match(r"^(\d*)-(\d*)$", range_spec)
                if range_match:
                    start_str, end_str = range_match.groups()
                    start = int(start_str) if start_str else 0
                    end = int(end_str) if end_str else file_size - 1
                    # 边界保护：start 不超过文件大小，end 不超过文件末尾
                    start = min(start, file_size - 1)
                    end = min(end, file_size - 1)
                    if start <= end:
                        content_length = end - start + 1
                        content = await asyncio.to_thread(_read_range_sync, full_path, start, content_length)
                        # 206 Partial Content：满足 RFC 7233，真机播放器据此分块加载
                        response = Response(
                            content=content,
                            media_type=self._get_media_type(path),
                            status_code=206,
                        )
                        response.headers["Content-Range"] = f"bytes {start}-{end}/{file_size}"
                        response.headers["Accept-Ranges"] = "bytes"
                        response.headers["Content-Length"] = str(content_length)
                        response.headers["Access-Control-Allow-Origin"] = "*"
                        response.headers["Access-Control-Allow-Methods"] = "GET, HEAD, OPTIONS"
                        response.headers["Access-Control-Allow-Headers"] = "Range"
                        response.headers["Access-Control-Expose-Headers"] = "Content-Range, Accept-Ranges"
                        # 缓存头：音频文件内容不可变（文件名含 workflow_id），
                        # 标记 immutable 让小程序网络栈与 Tailscale 边缘节点缓存，
                        # 二次播放可直接走缓存，减少 Funnel 中转回源
                        response.headers["Cache-Control"] = "public, max-age=86400, immutable"
                        response.headers["ETag"] = f'"{file_size}-{int(file_mtime)}"'
                        response.headers["Last-Modified"] = formatdate(file_mtime, usegmt=True)
                        return response

        # 非 Range 请求或文件不存在时走默认逻辑（含 404 处理）
        response = await super().get_response(path, scope)
        response.headers["Access-Control-Allow-Origin"] = "*"
        response.headers["Access-Control-Allow-Methods"] = "GET, HEAD, OPTIONS"
        # 允许 Range 请求头：浏览器音频元素拖动进度条时会发送 Range 请求
        response.headers["Access-Control-Allow-Headers"] = "Range"
        response.headers["Access-Control-Expose-Headers"] = "Content-Range, Accept-Ranges"
        # 标记支持 Range：真机播放器据此决定是否发起分块请求
        response.headers["Accept-Ranges"] = "bytes"
        # 非 Range 请求也加缓存头：完整文件下载场景同样受益于缓存
        try:
            full_path = os.path.join(self.directory, path)
            if os.path.isfile(full_path):
                file_size = os.path.getsize(full_path)
                file_mtime = os.path.getmtime(full_path)
                response.headers["Cache-Control"] = "public, max-age=86400, immutable"
                response.headers["ETag"] = f'"{file_size}-{int(file_mtime)}"'
                response.headers["Last-Modified"] = formatdate(file_mtime, usegmt=True)
        except (OSError, ValueError):
            # 文件不存在或路径异常时跳过缓存头，不影响主流程
            pass
        return response

    def _get_media_type(self, path: str) -> str:
        """根据文件扩展名推断 MIME 类型，缺失时回退到 application/octet-stream。"""
        return mimetypes.guess_type(path)[0] or "application/octet-stream"

# Windows 注册表可能缺少常见前端文件类型的 MIME 映射，导致 FileResponse 返回 text/plain，
# 浏览器拒绝执行 JS 模块（Strict MIME type checking）。此处显式注册以确保正确返回。
mimetypes.add_type("application/javascript", ".js")
mimetypes.add_type("text/css", ".css")
mimetypes.add_type("image/svg+xml", ".svg")
# PWA 清单文件：浏览器要求 application/manifest+json 才会解析
mimetypes.add_type("application/manifest+json", ".webmanifest")

# T00775：SPA 入口（index.html）禁止启发式缓存——它引用按内容哈希命名的 assets chunk，
# 升级安装后旧 chunk 常残留（安装包不删除已移除文件），若浏览器复用旧 index.html，
# 就会静默加载旧版本页面（改了的 bug 在页面上"看不到"）。带哈希的 chunk 可长缓存，入口不行。
_NO_CACHE_HEADERS = {"Cache-Control": "no-cache, must-revalidate"}

from app.config import app_role, get_settings, runs_singleton_tasks
from app.core.exceptions import register_exception_handlers
from app.core.logging_setup import log_key_failure, setup_logging
from app.middleware.path_prefix import PathPrefixMiddleware
from app.middleware.rate_limit import RateLimitMiddleware
from app.middleware.request_id import RequestIdMiddleware
from app.paths import resolve_admin_dist
from app.routers.health import router as health_router
# C 端路由（小程序）
from app.routers.api.auth import router as c_auth_router
from app.routers.api.episodes import router as c_episodes_router
from app.routers.api.playlogs import router as c_playlogs_router
from app.routers.api.favorites import router as c_favorites_router
from app.routers.api.feedbacks import router as c_feedbacks_router
from app.routers.api.comments import router as c_comments_router
from app.routers.api.channels import router as c_channels_router
from app.routers.api.subscriptions import router as c_subscriptions_router
from app.routers.api.users import router as c_users_router
from app.routers.api.cos import router as c_cos_router
from app.routers.api.courses import router as c_courses_router
from app.routers.api.client_report import router as c_client_report_router
from app.routers.api.account import router as c_account_router
# T06370：安卓 App 配对码登录与多端同步
from app.routers.api.app_pairing import router as c_app_pairing_router

# B 端路由（运营后台）
from app.routers.admin.auth import router as b_auth_router
from app.routers.admin.reviews import router as b_reviews_router
from app.routers.admin.ads import router as b_ads_router
from app.routers.admin.stats import router as b_stats_router
from app.routers.admin.tunnel import router as b_tunnel_router
from app.routers.admin.workflows import router as b_workflows_router
from app.routers.admin.ai_config import router as b_ai_config_router
from app.routers.admin.assistant import router as b_assistant_router
from app.routers.admin.channels import router as b_channels_router
from app.routers.admin.queue import router as b_queue_router
from app.routers.admin.materials import router as b_materials_router
from app.routers.admin.scripts import router as b_scripts_router
from app.routers.admin.audio import router as b_audio_router
from app.routers.admin.system import router as b_system_router
from app.routers.admin.events import router as b_events_router
from app.routers.admin.feedbacks import router as b_feedbacks_router
# 关于页面（系统元信息 + 检查更新）
from app.routers.admin.about import router as b_about_router
# 移动端适配路由（SRS INT-M101~M105：收件箱 / 设备登记 / 推送注册 / 首页聚合 / 应急停服）
from app.routers.admin.mobile import router as b_mobile_router
# 终端用户管理路由（SRS M5：检索 / 启停）
from app.routers.admin.users import router as b_users_router
# 找书工具路由（T00601/T00603：书源检索，取件后走素材上传入库）
from app.routers.admin.ebooks import router as b_ebooks_router
# T00656 讲书稿模式与素材池
from app.routers.admin.book_pool import router as b_book_pool_router
# 数据库维护与系统清理模块（仅 admin）
from app.routers.admin.db_admin import router as b_db_admin_router
from app.routers.admin.maintenance import router as b_maintenance_router
# 自动审批模块（配置管理 + 统计 + 历史 + 重试）
from app.routers.admin.auto_review import router as b_auto_review_router
from app.routers.admin.backup import router as b_backup_router
# 审计日志统一读口（T02909：全量管理员可读）
from app.routers.admin.audit import router as b_audit_router
# 通知管理（钉钉消息通知，仅 admin）
from app.routers.admin.notification import router as b_notification_router
from app.routers.admin.cos import router as b_cos_router
# 内部路由（工作流调度）
from app.routers.internal.workflow import router as internal_workflow_router

settings = get_settings()


async def _init_sqlite_schema() -> None:
    """首次启动自动建表（开发态/单机 exe 部署用）。

    生产环境如需迁移可改用 Alembic；MVP 阶段直接 create_all 简化运维。
    所有 ORM 模型须在调用前完成导入，否则 Base.metadata 不知道这些表。
    """
    # 触发模型导入（避免循环依赖不在顶部导入）
    from app import models  # noqa: F401
    from app.database import Base, engine, normalize_metadata_for_sqlite

    # 规范化索引名以适配 SQLite 全局唯一约束（幂等）
    normalize_metadata_for_sqlite()

    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    logger.info("[startup] SQLite schema 已就绪")


async def _seed_default_admin() -> None:  # NOSONAR
    """首次启动自动 seed 默认 admin 用户（幂等）。

    解决 dev/exe 模式数据库路径不一致导致登录失败的问题：
    seed_admin.py 默认路径曾指向 dist/MorningBrief/data/news.db，
    与开发态运行时 backend/data/news.db 不一致。
    在 lifespan 中调用确保无论何种模式启动，admin 用户都被创建。
    """
    import sqlite3
    from app.paths import resolve_db_path
    from app.core.security import hash_password

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute('SELECT COUNT(*) FROM admin_user WHERE username = ?', ('admin',))
        if cur.fetchone()[0] > 0:
            return
        # T02845：初始口令可由 .env 的 ADMIN_INITIAL_PASSWORD 指定，留空沿用 admin123。
        # 只在「库里还没有 admin」时生效——已有账号不会被这条路径改口令。
        initial_password = get_settings().ADMIN_INITIAL_PASSWORD or 'admin123'
        cur.execute(
            'INSERT INTO admin_user (username, password_hash, role, status, nickname) VALUES (?, ?, ?, 1, ?)',
            ('admin', hash_password(initial_password), 'admin', 'Admin'),
        )
        conn.commit()
        # NFR-UX-05：原先这行是「默认 admin 用户已创建（admin/admin123）」——
        # 口令明文进日志文件，而日志默认留 7 天、还会被打包进诊断材料。
        # 初始口令的出处归 config/文档，不归日志。
        logger.info("[startup] 默认 admin 用户已创建 username=admin（初始口令见配置说明，不入日志）")
    finally:
        conn.close()


async def _migrate_channel_schema() -> None:  # NOSONAR
    """频道表结构迁移：为已存在的 channel 表追加新列（幂等）。

    SQLite 的 create_all 不会修改已存在表结构，新增字段需显式 ALTER TABLE。
    通过 PRAGMA table_info 检测列是否存在，已存在则跳过，实现幂等迁移。

    新增字段：schedule_time / intro_prompt / outro_prompt / constraint_prompt / rewrite_template
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        # PRAGMA table_info 返回 (cid, name, type, notnull, dflt_value, pk)
        cur.execute("PRAGMA table_info(channel)")
        existing_cols = {row[1] for row in cur.fetchall()}

        new_columns = [
            ("schedule_time", "TEXT"),
            ("intro_prompt", "TEXT"),
            ("outro_prompt", "TEXT"),
            ("constraint_prompt", "TEXT"),
            ("rewrite_template", "TEXT"),
            ("bgm_path", "TEXT"),
            ("bgm_volume", "REAL"),
            ("segment_gap_sec", "REAL"),
            ("bgm_gap_mode", "TEXT"),
            ("enable_thinking_question", "INTEGER"),
            ("rss_sources", "TEXT"),
            ("keywords", "TEXT"),
            ("min_duration_sec", "INTEGER"),
            # 展示排序权重：缓存命中判定以现有列集合为准，新增列需追加到此列表
            # NOT NULL DEFAULT 0 回填存量频道，避免 NULL 排序歧义
            ("display_order", _SQL_INT_NOT_NULL_DEFAULT0),
            # 频道级素材周期回溯天数：为空时回退 rewriter 动态值（3/7/14 天）
            ("material_lookback_days", "INTEGER"),
            # 业务范围扩展 MVP 字段：
            # selection_strategy=选题策略(heat/outline/manual)，为空回退 heat
            # enable_ad=是否投放广告(1/0)，课程频道设 0 关广告
            # manual_material_ids=manual 选题的素材 ID 列表(JSON 文本)
            ("selection_strategy", "TEXT"),
            ("enable_ad", "INTEGER"),
            ("manual_material_ids", "TEXT"),
            # 多频道适配 M2 字段：
            # channel_type=频道类型(news/course/audiobook)，默认 news 兼容存量
            # type_label=类型中文标签(冗余存储)；cover_url=封面图；disclaimer_level=风险提示等级
            ("channel_type", "TEXT NOT NULL DEFAULT 'news'"),
            ("type_label", "TEXT"),
            ("cover_url", "TEXT"),
            ("disclaimer_level", "TEXT NOT NULL DEFAULT 'none'"),
            # 书籍 RSS 预制源白名单（仅 audiobook 频道）：存储 book_rss.yaml 中的 source name 数组
            ("book_rss_sources", "TEXT"),
            # T00656 讲书稿模式：script_mode=book_pool 时忽略频道书源、改从素材池按序取书。
            # 快照列用于关闭模式时恢复原书源（不修改 rss.yaml，仅动频道字段）；
            # cursor/last_run_date/interval_days/loop 为按天取书的进度与调度状态。
            ("script_mode", "TEXT NOT NULL DEFAULT ''"),
            ("rss_sources_snapshot", "TEXT"),
            ("book_rss_sources_snapshot", "TEXT"),
            ("book_pool_interval_days", "INTEGER NOT NULL DEFAULT 1"),
            ("book_pool_loop", _SQL_INT_NOT_NULL_DEFAULT0),
            ("book_pool_cursor", _SQL_INT_NOT_NULL_DEFAULT0),
            ("book_pool_last_run_date", "TEXT"),
            ("book_pool_last_title", "TEXT"),
            # T04111：频道级全网搜索提示词（频道创建时按主题自动生成，可人工编辑）
            ("search_prompt", "TEXT"),
            # T00730：频道图标（上传或 AI 生成），URL 形式存储
            ("icon_url", "TEXT"),
        ]
        added = 0
        for col_name, col_type in new_columns:
            if col_name not in existing_cols:
                cur.execute(f"ALTER TABLE channel ADD COLUMN {col_name} {col_type}")
                added += 1
        if added > 0:
            conn.commit()
            logger.info("[startup] channel 表迁移完成，新增 {} 列", added)

        # T00656 反馈改造：book_pool_item 若在旧结构（无 book_key）下已建表，补列（幂等）。
        # 新部署由 create_all 直接建出含 book_key 的表，此分支自然跳过。
        cur.execute("PRAGMA table_info(book_pool_item)")
        pool_cols = {row[1] for row in cur.fetchall()}
        if pool_cols and "book_key" not in pool_cols:
            cur.execute("ALTER TABLE book_pool_item ADD COLUMN book_key VARCHAR(256) NOT NULL DEFAULT ''")
            conn.commit()
            logger.info("[startup] book_pool_item 表迁移完成，新增 book_key 列")
    except Exception as e:
        log_key_failure(domain="startup", event="channel 表迁移失败", exc=e, level="warning")
    finally:
        conn.close()


_EVT_MATERIAL_MIGRATION_FAILED = "material 表迁移失败"


async def _migrate_material_schema() -> None:  # NOSONAR
    """素材表结构迁移：为已存在的 material 表追加 channel_id 列（幂等）。

    SQLite 的 create_all 不会修改已存在表结构，新增字段需显式 ALTER TABLE。
    channel_id 用于频道级素材隔离：crawler 入库时写入频道 ID，rewriter 按频道选题。
    历史遗留数据 channel_id 为 NULL，rewriter 回退到全局素材池兼容旧数据。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(_PRAGMA_MATERIAL_INFO)
        existing_cols = {row[1] for row in cur.fetchall()}

        if "channel_id" not in existing_cols:
            cur.execute("ALTER TABLE material ADD COLUMN channel_id INTEGER")
            conn.commit()
            logger.info("[startup] material 表迁移完成，新增 channel_id 列")
    except Exception as e:
        log_key_failure(domain="startup", event=_EVT_MATERIAL_MIGRATION_FAILED, exc=e, level="warning")
    finally:
        conn.close()

async def _migrate_material_media_column() -> None:  # NOSONAR
    """素材表迁移：追加媒体类型字段（T00716 多媒体素材扩展，幂等）。

    SQLite 的 create_all 不会修改已存在表结构，需 ALTER TABLE 追加三列：
      media_type        素材类型 text/image/video（默认 text，既有文本素材兼容）
      media_url         媒体资源 URL / 静态路径（text 素材为空）
      media_thumb_url   媒体缩略图 URL（图片/视频预览用）
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(_PRAGMA_MATERIAL_INFO)
        existing = {row[1] for row in cur.fetchall()}
        alters = {
            "media_type": "ALTER TABLE material ADD COLUMN media_type TEXT NOT NULL DEFAULT 'text'",
            "media_url": "ALTER TABLE material ADD COLUMN media_url TEXT",
            "media_thumb_url": "ALTER TABLE material ADD COLUMN media_thumb_url TEXT",
        }
        for col, stmt in alters.items():
            if col not in existing:
                cur.execute(stmt)
        conn.commit()
        logger.info("[startup] material 表迁移完成，新增 media 列")
    except Exception as e:
        log_key_failure(domain="startup", event=_EVT_MATERIAL_MIGRATION_FAILED, exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_cover_url_column() -> None:  # NOSONAR
    """For material table migration: add cover_url column (idempotent).    SQLite create_all does not modify existing table structure.    cover_url stores the og:image cover URL for frontend segment images.    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(_PRAGMA_MATERIAL_INFO)
        existing_cols = {row[1] for row in cur.fetchall()}

        if "cover_url" not in existing_cols:
            cur.execute("ALTER TABLE material ADD COLUMN cover_url VARCHAR(512)")
            conn.commit()
            logger.info("[startup] material migration done, added cover_url column")
    except Exception as e:
        log_key_failure(domain="startup", event="material cover_url migration failed", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_material_dedup_column() -> None:  # NOSONAR
    """素材表结构迁移：为 material 表追加 dedup_key 列（幂等）。

    配合 MVP 输入适配器（文档上传 / 手动录入，source_type=list）：
    list 类型素材无真实 URL，用正文 content_hash 作为去重键，
    查重判定由 url 唯一约束改为 (source_type, dedup_key)。
    SQLite create_all 不修改已存在表结构，需显式 ALTER TABLE。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(_PRAGMA_MATERIAL_INFO)
        existing_cols = {row[1] for row in cur.fetchall()}

        if "dedup_key" not in existing_cols:
            cur.execute("ALTER TABLE material ADD COLUMN dedup_key VARCHAR(64)")
            conn.commit()
            logger.info("[startup] material 表迁移完成，新增 dedup_key 列")
    except Exception as e:
        log_key_failure(domain="startup", event="material dedup_key 迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_material_images_column() -> None:  # NOSONAR
    """素材表结构迁移：为 material 表追加 images_json 列（幂等，T00766）。

    文章全量图片 JSON 数组，供小程序详情页轮播。
    SQLite create_all 不修改已存在表结构，需显式 ALTER TABLE。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(_PRAGMA_MATERIAL_INFO)
        existing_cols = {row[1] for row in cur.fetchall()}

        if "images_json" not in existing_cols:
            cur.execute("ALTER TABLE material ADD COLUMN images_json TEXT")
            conn.commit()
            logger.info("[startup] material 表迁移完成，新增 images_json 列")
    except Exception as e:
        log_key_failure(domain="startup", event="material images_json 迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_material_source_type_constraint() -> None:  # NOSONAR
    """素材表迁移：删除 material.source_type 上的旧 ck_material_source_type CHECK 约束（幂等）。

    背景：早期 source_type 仅 rss/list 两值并加 CHECK 约束；扩展 book_rss/cos/api/qrcode
    多输入渠道后，约束会拒绝新值导致入库失败。模型层已移除该约束（新库不带），
    此处仅处理已存在数据库中的旧约束。

    兼容性：部分运行环境的 bundled SQLite 不支持 ALTER TABLE ... DROP CONSTRAINT
    （报 "near CONSTRAINT: syntax error"），原实现会静默失败、约束残留，
    导致 audiobook/cos/api/qrcode 等素材永远无法入库。故改用表重建法
    （rename → 建新表(去约束) → 拷数据 → 删旧表 → 改名 → 重建显式索引），
    对所有 SQLite 版本通用。约束不存在时不执行重建，幂等安全。
    """
    import re
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='material'")
        row = cur.fetchone()
        sql = (row[0] or "") if row else ""
        if "ck_material_source_type" not in sql:
            return  # 已迁移，幂等退出

        # 定位约束文本及其平衡的闭合括号（CHECK 体内含嵌套括号，不能用简单 [^)]*）
        cpos = sql.index("CONSTRAINT ck_material_source_type")
        comma_pos = sql.rindex(",", 0, cpos)
        popen = sql.index("(", cpos)
        depth, j = 0, popen
        while j < len(sql):
            if sql[j] == "(":
                depth += 1
            elif sql[j] == ")":
                depth -= 1
                if depth == 0:
                    break
            j += 1
        new_sql = sql[:comma_pos] + sql[j + 1:]

        # 捕获显式索引（跳过自动索引：sql IS NULL），重建后恢复
        cur.execute(
            "SELECT name, sql FROM sqlite_master WHERE type='index' "
            "AND tbl_name='material' AND sql IS NOT NULL"
        )
        indexes = cur.fetchall()
        # 动态读取列名，避免模型加列后硬编码失效
        cur.execute("PRAGMA table_info(material)")
        cols = [r[1] for r in cur.fetchall()]
        cols_str = ",".join(cols)

        cur.execute("ALTER TABLE material RENAME TO material_old")
        cur.execute(new_sql.replace("CREATE TABLE material", "CREATE TABLE material_new"))
        cur.execute(f"INSERT INTO material_new ({cols_str}) SELECT {cols_str} FROM material_old")
        cur.execute("DROP TABLE material_old")
        cur.execute("ALTER TABLE material_new RENAME TO material")
        for _name, idx_sql in indexes:
            cur.execute(idx_sql)
        conn.commit()
        logger.info("[startup] material 表迁移完成，移除 ck_material_source_type 约束（表重建法）")
    except Exception as e:
        conn.rollback()
        log_key_failure(domain="startup", event="material source_type 约束迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_channel_scoped_dedup() -> None:  # NOSONAR
    """去重按频道隔离的 schema 迁移（幂等，表重建法，兼容所有 SQLite 版本）。

    背景（2026-12-25 工作流批量失败）：此前 material.url 与 crawler_dedup.url_hash
    均为全局唯一，多个新闻频道共享全量 RSS 源时，先抓取的频道把新鲜条目全部
    占走，后续频道全部命中去重，crawl 报 0 新增/reuse，rewrite 无素材或只剩旧素材。
    修复为频道级唯一后，需同步迁移存量库：
    - material：UNIQUE(url) → CONSTRAINT uq_material_url_channel UNIQUE(url, channel_id)
    - crawler_dedup：新增 channel_id 列，移除 UNIQUE(url_hash)，建 (url_hash, channel_id) 索引
    迁移前请先备份数据库；两处均先检查现状，已迁移则直接跳过。
    """
    import re
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()

        # ---- material: UNIQUE(url) → UNIQUE(url, channel_id) ----
        cur.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='material'")
        row = cur.fetchone()
        material_sql = (row[0] or "") if row else ""
        if material_sql and re.search(r"UNIQUE\s*\(\s*url\s*\)", material_sql, re.I):
            cur.execute(
                "SELECT name, sql FROM sqlite_master WHERE type='index' "
                "AND tbl_name='material' AND sql IS NOT NULL"
            )
            indexes = cur.fetchall()
            cur.execute("PRAGMA table_info(material)")
            cols = [r[1] for r in cur.fetchall()]
            cols_str = ",".join(cols)
            new_sql = re.sub(
                r"UNIQUE\s*\(\s*url\s*\)",
                "CONSTRAINT uq_material_url_channel UNIQUE (url, channel_id)",
                material_sql, count=1, flags=re.I,
            )
            new_sql = re.sub(
                r"CREATE\s+TABLE\s+\"?material\"?",
                "CREATE TABLE material_new", new_sql, count=1, flags=re.I,
            )
            cur.execute("ALTER TABLE material RENAME TO material_old_scdedup")
            cur.execute(new_sql)
            cur.execute(
                f"INSERT INTO material_new ({cols_str}) SELECT {cols_str} FROM material_old_scdedup"
            )
            cur.execute("DROP TABLE material_old_scdedup")
            cur.execute("ALTER TABLE material_new RENAME TO material")
            for _name, idx_sql in indexes:
                cur.execute(idx_sql)
            logger.info("[startup] material 表迁移完成：URL 唯一约束改为 (url, channel_id) 频道级")

        # ---- crawler_dedup: 追加 channel_id，移除全局 UNIQUE(url_hash) ----
        cur.execute("PRAGMA table_info(crawler_dedup)")
        dedup_cols = [r[1] for r in cur.fetchall()]
        if dedup_cols and "channel_id" not in dedup_cols:
            cur.execute("ALTER TABLE crawler_dedup ADD COLUMN channel_id INTEGER")
            logger.info("[startup] crawler_dedup 表迁移完成：新增 channel_id 列")

        cur.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='crawler_dedup'")
        row = cur.fetchone()
        dedup_sql = (row[0] or "") if row else ""
        if dedup_sql and re.search(r"UNIQUE\s*\(\s*url_hash\s*\)", dedup_sql, re.I):
            cur.execute(
                "SELECT name, sql FROM sqlite_master WHERE type='index' "
                "AND tbl_name='crawler_dedup' AND sql IS NOT NULL"
            )
            indexes = cur.fetchall()
            cur.execute("PRAGMA table_info(crawler_dedup)")
            cols = [r[1] for r in cur.fetchall()]
            cols_str = ",".join(cols)
            new_sql = re.sub(
                r",\s*UNIQUE\s*\(\s*url_hash\s*\)", "", dedup_sql, count=1, flags=re.I,
            )
            new_sql = re.sub(
                r"CREATE\s+TABLE\s+\"?crawler_dedup\"?",
                "CREATE TABLE crawler_dedup_new", new_sql, count=1, flags=re.I,
            )
            cur.execute("ALTER TABLE crawler_dedup RENAME TO crawler_dedup_old_scdedup")
            cur.execute(new_sql)
            cur.execute(
                f"INSERT INTO crawler_dedup_new ({cols_str}) "
                f"SELECT {cols_str} FROM crawler_dedup_old_scdedup"
            )
            cur.execute("DROP TABLE crawler_dedup_old_scdedup")
            cur.execute("ALTER TABLE crawler_dedup_new RENAME TO crawler_dedup")
            for _name, idx_sql in indexes:
                cur.execute(idx_sql)
            logger.info("[startup] crawler_dedup 表迁移完成：移除全局 UNIQUE(url_hash)")

        cur.execute(
            "CREATE INDEX IF NOT EXISTS idx_crawler_dedup_url_hash_channel "
            "ON crawler_dedup (url_hash, channel_id)"
        )
        conn.commit()
    except Exception as e:
        conn.rollback()
        log_key_failure(
            domain="startup", event="频道级去重 schema 迁移失败", exc=e, level="error"
        )
    finally:
        conn.close()


async def _migrate_default_channel_filters() -> None:  # NOSONAR
    """为存量库中未配置任何采集过滤的默认新闻频道回填 RSS 源白名单（幂等）。

    仅当频道 rss_sources 与 keywords 都为空时才回填，绝不覆盖运营已配置的频道。
    """
    import json
    import sqlite3
    from app.paths import resolve_db_path
    from seed_channels import DEFAULT_CHANNEL_RSS_SOURCES

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(channel)")
        ch_cols = {r[1] for r in cur.fetchall()}
        if not {"rss_sources", "keywords"} <= ch_cols:
            return
        updated = 0
        for name, sources in DEFAULT_CHANNEL_RSS_SOURCES.items():
            cur.execute(
                "SELECT id, rss_sources, keywords FROM channel WHERE name = ?", (name,)
            )
            for ch_id, rss_sources, keywords in cur.fetchall():
                rss_empty = not (rss_sources or "").strip() or (rss_sources or "").strip() == "[]"
                kw_empty = not (keywords or "").strip()
                if rss_empty and kw_empty:
                    cur.execute(
                        "UPDATE channel SET rss_sources = ? WHERE id = ?",
                        (json.dumps(sources, ensure_ascii=False), ch_id),
                    )
                    updated += 1
        if updated:
            conn.commit()
            logger.info("[startup] 默认频道 RSS 源白名单回填完成：{} 个频道", updated)
    except Exception as e:
        conn.rollback()
        log_key_failure(
            domain="startup", event="默认频道 RSS 源白名单回填失败", exc=e, level="warning"
        )
    finally:
        conn.close()


async def _migrate_hls_url_columns() -> None:  # NOSONAR
    """为 episode / review 表追加 hls_url 列（幂等）。

    为什么单独迁移：SQLite create_all 不修改已存在表结构。
    hls_url 存放 HLS m3u8 清单 URL，配合小程序 BackgroundAudioManager.protocol='hls'
    实现分片流式播放。为空表示该节目未生成 HLS，客户端回退到 audio_url。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        for table in ("episode", "review"):
            cur.execute(f"PRAGMA table_info({table})")
            existing_cols = {row[1] for row in cur.fetchall()}
            if "hls_url" not in existing_cols:
                cur.execute(f"ALTER TABLE {table} ADD COLUMN hls_url TEXT")
                logger.info("[startup] {} 表迁移完成，新增 hls_url 列", table)
        conn.commit()
    except Exception as e:
        log_key_failure(domain="startup", event="hls_url 列迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_review_auto_approve_columns() -> None:  # NOSONAR
    """为 review 表追加 auto_approved / auto_trigger_reason 列（幂等）。

    为什么单独迁移：SQLite create_all 不修改已存在表结构。
    新增列用于标记系统自动审批通过的记录，便于审批历史追溯与统计。
    - auto_approved: Boolean，True 表示系统自动审批
    - auto_trigger_reason: Text，JSON 字符串，记录命中的规则列表
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(review)")
        existing_cols = {row[1] for row in cur.fetchall()}
        if "auto_approved" not in existing_cols:
            # Boolean 在 SQLite 中存储为 0/1，与现有 status 字段模式一致
            cur.execute("ALTER TABLE review ADD COLUMN auto_approved BOOLEAN DEFAULT 0")
            logger.info("[startup] review 表迁移完成，新增 auto_approved 列")
        if "auto_trigger_reason" not in existing_cols:
            cur.execute("ALTER TABLE review ADD COLUMN auto_trigger_reason TEXT")
            logger.info("[startup] review 表迁移完成，新增 auto_trigger_reason 列")
        conn.commit()
    except Exception as e:
        log_key_failure(domain="startup", event="review 自动审批列迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_duration_trace_columns() -> None:  # NOSONAR
    """为 review / episode 表追加时长改造留痕列（幂等）。

    为什么单独迁移：SQLite create_all 不修改已存在表结构。
    背景（T01925→T02028）：拼接阶段会把成品时长强制改造到允许区间（不足用 BGM/静音补足、
    超长用 atempo 压缩），而发布此前一直只落稿件字数估算值。这三列把实测口径正规带出来：
    - measured_duration_sec：成品实测时长，发布时优先取它（替代发布期网络探测）
    - original_duration_sec：改造前实测时长（内容真实长度，按内容核验用）
    - supplement_sec：补入秒数，>0 即「时长是凑出来的」，管理端据此标记
    列均可空、默认 NULL，历史行不回填（历史 90 条 episode.duration 已由
    _validate/t01925_backfill_duration.py 单独校正）。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    plan = {
        "review": [
            ("measured_duration_sec", "INTEGER"),
            ("original_duration_sec", "INTEGER"),
            ("supplement_sec", "INTEGER"),
        ],
        "episode": [
            ("supplement_sec", "INTEGER"),
            ("original_duration_sec", "INTEGER"),
        ],
    }
    try:
        cur = conn.cursor()
        for table, columns in plan.items():
            cur.execute(f"PRAGMA table_info({table})")
            existing_cols = {row[1] for row in cur.fetchall()}
            for col_name, col_type in columns:
                if col_name not in existing_cols:
                    cur.execute(f"ALTER TABLE {table} ADD COLUMN {col_name} {col_type}")
                    logger.info(
                        "[startup] {} 表迁移完成，新增 {} 列", table, col_name)
        conn.commit()
    except Exception as e:
        log_key_failure(domain="startup", event="时长改造留痕列迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_playlog_indexes() -> None:  # NOSONAR
    """播放日志表索引迁移：为已存在的 play_log 表追加复合索引（幂等）。

    SQLite 的 create_all 不会为已存在的表新增索引，需显式 CREATE INDEX。

    两个索引分别优化 /recent 的两段查询：
    1. idx_user_played_at：WHERE user_id=? ORDER BY played_at DESC 的分页查询
    2. idx_user_episode_played_at：子查询 WHERE user_id=? GROUP BY episode_id
       MAX(played_at) 的覆盖索引，避免回表全表扫描
    压测显示该接口 P95 达 498ms，加索引后预期 <100ms。

    CREATE INDEX IF NOT EXISTS 天然幂等，无需额外检测。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute(
            "CREATE INDEX IF NOT EXISTS ix_play_log_idx_user_played_at "
            "ON play_log (user_id, played_at)"
        )
        # 覆盖索引：子查询 SELECT user_id, episode_id, MAX(played_at) 可完全走索引
        # 避免 GROUP BY 时的全表扫描，用户播放记录多时收益显著
        cur.execute(
            "CREATE INDEX IF NOT EXISTS ix_play_log_user_episode_played_at "
            "ON play_log (user_id, episode_id, played_at)"
        )
        conn.commit()
        logger.info("[startup] play_log 表索引迁移完成（idx_user_played_at + idx_user_episode_played_at）")
    except Exception as e:
        log_key_failure(domain="startup", event="play_log 表索引迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_read_path_indexes() -> None:  # NOSONAR
    """T01579：三条热点读路径的复合索引迁移（幂等）。

    create_all 不会为已存在的表新增索引，需显式 CREATE INDEX IF NOT EXISTS。
    索引名遵循 database.normalize_metadata_for_sqlite 的 ix_<表名>_<原名> 约定，
    与模型 __table_args__ 声明保持一致（新库由 create_all 建，老库由本函数补）。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        # 收藏列表：WHERE user_id=? ORDER BY created_at DESC 分页
        cur.execute(
            "CREATE INDEX IF NOT EXISTS ix_favorite_idx_favorite_user_created "
            "ON favorite (user_id, created_at DESC)"
        )
        # 历史列表：WHERE status='published' ORDER BY date
        cur.execute(
            "CREATE INDEX IF NOT EXISTS ix_episode_idx_episode_status_date "
            "ON episode (status, date)"
        )
        # 按频道类型过滤（收藏/最近播放 JOIN channel）
        cur.execute(
            "CREATE INDEX IF NOT EXISTS ix_channel_idx_channel_type "
            "ON channel (channel_type)"
        )
        conn.commit()
        logger.info("[startup] T01579 读路径索引迁移完成（favorite/episode/channel 复合索引）")
    except Exception as e:
        log_key_failure(domain="startup", event="读路径索引迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_fts5_index() -> None:  # NOSONAR
    """创建 FTS5 全文索引虚拟表并同步现有数据（幂等）。

    为什么用 FTS5：LIKE '%关键词%' 无法走索引，全表扫描。
    episode 表数据量增长后搜索接口 P95 显著上升。
    FTS5 是 SQLite 原生全文索引，支持 MATCH 查询，性能比 LIKE 高 10-100 倍。

    虚拟表结构：
    - episode_fts(title) 仅索引标题字段
    - content='episode' content_rowid='id' 映射到 episode 表主键

    同步策略：
    - 首次创建后用 INSERT ... SELECT 把现有 episode.title 灌入 FTS 表
    - 触发器在 episode INSERT/UPDATE/DELETE 时自动同步 FTS 表
    - 幂等：IF NOT EXISTS + 触发器名固定，重复执行不会报错
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()

        # 检查 SQLite 是否支持 FTS5（极少数精简编译可能未启用）
        try:
            cur.execute("SELECT fts5(NULL)")
        except Exception:
            logger.warning("[startup] SQLite 未启用 FTS5 扩展，搜索降级为 LIKE")
            return

        # 创建 FTS5 虚拟表（content 映射到 episode 表）
        cur.execute(
            "CREATE VIRTUAL TABLE IF NOT EXISTS episode_fts "
            "USING fts5(title, content='episode', content_rowid='id')"
        )

        # 触发器：episode INSERT 后同步插入 FTS
        cur.execute(
            "CREATE TRIGGER IF NOT EXISTS episode_fts_ai AFTER INSERT ON episode "
            "BEGIN "
            "INSERT INTO episode_fts(rowid, title) VALUES (new.id, new.title); "
            "END"
        )
        # 触发器：episode DELETE 后同步删除 FTS
        cur.execute(
            "CREATE TRIGGER IF NOT EXISTS episode_fts_ad AFTER DELETE ON episode "
            "BEGIN "
            "INSERT INTO episode_fts(episode_fts, rowid, title) VALUES ('delete', old.id, old.title); "
            "END"
        )
        # 触发器：episode UPDATE 后同步更新 FTS
        cur.execute(
            "CREATE TRIGGER IF NOT EXISTS episode_fts_au AFTER UPDATE ON episode "
            "BEGIN "
            "INSERT INTO episode_fts(episode_fts, rowid, title) VALUES ('delete', old.id, old.title); "
            "INSERT INTO episode_fts(rowid, title) VALUES (new.id, new.title); "
            "END"
        )

        # 首次创建时灌入现有数据：检查 FTS 表是否为空
        cur.execute("SELECT COUNT(*) FROM episode_fts")
        fts_count = cur.fetchone()[0]
        cur.execute("SELECT COUNT(*) FROM episode")
        ep_count = cur.fetchone()[0]
        if fts_count == 0 and ep_count > 0:
            cur.execute(
                "INSERT INTO episode_fts(rowid, title) "
                "SELECT id, title FROM episode"
            )
            logger.info(
                "[startup] FTS5 索引初始化完成，灌入 {} 条历史数据", ep_count
            )
        else:
            logger.info("[startup] FTS5 索引就绪（{} 条已索引）", fts_count)

        conn.commit()
    except Exception as e:
        log_key_failure(domain="startup", event="FTS5 索引迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_user_disabled_column() -> None:  # NOSONAR
    """user 表追加 disabled 列（M5 FR-M502 终端用户启停，幂等）。

    SQLite create_all 不修改已存在表结构，新增字段需显式 ALTER TABLE。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(user)")
        existing = {row[1] for row in cur.fetchall()}
        if "disabled" not in existing:
            cur.execute("ALTER TABLE user ADD COLUMN disabled " + _SQL_INT_NOT_NULL_DEFAULT0)
            conn.commit()
            logger.info("[startup] user 表迁移完成，新增 disabled 列")
    except Exception as e:
        log_key_failure(domain="startup", event="user 表迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_adplacement_enabled_column() -> None:  # NOSONAR
    """ad_placement 表追加 enabled 列（M7 FR-M702 投放启停，幂等）。"""
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(ad_placement)")
        existing = {row[1] for row in cur.fetchall()}
        if "enabled" not in existing:
            cur.execute(
                "ALTER TABLE ad_placement ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1"
            )
            conn.commit()
            logger.info("[startup] ad_placement 表迁移完成，新增 enabled 列")
    except Exception as e:
        log_key_failure(domain="startup", event="ad_placement 表迁移失败", exc=e, level="warning")
    finally:
        conn.close()


def _migrate_auto_review_risk_columns() -> None:
    """auto_review_config 表追加风险确认列（T02492 / FR-UX-204，幂等）。

    同时把「总开关已开但三条校验全关」的存量配置点名出来：运行期护栏会拒绝
    这种组合自动放行，日志先说明原因，免得管理员以为自动审批无故失效。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(auto_review_config)")
        existing = {row[1] for row in cur.fetchall()}
        if not existing:
            return  # 表尚未创建（首次访问时由 get_config seed）
        added = []
        for col, ddl in (
            ("risk_acknowledged", "BOOLEAN NOT NULL DEFAULT 0"),
            ("risk_acknowledged_by", "TEXT"),
            ("risk_acknowledged_at", "DATETIME"),
        ):
            if col not in existing:
                cur.execute(f"ALTER TABLE auto_review_config ADD COLUMN {col} {ddl}")
                added.append(col)
        if added:
            conn.commit()
            logger.info("[startup] auto_review_config 迁移完成，新增列 {}", ",".join(added))
        cur.execute(
            "SELECT COUNT(*) FROM auto_review_config "
            "WHERE enabled = 1 AND require_content_safe = 0 "
            "AND require_steps_first_success = 0 "
            "AND (keyword_whitelist IS NULL OR keyword_whitelist IN ('', '[]'))"
        )
        if cur.fetchone()[0]:
            logger.warning(
                "[startup] 自动审批配置处于「总开关已开但三条校验全关」状态："
                "按 T02492 护栏，此类配置不再自动放行任何内容，全部转人工审核，"
                "请在「系统配置 > 自动审批」至少保留一条校验并勾选风险确认"
            )
    except Exception as e:
        log_key_failure(domain="startup", event="auto_review_config 风险列迁移失败", exc=e, level="warning")
    finally:
        conn.close()


def _migrate_script_quality_report_column() -> None:
    """script 表追加 quality_report 列（T01712 P1，幂等）。

    LLM 语义级质量审核报告（{passed, issue_count, issues:[...]}）落库于此，
    admin-web 从稿件接口读取展示。JSON 列无需长度约束，SQLite 宽松类型。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(script)")
        existing = {row[1] for row in cur.fetchall()}
        if "quality_report" not in existing:
            cur.execute("ALTER TABLE script ADD COLUMN quality_report JSON")
            conn.commit()
            logger.info("[startup] script 表迁移完成，新增 quality_report 列")
    except Exception as e:
        log_key_failure(domain="startup", event="script 表迁移失败", exc=e, level="warning")
    finally:
        conn.close()


def _migrate_workflow_step_quality_check() -> None:
    """workflow_step 表 CHECK 约束扩展：step_name 增加 quality_check（T01712 P1，幂等）。

    SQLite 无法 ALTER CHECK 约束（约束是表定义的一部分），沿用
    _migrate_material_source_type_constraint 的表重建法：
    rename → 建新表（新约束）→ 拷数据 → 删旧表 → 改名 → 重建显式索引。
    workflow_step 无被引用的子表，重建无级联风险；跳过条件用「建表 SQL
    已含 quality_check」判断，对 create_all 新建的库天然幂等。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='workflow_step'")
        row = cur.fetchone()
        sql = (row[0] or "") if row else ""
        if not sql or "quality_check" in sql:
            return  # 表不存在（首次启动由 create_all 建）或已含新步骤名，幂等退出

        new_sql = sql.replace(
            "step_name IN ('crawl', 'rewrite', 'tts', 'stitch', 'review', 'publish')",
            "step_name IN ('crawl', 'rewrite', 'quality_check', 'tts', 'stitch', 'review', 'publish')",
        )
        if new_sql == sql:
            # 历史库约束文本与预期模板不一致（手工改过或更老版本）：不盲目重建，告警留给人工处理，避免拷数据把错误结构固化。
            logger.warning("[startup] workflow_step CHECK 约束文本非预期，跳过迁移（请人工核查）")
            return

        # 捕获显式索引（跳过自动索引 sql IS NULL），重建后恢复
        cur.execute(
            "SELECT name, sql FROM sqlite_master WHERE type='index' "
            "AND tbl_name='workflow_step' AND sql IS NOT NULL"
        )
        indexes = cur.fetchall()
        cur.execute("PRAGMA table_info(workflow_step)")
        cols_str = ",".join(r[1] for r in cur.fetchall())

        cur.execute("ALTER TABLE workflow_step RENAME TO workflow_step_old")
        cur.execute(new_sql.replace("CREATE TABLE workflow_step", "CREATE TABLE workflow_step_new"))
        cur.execute(f"INSERT INTO workflow_step_new ({cols_str}) SELECT {cols_str} FROM workflow_step_old")
        cur.execute("DROP TABLE workflow_step_old")
        cur.execute("ALTER TABLE workflow_step_new RENAME TO workflow_step")
        for _name, idx_sql in indexes:
            cur.execute(idx_sql)
        conn.commit()
        logger.info("[startup] workflow_step 表迁移完成，step_name 约束已含 quality_check")
    except Exception as e:
        conn.rollback()
        log_key_failure(domain="startup", event="workflow_step 表迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _migrate_admin_inbox_dedup_column() -> None:  # NOSONAR
    """admin_inbox 追加 dedup_key 列 + (admin_id,msg_type,dedup_key) 唯一索引（T03304，幂等）。

    create_all 不会给已存在的表补列或补索引，而幂等去重必须落在数据库约束上
    （应用层「先查再插」在并发重放时会双写）。唯一索引含 admin_id：同一事件要发给
    每个 admin 各一条，收件人不同不算重复；dedup_key 为 NULL 的行 SQLite 视为互不相等，
    手工/测试写入不受影响。索引名与 models/mobile.py 的 Index 同名（ix_ 前缀不会被
    normalize_metadata_for_sqlite 改写），新建库与历史库最终结构一致。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(admin_inbox)")
        cols = {row[1] for row in cur.fetchall()}
        if not cols:
            return  # 表还不存在（create_all 未建），无从迁移
        if "dedup_key" not in cols:
            cur.execute("ALTER TABLE admin_inbox ADD COLUMN dedup_key VARCHAR(128)")
            logger.info("[startup] admin_inbox 表迁移完成，新增 dedup_key 列")
        cur.execute(
            "CREATE UNIQUE INDEX IF NOT EXISTS ix_admin_inbox_dedup "
            "ON admin_inbox (admin_id, msg_type, dedup_key)"
        )
        conn.commit()
    except Exception as e:
        conn.rollback()
        # 索引建不起来等于去重失效，是功能性问题，按 error 记而不是 warning
        log_key_failure(domain="startup", event="admin_inbox dedup_key 迁移失败", exc=e, level="error")
    finally:
        conn.close()


async def _migrate_feedback_attachments_column() -> None:  # NOSONAR
    """feedback 表追加 attachments 列（T06375 / REQ-026 P1，幂等）。

    create_all 不会给已存在的 feedback 表补列；老库升级后若缺该列，
    C 端提交反馈时 INSERT 会因列不匹配失败。
    """
    import sqlite3
    from app.paths import resolve_db_path

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA table_info(feedback)")
        cols = {row[1] for row in cur.fetchall()}
        if not cols:
            return  # 表还不存在（create_all 未建），无从迁移
        if "attachments" not in cols:
            cur.execute("ALTER TABLE feedback ADD COLUMN attachments TEXT")
            conn.commit()
            logger.info("[startup] feedback 表迁移完成，新增 attachments 列")
    except Exception as e:
        conn.rollback()
        log_key_failure(domain="startup", event="feedback attachments 列迁移失败", exc=e, level="warning")
    finally:
        conn.close()


async def _seed_default_channels() -> None:  # NOSONAR
    """首次启动自动 seed 默认频道（幂等）。

    调用 seed_channels.seed() 插入 8 个默认新闻频道，按 name 幂等。
    """
    import sqlite3
    from app.paths import resolve_db_path
    from seed_channels import DEFAULT_CHANNELS, default_rss_sources_json

    db_path = str(resolve_db_path())
    conn = sqlite3.connect(db_path)
    try:
        cur = conn.cursor()
        inserted = 0
        for name, description in DEFAULT_CHANNELS:
            cur.execute('SELECT COUNT(*) FROM channel WHERE name = ?', (name,))
            if cur.fetchone()[0] > 0:
                continue
            cur.execute(
                'INSERT INTO channel (name, description, is_active, rss_sources) VALUES (?, ?, 1, ?)',
                (name, description, default_rss_sources_json(name)),
            )
            inserted += 1
        if inserted > 0:
            conn.commit()
            logger.info("[startup] 默认频道已 seed，新增 {} 个", inserted)
    finally:
        conn.close()


# 频道资产允许的图片后缀（与 routers/admin/channels.py 的上传白名单同口径）
_CHANNEL_ASSET_SUFFIXES = {".jpg", ".jpeg", ".png", ".webp"}


def seed_channel_assets_from(src_dir, dst_dir) -> int:
    """把出厂频道资产（封面/图标）补齐到可写资产目录，返回补齐文件数（T00731）。

    必要性：打包态随包资源在只读的 _internal/data/channel_assets，而
    /channel-assets 静态挂载指向 exe 同级的可写 data/channel_assets；
    不补齐则全新安装的实例 12 个频道封面全部 404。

    策略（两条都重要）：
    - **仅补缺失**：目标已存在同名文件一律跳过，绝不覆盖（用户可能已替换）；
    - **同目录短路**：开发态源/目标同路径，直接返回 0，不做无意义拷贝。

    抽出为普通函数（非 async）以便单测直接验证；lifespan 里包装调用。
    """
    import shutil
    from pathlib import Path

    src = Path(src_dir)
    dst = Path(dst_dir)
    if not src.is_dir():
        return 0
    try:
        if src.resolve() == dst.resolve():
            return 0  # 开发态：源即目标
    except OSError:
        return 0
    dst.mkdir(parents=True, exist_ok=True)
    copied = 0
    for item in sorted(src.iterdir()):
        if not item.is_file() or item.suffix.lower() not in _CHANNEL_ASSET_SUFFIXES:
            continue
        target = dst / item.name
        if target.exists():
            continue
        shutil.copyfile(item, target)
        copied += 1
    return copied


async def _seed_default_channel_assets() -> None:  # NOSONAR
    """把随包发布的频道预制封面/图标播种到 data/channel_assets（幂等）。"""
    from app.paths import resolve_bundled_channel_assets_dir, resolve_channel_asset_dir

    try:
        copied = seed_channel_assets_from(
            resolve_bundled_channel_assets_dir(), resolve_channel_asset_dir()
        )
        if copied:
            logger.info("[startup] 频道预制资产已补齐 {} 个（data/channel_assets）", copied)
    except Exception as e:  # NOSONAR 资产缺失不应阻断启动
        log_key_failure(domain="startup", event="频道预制资产补齐失败（不影响启动）", exc=e, level="warning")


def _make_loop_exception_handler():
    """构造事件循环异常处理器，过滤 Windows Proactor 连接重置噪声。

    Windows asyncio ProactorEventLoop 在客户端（浏览器 audio 标签、Range 请求）
    提前关闭 TCP 连接时，_call_connection_lost 回调会抛 ConnectionResetError
    [WinError 10054]。这是 TCP 半关闭的正常行为，不属于服务端错误，但会被
    事件循环默认异常处理器以 ERROR 级别写入日志，污染监控并触发误告警。
    此处将其降级为 DEBUG 日志保留可观察性，其余异常走默认处理流程。

    过滤规则固定不配置化：WinError 10054 + ProactorBasePipeTransport 是
    Windows 平台 asyncio 的已知行为，配置开关只会增加运维负担而无业务价值。
    """
    def handler(loop, context):
        exception = context.get("exception")
        # 仅过滤 Windows Proactor 管道传输的连接重置：浏览器提前断开的已知噪声
        if isinstance(exception, ConnectionResetError):
            transport = context.get("transport")
            transport_cls = transport.__class__.__name__ if transport else ""
            if "ProactorBasePipeTransport" in transport_cls:
                logger.debug(
                    "忽略 Windows Proactor 连接重置（客户端提前关闭连接的已知行为）: {}",
                    context.get("message", ""),
                )
                return
        # 非过滤范围的异常走默认处理：确保真实错误仍被记录和告警
        loop.default_exception_handler(context)

    return handler


async def _shutdown_step(event: str, awaitable) -> bool:
    """停服链路的每一步单独兜：一步抛错不能把后面的步骤一起带走。

    NFR-UX-05 修前的两个坑（真实日志抽样里 [shutdown] 失败行数为 0 就是这么来的）：
    1. 调度器 / 写缓冲 / engine.dispose 全是裸 await，抛错直接中断 lifespan，
       既不留失败日志，也不再执行后续步骤（EventBus 任务与数据库引擎原地泄漏）；
    2. 唯一有 try/except 的是隧道，但它只 `str(e)` 一行，看不出抛点。
    做成模块级函数是为了能被单测直接驱动（lifespan 整体跑不起来于测试环境）。
    """
    try:
        await awaitable
        return True
    except Exception as e:
        log_key_failure(domain="shutdown", event=event, exc=e, level="warning")
        return False


@asynccontextmanager
async def lifespan(app: FastAPI):  # NOSONAR S3776: 生命周期初始化含多步资源准备与异常兜底
    """应用生命周期：启动时初始化资源，关闭时清理。"""
    # 初始化日志系统（幂等：launcher.py 已提前调用则此处 no-op）
    # 覆盖直接 import app.main 的场景（如 pytest）
    try:
        from app.paths import resolve_log_dir
        log_dir = str(resolve_log_dir())
    except Exception:
        log_dir = settings.LOG_DIR
    setup_logging(
        log_level=settings.LOG_LEVEL,
        log_dir=log_dir,
        log_file_max_mb=settings.LOG_FILE_MAX_MB,
        retention_days=settings.LOG_RETENTION_DAYS,
        dir_max_mb=settings.LOG_DIR_MAX_MB,
        # 每个 worker 进程都会走到这里；多进程时按 pid 分文件，避免同文件并发交错
        multi_process=int(settings.UVICORN_WORKERS or 1) > 1,
    )

    # 注册事件循环异常处理器：过滤浏览器提前断开连接导致的 WinError 10054 噪声
    # 必须在业务逻辑启动前注册，否则首个请求断开就会污染日志
    # 用 get_running_loop 而非 get_event_loop：lifespan 在事件循环内执行，前者更准确
    loop = asyncio.get_running_loop()
    loop.set_exception_handler(_make_loop_exception_handler())
    logger.info("[startup] 事件循环异常处理器已注册（过滤 Windows Proactor 连接重置噪声）")

    # 进程角色（T01660 路线 A）：workers>1 时把「整个应用只需跑一次」的副作用
    # （建表/迁移/seed、APScheduler、启动清理、隧道 auto_start 及其通知）收敛到 sched 进程，
    # api 进程只提供 HTTP。默认 all 时 singleton 恒为 True，行为与拆分前完全一致。
    role = app_role()
    singleton = runs_singleton_tasks()
    logger.info("[startup] 进程角色={}（一次性职责：{}）", role, "承担" if singleton else "不承担")
    if singleton:
        # 首次启动建表（SQLite 嵌入式，开发与生产共用此路径）
        await _init_sqlite_schema()

        # 自动 seed 默认 admin 用户（幂等，确保 dev/exe 模式均可登录）
        try:
            await _seed_default_admin()
        except Exception as e:
            log_key_failure(domain="startup", event="自动创建默认 admin 用户失败", exc=e, level="warning")

        # channel 表结构迁移（幂等追加 schedule_time / prompt / rss_sources / keywords 字段）
        try:
            await _migrate_channel_schema()
        except Exception as e:
            log_key_failure(domain="startup", event="channel 表迁移失败", exc=e, level="warning")

        # material 表结构迁移（幂等追加 channel_id 字段，用于频道级素材隔离）
        try:
            await _migrate_material_schema()
        except Exception as e:
            log_key_failure(domain="startup", event=_EVT_MATERIAL_MIGRATION_FAILED, exc=e, level="warning")

        # material table cover_url column migration (idempotent)
        try:
            await _migrate_cover_url_column()
            await _migrate_material_dedup_column()
            await _migrate_material_images_column()
            await _migrate_material_source_type_constraint()
            await _migrate_material_media_column()
            # 2026-12-25：去重按频道隔离（material.url/crawler_dedup.url_hash 复合唯一）
            await _migrate_channel_scoped_dedup()
        except Exception as e:
            log_key_failure(domain="startup", event="material cover_url migration failed", exc=e, level="warning")


        # episode/review 表 hls_url 列迁移（幂等追加，用于 HLS 分片播放）
        try:
            await _migrate_hls_url_columns()
        except Exception as e:
            log_key_failure(domain="startup", event="hls_url 列迁移失败", exc=e, level="warning")

        # review 表 auto_approved / auto_trigger_reason 列迁移（幂等追加，用于自动审批标记）
        try:
            await _migrate_review_auto_approve_columns()
        except Exception as e:
            log_key_failure(domain="startup", event="review 自动审批列迁移失败", exc=e, level="warning")

        # review/episode 时长改造留痕列迁移（T02028：实测时长与补足秒数正规落库）
        try:
            await _migrate_duration_trace_columns()
        except Exception as e:
            log_key_failure(domain="startup", event="时长改造留痕列迁移失败", exc=e, level="warning")

        # play_log 表索引迁移（幂等追加 idx_user_played_at 复合索引，优化 /recent 查询）
        try:
            await _migrate_playlog_indexes()
        except Exception as e:
            log_key_failure(domain="startup", event="play_log 表索引迁移失败", exc=e, level="warning")

        # T01579：收藏/历史/类型过滤三条读路径的复合索引迁移（幂等）
        try:
            await _migrate_read_path_indexes()
        except Exception as e:
            log_key_failure(domain="startup", event="读路径索引迁移失败", exc=e, level="warning")

        # FTS5 全文索引迁移（幂等创建虚拟表 + 触发器 + 历史数据灌入）
        try:
            await _migrate_fts5_index()
        except Exception as e:
            log_key_failure(domain="startup", event="FTS5 索引迁移失败", exc=e, level="warning")

        # user 表 disabled 列迁移（M5 FR-M502 终端用户启停）
        try:
            await _migrate_user_disabled_column()
        except Exception as e:
            log_key_failure(domain="startup", event="user disabled 列迁移失败", exc=e, level="warning")

        # ad_placement 表 enabled 列迁移（M7 FR-M702 投放启停）
        try:
            await _migrate_adplacement_enabled_column()
        except Exception as e:
            log_key_failure(domain="startup", event="ad_placement enabled 列迁移失败", exc=e, level="warning")

        # auto_review_config 风险确认列迁移（T02492 / FR-UX-204）
        try:
            _migrate_auto_review_risk_columns()
        except Exception as e:
            log_key_failure(domain="startup", event="auto_review_config risk 列迁移失败", exc=e, level="warning")

        # T01712 P1：script.quality_report 列迁移（LLM 质量审核报告落库）
        try:
            _migrate_script_quality_report_column()
        except Exception as e:
            log_key_failure(domain="startup", event="script quality_report 列迁移失败", exc=e, level="warning")

        # T01712 P1：workflow_step 表 CHECK 约束扩展（新增 quality_check 步骤名）
        try:
            _migrate_workflow_step_quality_check()
        except Exception as e:
            log_key_failure(domain="startup", event="workflow_step quality_check 约束迁移失败", exc=e, level="warning")

        # T03304：admin_inbox 追加 dedup_key + (admin_id,msg_type,dedup_key) 唯一索引（幂等）
        try:
            await _migrate_admin_inbox_dedup_column()
        except Exception as e:
            log_key_failure(domain="startup", event="admin_inbox dedup_key 迁移失败", exc=e, level="error")

        # T06375 / REQ-026 P1：feedback 追加 attachments 列（附件元数据 JSON，幂等）
        try:
            await _migrate_feedback_attachments_column()
        except Exception as e:
            log_key_failure(domain="startup", event="feedback attachments 列迁移失败", exc=e, level="warning")

        # 自动 seed 默认频道（幂等，确保工作流监控页频道选项非空）
        try:
            await _seed_default_channels()
        except Exception as e:
            log_key_failure(domain="startup", event="自动 seed 默认频道失败", exc=e, level="warning")

        # 存量默认新闻频道未配置采集过滤时，回填主题 RSS 源白名单（幂等、不覆盖人工配置）
        try:
            await _migrate_default_channel_filters()
        except Exception as e:
            log_key_failure(domain="startup", event="默认频道 RSS 源白名单回填失败", exc=e, level="warning")

        # 频道预制封面/图标补齐（T00731，幂等，仅补缺失不覆盖）
        await _seed_default_channel_assets()

    # 从 SQLite 加载 AI 配置覆盖到 Settings 单例（前端修改的配置热生效）
    from app.services.ai_config_service import AIConfigService
    from app.database import AsyncSessionLocal
    try:
        async with AsyncSessionLocal() as session:
            svc = AIConfigService(session)
            await svc.apply_config_to_settings()
    except Exception as e:
        log_key_failure(
            domain="config_load", event="加载 AI 配置（已回退 .env 默认值）", exc=e, level="warning"
        )

    # 从 SQLite 加载 COS 配置覆盖到 Settings 单例（前端「云端配置」页修改热生效）
    from app.services.cos_config_service import CosConfigService
    try:
        async with AsyncSessionLocal() as session:
            cos_svc = CosConfigService(session)
            await cos_svc.apply_config_to_settings()
    except Exception as e:
        log_key_failure(
            domain="config_load", event="加载 COS 配置（已回退 .env 默认值）", exc=e, level="warning"
        )

    # T02603 裁决3：存量「已开启但从未风险确认」的自动审批配置点名。
    # 运行期护栏只拦三条全关，老配置仍会零确认自动发布——只在启动日志点名，不改行为。
    try:
        from app.services.auto_review_service import log_legacy_unacknowledged
        async with AsyncSessionLocal() as session:
            await log_legacy_unacknowledged(session)
    except Exception as e:
        log_key_failure(
            domain="startup", event="自动审批存量风险确认点名失败", exc=e, level="warning"
        )

    # 以下三步都属「整个应用只需跑一次」：模板 seed 写库、APScheduler 定时任务、
    # 启动补跑清理（会真实删除文件）——api 进程跳过，避免重复执行与竞态
    if singleton:
        # 初始化通知预设模板（幂等：已存在的 event_type 跳过）
        # 与 AI 配置同一 session，避免重复创建连接
        try:
            from app.services.notification.template_service import TemplateService
            async with AsyncSessionLocal() as session:
                tpl_svc = TemplateService(session)
                inserted = await tpl_svc.seed_preset_templates()
                if inserted > 0:
                    logger.info("[startup] 通知预设模板已 seed，新增 {} 条", inserted)
        except Exception as e:
            log_key_failure(domain="startup", event="通知预设模板初始化失败", exc=e, level="warning")

        # 启动 APScheduler 定时任务（工作流调度 + 播放日志落库 + 黑名单清理）
        from app.services.workflow_scheduler import workflow_scheduler
        await workflow_scheduler.start()

        # 启动时补跑一次过期备份清理（2026-10-04）。
        # 原因：清理只挂在每日 04:00 的进程内 cron 上，若应用长期不开机（桌面端
        # 很常见），备份目录会一直累积无人回收——孤儿预备份快照就是这么攒下来的。
        # 启动时补跑是幂等的，且这批文件已超出保留窗口，删掉无副作用。
        try:
            from app.services.backup_service import BackupService
            _deleted = await BackupService.cleanup_old_backups()
            if _deleted > 0:
                logger.info("[startup] 已清理过期备份 {} 个", _deleted)
            # data/ 根目录的恢复残留快照（恢复流程异常时可能漏删）也一并收掉
            _stale = await BackupService.cleanup_stale_restore_snapshots()
            if _stale > 0:
                logger.info("[startup] 已清理残留恢复快照 {} 个", _stale)
        except Exception as e:
            log_key_failure(domain="startup", event="启动清理过期备份失败", exc=e, level="warning")

    # 启动播放进度写缓冲的周期 flush（P1 优化：进程内聚合 + 定时批量落库）
    # 注意：缓冲与下面的 EventBus 都是进程内 asyncio 状态，队列内容由本进程自己产生，
    # 因此所有角色（含 api）都必须各自启动消费者 —— 门掉它们会丢失本进程的进度写/事件
    from app.services.play_write_buffer import play_write_buffer
    await play_write_buffer.start()

    # 启动 EventBus 后台消费任务（工作流状态事件分发）
    # create_task 保留引用到 app.state，避免被 GC 回收导致任务中途取消
    from app.core.event_bus import get_event_bus
    event_bus = get_event_bus()
    app.state.event_bus_task = asyncio.create_task(event_bus.run_forever())
    logger.info("[startup] EventBus 已启动")

    if singleton:
        # 内网穿透：注入 on_started 回调，隧道启动成功后发送通知
        # 用 daemon 线程而非 asyncio：cloudflared/cpolar 是阻塞子进程，线程不占用事件循环
        from app.services.tunnel_service import get_tunnel_service, set_tunnel_service, TunnelService
        from app.services.tunnel_notifications import notify_tunnel_started, notify_autostart_failed
        try:
            # 注入带通知回调的 TunnelService 实例
            tunnel_svc = TunnelService(on_started=notify_tunnel_started)
            set_tunnel_service(tunnel_svc)
            cfg = tunnel_svc.get_config()
            if cfg.get("auto_start"):
                import threading

                def _auto_start_tunnel():
                    try:
                        url = tunnel_svc.start()
                        logger.info("[startup] 内网穿透隧道已自动启动: {}", url)
                    except Exception as e:
                        # 自动启动失败不影响主服务：日志 + 通知双保障
                        log_key_failure(domain="startup", event="内网穿透自动启动失败", exc=e, level="warning")
                        notify_autostart_failed(str(e))

                threading.Thread(target=_auto_start_tunnel, daemon=True).start()
        except Exception as e:
            log_key_failure(
                domain="config_load", event="读取隧道配置（跳过自动启动）", exc=e, level="warning"
            )

    yield

    # 关闭阶段与启动阶段严格对称：api 进程从未建立隧道、从未启动调度器，
    # 不能去停它们（APScheduler 未启动时 shutdown() 会抛 SchedulerNotStartedError）
    if singleton:
        # 关闭阶段：先停隧道（避免隧道继续转发流量到已关闭的服务），再停调度器，再关数据库引擎
        try:
            from app.services.tunnel_service import get_tunnel_service
            get_tunnel_service().stop()
        except Exception as e:
            logger.warning("[shutdown] 停止内网穿透隧道失败: {}", e)

        from app.services.workflow_scheduler import workflow_scheduler
        await _shutdown_step("停止工作流调度器", workflow_scheduler.stop())

    # 停止播放进度写缓冲并执行最终 flush（先停，避免关闭后仍有事件入队）
    from app.services.play_write_buffer import play_write_buffer
    await _shutdown_step("停止播放进度写缓冲", play_write_buffer.stop())

    # 停止 EventBus：设置 _running=False，run_forever 下次轮询时退出
    from app.core.event_bus import get_event_bus

    async def _drain_event_bus() -> None:
        get_event_bus().stop()
        event_bus_task = getattr(app.state, "event_bus_task", None)
        if event_bus_task:
            await asyncio.wait_for(event_bus_task, timeout=2.0)

    if await _shutdown_step("停止 EventBus 并回收消费任务", _drain_event_bus()):
        logger.info("[shutdown] EventBus 已停止")

    from app.database import engine
    if await _shutdown_step("释放 SQLite 引擎", engine.dispose()):
        logger.info("[shutdown] SQLite 引擎已释放")


def create_app() -> FastAPI:  # NOSONAR
    """应用工厂，便于测试时创建独立实例。"""
    app = FastAPI(
        title="MorningBrief 语音新闻播报 API",
        version="1.0.0",
        description="全自动 AI 内容生产工作流 + 微信小程序播报服务",
        docs_url="/docs" if settings.is_dev else None,
        redoc_url="/redoc" if settings.is_dev else None,
        lifespan=lifespan,
    )

    # RequestId 中间件：为每个请求注入全局流水号，贯穿全部日志
    app.add_middleware(RequestIdMiddleware)

    # 限流中间件：按客户端 IP 滑动窗口限流，防止恶意刷接口
    # 注册在 RequestId 之后（LIFO 后注册先执行）：限流前先有 request_id 便于日志关联
    app.add_middleware(RateLimitMiddleware)

    # 路径前缀重写：最后注册（LIFO 最外层最先执行），剥离 /news 前缀
    # 直接访问后端时浏览器按 Vite base='/news/' 请求 /news/admin/api/...，
    # 重写为 /admin/api/... 以命中后端路由（Funnel/Vite proxy 场景前缀已剥离，不受影响）
    app.add_middleware(PathPrefixMiddleware)

    # CORS：开发环境允许本地调试；生产环境单机 exe + 云函数 SCF 直连
    if settings.is_dev:
        app.add_middleware(
            CORSMiddleware,
            allow_origins=["*"],
            allow_credentials=True,
            allow_methods=["*"],
            allow_headers=["*"],
        )

    # 注册全局异常处理
    register_exception_handlers(app)

    # 挂载路由  # NOSONAR
    # 健康检查
    app.include_router(health_router)
    # C 端（小程序）
    app.include_router(c_auth_router)
    app.include_router(c_episodes_router)
    app.include_router(c_playlogs_router)
    app.include_router(c_favorites_router)
    app.include_router(c_feedbacks_router)
    app.include_router(c_comments_router)
    app.include_router(c_channels_router)
    app.include_router(c_subscriptions_router)
    app.include_router(c_users_router)
    # C 端 COS 直传（预签名上传）
    app.include_router(c_cos_router)
    # C 端课程进度聚合（FR-MC-04 / FR-MC-05 P1）
    app.include_router(c_courses_router)
    # C 端客户端告警上报（FR-MC-12 后续增强：未知 channel_type 等 best-effort 上报）
    app.include_router(c_client_report_router)
    # C 端账号数据自助删除（T02788 / J98：把隐私政策第七条的承诺变成功能）
    app.include_router(c_account_router)
    # T06370：安卓 App 配对码登录与多端同步
    app.include_router(c_app_pairing_router)

    # B 端（运营后台）
    app.include_router(b_auth_router)
    app.include_router(b_reviews_router)
    app.include_router(b_ads_router)
    app.include_router(b_stats_router)
    app.include_router(b_tunnel_router)
    app.include_router(b_workflows_router)
    app.include_router(b_ai_config_router)
    app.include_router(b_assistant_router)
    app.include_router(b_channels_router)
    app.include_router(b_queue_router)
    app.include_router(b_materials_router)
    app.include_router(b_scripts_router)
    app.include_router(b_audio_router)
    app.include_router(b_system_router)
    app.include_router(b_events_router)
    app.include_router(b_feedbacks_router)
    app.include_router(b_db_admin_router)
    app.include_router(b_maintenance_router)
    app.include_router(b_auto_review_router)
    app.include_router(b_backup_router)
    # 审计日志统一读口（T02909）
    app.include_router(b_audit_router)
    # 通知管理（钉钉消息通知）
    app.include_router(b_notification_router)
    # 云端存储 COS 配置与管理
    app.include_router(b_cos_router)
    # 关于页面（系统元信息 + 检查更新）
    app.include_router(b_about_router)
    # 移动端适配路由
    app.include_router(b_mobile_router)
    app.include_router(b_users_router)
    # 找书工具（书源检索 → 人工取件 → 素材上传入库）
    app.include_router(b_ebooks_router)
    app.include_router(b_book_pool_router)
    # 内部（工作流调度）
    app.include_router(internal_workflow_router)

    # 挂载 /audio 静态目录：TTS 本地存储回退的音频文件（COS 未配置时使用）
    # 路径与 uploader._local_root() 一致，开发态/打包态均自动创建目录
    try:
        from app.paths import resolve_data_dir
        audio_dir = Path(resolve_data_dir()) / "audio_cache"
    except Exception:
        audio_dir = Path("data/audio_cache")
    audio_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/audio", CORSStaticFiles(directory=str(audio_dir)), name="audio")

    # 挂载 /channel-assets 静态目录：频道图标/预制封面（T00730/T00731）
    try:
        from app.paths import resolve_channel_asset_dir
        channel_asset_dir = resolve_channel_asset_dir()
    except Exception:
        channel_asset_dir = Path("data/channel_assets")
    channel_asset_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/channel-assets", CORSStaticFiles(directory=str(channel_asset_dir)), name="channel-assets")

    # 挂载 /bgm 静态目录：频道 BGM 文件（预制 + 用户上传），前端试听用
    # 目录与 paths.resolve_bgm_dir() 一致，开发态/打包态均自动创建
    try:
        from app.paths import resolve_bgm_dir
        bgm_dir = resolve_bgm_dir()
    except Exception:
        bgm_dir = Path("data/bgm")
    bgm_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/bgm", CORSStaticFiles(directory=str(bgm_dir)), name="bgm")

    # 挂载 /avatars 静态目录：C 端用户上传的头像图片
    # 用普通 StaticFiles 即可：头像图片无需 Range 请求支持（浏览器 <image> 直接整文件加载）
    # 路径与 paths.resolve_avatar_dir() 一致，开发态/打包态均自动创建目录
    try:
        from app.paths import resolve_avatar_dir
        avatar_dir = resolve_avatar_dir()
    except Exception:
        avatar_dir = Path("data/avatars")
    avatar_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/avatars", StaticFiles(directory=str(avatar_dir)), name="avatars")

    # T06375：应用内更新清单与 APK 的发布目录（/ota/update-manifest.json）。
    # 发布时把签名 APK 与远端清单写入 data/ota；目录为空时仅返回 404，不影响主站。
    try:
        from app.paths import resolve_data_dir
        ota_dir = Path(resolve_data_dir()) / "ota"
    except Exception:
        ota_dir = Path("data/ota")
    ota_dir.mkdir(parents=True, exist_ok=True)
    app.mount("/ota", CORSStaticFiles(directory=str(ota_dir)), name="ota")

    # 挂载前端 SPA（B 端运营后台）
    # 路径区分模式（Tailscale Funnel /news/ 前缀）下需同时支持两种访问：
    # 1. Funnel 转发：前缀已剥离，后端收到 /assets/x.js、/review 等原路径
    # 2. 直接访问后端：浏览器按 Vite base='/news/' 请求 /news/assets/x.js、/news/review
    # 因此 /assets 和 /news/assets 都需挂载，fallback 也需识别并剥离 /news/ 前缀
    dist_dir = resolve_admin_dist()
    if dist_dir and dist_dir.exists():
        # /assets 目录：JS/CSS/图片等静态资源（Vite 构建产物）
        assets_dir = dist_dir / "assets"
        if assets_dir.exists():
            app.mount("/assets", StaticFiles(directory=str(assets_dir)), name="assets")
            # 路径区分模式：直接访问后端时浏览器按 base='/news/' 请求资源
            app.mount("/news/assets", StaticFiles(directory=str(assets_dir)), name="news_assets")

        # SPA history 模式 fallback：未匹配的 GET 请求返回 index.html
        # 必须在所有 API 路由之后注册，否则会覆盖 API 路由
        @app.get("/{full_path:path}", include_in_schema=False)
        async def _spa_fallback(full_path: str):
            # API 路径不 fallback，返回 404（避免 API 404 被误返回 index.html）
            # 同时识别带 /news/ 前缀的 API 路径（直接访问后端场景）
            if full_path.startswith(("api/", "admin/api/", "news/admin/api/")):
                raise HTTPException(status_code=404, detail="Not Found")
            # 剥离 /news/ 前缀：直接访问后端时浏览器按 base='/news/' 请求前端路由
            rel_path = full_path[5:] if full_path.startswith("news/") else full_path
            # 尝试返回根目录下的静态文件（如 favicon.ico、login/*.png）
            candidate = (dist_dir / rel_path).resolve()
            dist_resolved = dist_dir.resolve()
            if str(candidate).startswith(str(dist_resolved) + "\\") and candidate.is_file():
                return FileResponse(str(candidate))
            # SPA history 模式：返回 index.html，由前端路由接管
            # T00775：index.html **必须每次回源校验**（no-cache, must-revalidate）。
            # 它引用的是按内容哈希命名的 assets chunk：升级安装后旧 chunk 不会总被删除，
            # 若浏览器沿用启发式缓存里的旧 index.html，就会静默加载旧版页面（表现为
            # 「功能改了但页面上看不到」）。带哈希的 chunk 本身可长缓存，入口不可。
            return FileResponse(str(dist_dir / "index.html"), headers=_NO_CACHE_HEADERS)

    return app


app = create_app()
