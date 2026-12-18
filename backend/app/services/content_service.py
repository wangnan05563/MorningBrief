"""内容服务：今日节目、节目详情、历史列表、稿件、发布。

V1.2 起缓存层从 Redis 改为进程内 TTLCache：
- TTLCache 直接存 Python dict，无需 json 序列化
- 列表缓存逐页删除改为 delete_pattern 一次性清理
"""
from datetime import date

import re

from loguru import logger
from sqlalchemy import select, func
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.ext.asyncio import AsyncSession

from app.cache.manager import cache as cache_manager
from app.core.timeutil import localnow_naive
from app.models import Episode, Script, Review, EpisodeStatus, Channel
# T00809：素材图片聚合规则与审核详情共用（原先在本文件内联实现）
from app.services.material_images import aggregate_material_images

# 缓存 TTL（秒）：与数据变更频率匹配
TTL_TODAY = 3600   # 今日节目 1 小时
TTL_DETAIL = 1800  # 节目详情 30 分钟
TTL_LIST = 600     # 列表 10 分钟
TTL_SCRIPT = 1800  # 稿件 30 分钟
TTL_SEARCH = 60    # 搜索 60 秒：FTS5/LIKE 每次全查询，短 TTL 吸收重复/热点关键词

# CJK（中日韩）字符区间：用于判断关键词是否需要 LIKE 降级。
# \u3400-\u4dbf 扩展A；\u4e00-\u9fff 基本汉字；\uf900-\ufaff 兼容汉字；
# \u3040-\u30ff 日文假名；\uac00-\ud7af 韩文音节。
_CJK_RE = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff\u3040-\u30ff\uac00-\ud7af]")


def _contains_cjk(text: str) -> bool:
    """关键词是否含 CJK 字符。

    FTS5 unicode61 分词器不索引 CJK，中文/日文/韩文关键词 MATCH 恒为空，
    必须降级 LIKE 才能搜到；纯 ASCII/Latin 关键词 FTS5 已正确分词，空即真无命中。
    """
    return bool(_CJK_RE.search(text or ""))


class ContentService:
    def __init__(self, db: AsyncSession):
        self.db = db
        # 进程内缓存：替代原 Redis cache-aside，避免热点查询打 DB
        self.cache = cache_manager

    async def get_today_episode(self, channel_id: int | None = None) -> dict | list | None: # NOSONAR
        """今日节目，cache-aside：先查缓存，未命中查 DB 后回写。

        channel_id 指定时按频道过滤，返回该频道今日最新一期；
        未指定时返回今日所有已发布节目列表（多频道场景，每个频道保留最新一期）。
        """
        all_key = "episode:today:all"
        if channel_id is not None:
            cache_key = f"episode:today:ch:{channel_id}:v2"  # v2：+channel_icon 字段，旧缓存失效
            cached = await self.cache.get(cache_key)
            if cached:
                data = dict(cached)
                await self._attach_comment_counts([data])
                return data
        else:
            cached = await self.cache.get(all_key)
            if cached:
                data = [dict(e) for e in cached]
                await self._attach_comment_counts(data)
                return data

        today = date.today()
        stmt = select(Episode).where(
            Episode.date == today,
            Episode.status == EpisodeStatus.published,
        )
        if channel_id is not None:
            stmt = stmt.where(Episode.channel_id == channel_id)

        # 全部模式下：每个频道只保留今日最新一期（避免同一频道多次运行累积的多期）
        # 排序：按 channel_id 升序保证输出顺序稳定，前端无需二次排序
        stmt = stmt.order_by(Episode.channel_id.asc(), Episode.id.desc())

        result = await self.db.execute(stmt)
        episodes = result.scalars().all()

        if channel_id is not None:
            # 单频道：取最新一期；空则返回 None（不写缓存，便于下次穿透重查）
            if not episodes:
                return None
            data = self._episode_to_dict(episodes[0])
            # T09079：附带评论数，避免 Android 详情页固定显示「评论 0」
            await self._attach_comment_counts([data])
            # T00731：附带频道封面（AI 预制封面），供首页卡片渲染
            # T00730：附带频道图标（上传/AI 生成），供首页频道卡左上角小标
            data["channel_cover"] = await self._channel_cover_url(channel_id)
            data["channel_icon"] = await self._channel_icon_url(channel_id)
            await self.cache.set(cache_key, data, ttl=TTL_TODAY)
            return data

        # 全部：每个频道取最新一期（episodes 已按 channel_id asc, id desc 排好）
        seen_channels = set()
        unique = []
        for ep in episodes:
            if ep.channel_id in seen_channels:
                continue
            seen_channels.add(ep.channel_id)
            unique.append(self._episode_to_dict(ep))

        # T00731：批量附带频道封面（一次 IN 查询避免 N+1），首页卡片渲染 AI 预制封面
        # T00730：批量附带频道图标，供首页频道卡左上角小标
        if unique:
            from app.models import Channel as ChannelModel
            ch_ids = list(seen_channels)
            ch_rows = await self.db.execute(
                select(ChannelModel.id, ChannelModel.cover_url, ChannelModel.icon_url).where(
                    ChannelModel.id.in_(ch_ids)
                )
            )
            cover_map, icon_map = self._channel_art_maps(ch_rows.all())
            for e in unique:
                if e.get("channel_id") in cover_map:
                    e["channel_cover"] = cover_map[e["channel_id"]]
                if e.get("channel_id") in icon_map:
                    e["channel_icon"] = icon_map[e["channel_id"]]

        # 任务3：批量统计各 episode 的播放次数（一次 IN 查询避免 N+1）
        if unique:
            from app.models import PlayLog
            ep_ids = [e["id"] for e in unique]
            count_result = await self.db.execute(
                select(PlayLog.episode_id, func.count(PlayLog.id))
                .where(PlayLog.episode_id.in_(ep_ids))
                .group_by(PlayLog.episode_id)
            )
            count_map = {row[0]: row[1] for row in count_result.all()}
            for e in unique:
                e["play_count"] = count_map.get(e["id"], 0)

        await self._attach_comment_counts(unique)
        await self.cache.set(all_key, unique, ttl=TTL_TODAY)
        return unique

    async def get_episode_by_id(self, episode_id: int) -> dict | None:
        """节目详情，cache-aside。"""
        cache_key = f"episode:detail:{episode_id}"
        cached = await self.cache.get(cache_key)
        if cached:
            # T09079：缓存中的 comment_count 可能已过期；详情接口按副本补实时计数，
            # 不修改缓存里的原 dict（避免评论删改后仍返回旧值）。
            data = dict(cached)
            await self._attach_comment_counts([data])
            return data

        result = await self.db.execute(
            select(Episode).where(Episode.id == episode_id)
        )
        episode = result.scalar_one_or_none()
        if episode is None:
            return None

        data = self._episode_to_dict(episode)
        await self._attach_comment_counts([data])
        await self.cache.set(cache_key, data, ttl=TTL_DETAIL)
        return data

    async def get_history(
        self,
        page: int,
        size: int,
        channel_id: int | None = None,
        sort_order: str | None = None,
    ) -> dict:
        """历史列表分页，cache-aside。支持按频道过滤与日期正/倒序。

        任务7：sort_order='desc'（默认，最新在前）/ 'asc'（最旧在前）
        """
        if page < 1 or size < 1:
            return {"total": 0, "list": []}

        # cache_key 包含 sort_order，避免不同排序命中同一缓存
        # v2：本次新增 channel_cover 字段（历史页缩略图），旧缓存无此字段需失效
        sort_key = sort_order if sort_order in ("asc", "desc") else "desc"
        cache_key = f"episode:list:page:{page}:ch:{channel_id}:sort:{sort_key}:v2"
        cached = await self.cache.get(cache_key)
        if cached:
            data = {**cached, "list": [dict(e) for e in cached.get("list", [])]}
            await self._attach_comment_counts(data["list"])
            return data

        # 总数独立查询，避免扫描全部数据
        count_stmt = select(func.count(Episode.id)).where(
            Episode.status == EpisodeStatus.published
        )
        if channel_id is not None:
            count_stmt = count_stmt.where(Episode.channel_id == channel_id)
        count_result = await self.db.execute(count_stmt)
        total = count_result.scalar() or 0

        # 任务7：按 sort_order 选择排序方向
        date_order = Episode.date.asc() if sort_key == "asc" else Episode.date.desc()
        id_order = Episode.id.asc() if sort_key == "asc" else Episode.id.desc()
        offset = (page - 1) * size
        list_stmt = (
            select(Episode)
            .where(Episode.status == EpisodeStatus.published)
            .order_by(date_order, id_order)
            .offset(offset)
            .limit(size)
        )
        if channel_id is not None:
            list_stmt = list_stmt.where(Episode.channel_id == channel_id)
        result = await self.db.execute(list_stmt)
        episodes = result.scalars().all()

        list_data = [self._episode_list_item(ep) for ep in episodes]
        await self._attach_play_counts(list_data)
        await self._attach_channel_art(list_data)
        await self._attach_comment_counts(list_data)

        data = {"total": total, "list": list_data}
        await self.cache.set(cache_key, data, ttl=TTL_LIST)
        return data

    @staticmethod
    def _episode_list_item(ep: Episode) -> dict:
        """历史列表单项摘要字段。"""
        return {
            "id": ep.id,
            "date": ep.date.isoformat() if ep.date else None,
            "title": ep.title,
            "duration": ep.duration,
            "cover_url": ep.cover_url,
            "categories": ep.categories or [],
            "channel_id": ep.channel_id,
            "comment_count": 0,
        }

    async def _attach_play_counts(self, list_data: list[dict]) -> None:
        """任务3：批量统计各 episode 的播放次数（一次 IN 查询避免 N+1）。"""
        if not list_data:
            return
        from app.models import PlayLog
        ep_ids = [e["id"] for e in list_data]
        count_result = await self.db.execute(
            select(PlayLog.episode_id, func.count(PlayLog.id))
            .where(PlayLog.episode_id.in_(ep_ids))
            .group_by(PlayLog.episode_id)
        )
        count_map = {row[0]: row[1] for row in count_result.all()}
        for e in list_data:
            e["play_count"] = count_map.get(e["id"], 0)

    async def _attach_channel_art(self, list_data: list[dict]) -> None:
        """历史页缩略图：批量附带频道封面/图标（与 get_today 同配方——一次 IN 查询
        避免 N+1，相对路径补音频同源 base，保证小程序 <image> 可直接加载）。"""
        if not list_data:
            return
        from app.models import Channel as ChannelModel
        ch_ids = list({e["channel_id"] for e in list_data if e.get("channel_id") is not None})
        if not ch_ids:
            return
        ch_rows = await self.db.execute(
            select(ChannelModel.id, ChannelModel.cover_url, ChannelModel.icon_url).where(
                ChannelModel.id.in_(ch_ids)
            )
        )
        cover_map, icon_map = self._channel_art_maps(ch_rows.all())
        for e in list_data:
            if e.get("channel_id") in cover_map:
                e["channel_cover"] = cover_map[e["channel_id"]]
            if e.get("channel_id") in icon_map:
                e["channel_icon"] = icon_map[e["channel_id"]]

    async def _attach_comment_counts(self, list_data: list[dict]) -> None:
        """T09079：批量统计各 episode 的评论数，一次 IN 查询避免 N+1。"""
        if not list_data:
            return
        from app.models import Comment
        ep_ids = [e["id"] for e in list_data if e.get("id") is not None]
        if not ep_ids:
            return
        count_result = await self.db.execute(
            select(Comment.episode_id, func.count(Comment.id))
            .where(Comment.episode_id.in_(ep_ids))
            .group_by(Comment.episode_id)
        )
        count_map = {row[0]: row[1] for row in count_result.all()}
        for e in list_data:
            e["comment_count"] = count_map.get(e.get("id"), 0)

    # FR-MC-07 D1 修正(R1)：前端「课程」筛选含 audiobook（与首页分组一致），
    # 后端按聚合组过滤，避免有声书频道在「课程」筛选下被遗漏。
    # 仅 news/course/audiobook 三类；course 聚合组显式纳入 audiobook。
    _CHANNEL_TYPE_GROUP = {
        "course": ["course", "audiobook"],
    }

    async def search_episodes(  # NOSONAR
        self, keyword: str, page: int, size: int, channel_type: str | None = None
    ) -> dict:
        """节目搜索：优先用 FTS5 全文索引，回退到 LIKE 模糊匹配。

        FTS5 性能比 LIKE 高 10-100 倍（走倒排索引而非全表扫描）。
        关键词含双引号或特殊字符时 FTS5 MATCH 可能报错，降级为 LIKE。

        channel_type（FR-MC-07 / D1，P1）：按频道类型过滤（news/course/audiobook）。
        先查该类型（含聚合组）下已启用的频道 id 集合，再过滤 episode.channel_id IN (...)。
        course 筛选按聚合组展开为 course + audiobook（R1 修正）。
        channel_ids 来自本库查询的整数，非用户输入，内插到 raw SQL 安全。
        同时为每个结果附加 channel_type / channel_name，供前端类型标签展示。
        """
        if not keyword or page < 1 or size < 1:
            return {"total": 0, "list": []}

        # 按频道类型过滤：解析该类型（含聚合组）下的频道 id 集合
        ch_ids: list = []
        if channel_type:
            type_filter = self._CHANNEL_TYPE_GROUP.get(channel_type, [channel_type])
            ch_result = await self.db.execute(
                select(Channel.id).where(
                    Channel.channel_type.in_(type_filter), Channel.is_active == 1
                )
            )
            ch_ids = [r[0] for r in ch_result.all()]
            if not ch_ids:
                return {"total": 0, "list": []}

        # cache-aside：相同关键词+分页+类型命中缓存，吸收热点搜索与翻页重复查询
        # TTL_SEARCH=60s 短窗口，发布新节目后最多 60s 内可搜到（publish_episode 也主动失效）
        cache_key = f"episode:search:{keyword}:{page}:{size}:{channel_type or 'all'}"
        cached = await self.cache.get(cache_key)
        if cached:
            data = {**cached, "list": [dict(e) for e in cached.get("list", [])]}
            await self._attach_comment_counts(data["list"])
            return data

        offset = (page - 1) * size
        data = None

        # FTS5 路径附加的频道类型过滤子句（channel_id 来自 episode 表，可直接 IN）
        ch_filter = (
            f"AND episode.channel_id IN ({','.join(str(c) for c in ch_ids)})"
            if ch_ids
            else ""
        )

        # 尝试 FTS5 全文检索（性能最优）
        try:
            from sqlalchemy import text as sql_text

            # FTS5 MATCH 语法：关键词作为整体短语匹配
            # 用参数绑定避免 SQL 注入（FTS5 不支持传统参数化，但 SQLAlchemy text 可安全传递）
            # 双引号包裹让 FTS5 把关键词作为 phrase 查询，避免被分词
            fts_query = f'"{keyword}"'

            # 总数（FTS5 JOIN episode 过滤已发布 + 类型）
            count_sql = sql_text(
                "SELECT COUNT(*) FROM episode_fts fts "
                "JOIN episode ON episode.id = fts.rowid "
                "LEFT JOIN channel c ON c.id = episode.channel_id "
                f"WHERE episode_fts MATCH :q "
                "AND episode.status = 'published' "
                f"{ch_filter}"
            )
            count_result = await self.db.execute(count_sql, {"q": fts_query})
            total = count_result.scalar() or 0

            # 分页（按 date 倒序），并取频道类型/名称用于前端标签
            list_sql = sql_text(
                "SELECT episode.id, episode.date, episode.title, "
                "episode.duration, episode.cover_url, episode.categories, "
                "c.id, c.channel_type, c.name "
                "FROM episode_fts fts "
                "JOIN episode ON episode.id = fts.rowid "
                "LEFT JOIN channel c ON c.id = episode.channel_id "
                f"WHERE episode_fts MATCH :q "
                "AND episode.status = 'published' "
                f"{ch_filter} "
                "ORDER BY episode.date DESC, episode.id DESC "
                "LIMIT :limit OFFSET :offset"
            )
            result = await self.db.execute(
                list_sql, {"q": fts_query, "limit": size, "offset": offset}
            )
            rows = result.all()

            list_data = [
                {
                    "id": r[0],
                    # raw SQL 返回的 episode.date 是 SQLite TEXT 字符串（无 ORM 类型映射），
                    # 直接作为 ISO 字符串返回；防御 date/datetime 对象来源时再 isoformat。
                    "date": r[1].isoformat() if hasattr(r[1], "isoformat") else (r[1] or None),
                    "title": r[2],
                    "duration": r[3],
                    "cover_url": r[4],
                    "categories": r[5] or [],
                    "channel_id": r[6],
                    "channel_type": r[7] or "news",
                    "channel_name": r[8] or "",
                }
                for r in rows
            ]

            data = {"total": total, "list": list_data}
        except SQLAlchemyError as e:
            # FTS5 不可用 / MATCH 语法错误（含特殊字符）/ 表缺失等 DB 错误，
            # 降级到 LIKE 保证可用性。收窄为 SQLAlchemyError：避免吞掉编程错误
            # （如结果字段类型异常），真实 bug 应向上抛而非被静默成空结果。
            # exc_info=True 保留可观测性，便于发现 FTS5 持续不可用或查询缺陷。
            logger.warning("search_episodes FTS5 查询异常，降级 LIKE: {}", e, exc_info=True)

        # B4 优化：仅在关键词含 CJK 时空结果降级 LIKE（减少纯 ASCII 合法无命中的多余查询）。
        # FTS5 unicode61 不索引 CJK → 中文/日文/韩文关键词 MATCH 恒为空，必须 LIKE 补查；
        # 纯 ASCII/Latin 关键词 FTS5 已正确分词，空结果即「真无命中」，无需再打一次 LIKE。
        # 语义副作用（可接受，与本接口「优先 FTS5」设计一致）：纯 ASCII 搜索由「子串匹配」
        # 退化为「词/短语匹配」，不再命中 keywords⊃keyword 这类子串；CJK 仍走 LIKE 子串。
        if data is not None and data.get("total", 0) == 0 and _contains_cjk(keyword):
            data = None

        if data is None:
            # 降级：LIKE 模糊匹配（原 MVP 实现），JOIN channel 取类型/名称
            escaped = keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            pattern = f"%{escaped}%"

            like_where = [
                Episode.status == EpisodeStatus.published,
                Episode.title.like(pattern, escape="\\"),
            ]
            if ch_ids:
                like_where.append(Episode.channel_id.in_(ch_ids))

            count_result = await self.db.execute(
                select(func.count(Episode.id)).where(*like_where)
            )
            total = count_result.scalar() or 0

            result = await self.db.execute(
                select(Episode, Channel.id, Channel.channel_type, Channel.name)
                .join(Channel, Channel.id == Episode.channel_id, isouter=True)
                .where(*like_where)
                .order_by(Episode.date.desc(), Episode.id.desc())
                .offset(offset)
                .limit(size)
            )
            rows = result.all()

            list_data = [
                {
                    "id": ep.id,
                    "date": ep.date.isoformat() if ep.date else None,
                    "title": ep.title,
                    "duration": ep.duration,
                    "cover_url": ep.cover_url,
                    "categories": ep.categories or [],
                    "channel_id": ch_id,
                    "channel_type": (ch_type if ch_type else None) or "news",
                    "channel_name": (ch_name if ch_name else None) or "",
                }
                for ep, ch_id, ch_type, ch_name in rows
            ]

            data = {"total": total, "list": list_data}

        await self._attach_comment_counts(data["list"])
        await self.cache.set(cache_key, data, ttl=TTL_SEARCH)
        return data

    async def get_script(self, episode_id: int) -> dict | None:  # NOSONAR
        """稿件全文，懒加载：先查 episode 拿 script_id，再查 script 表。

        V1.3：响应追加 sources 字段，展示每段新闻来源 URL（版权溯源合规）。
        sources 来自 Segment.material_ids 关联的 Material 表，按 seq 排序。
        """
        # cache_key 加 v2 后缀：本次新增 segments.cover_url 字段，旧缓存无此字段需失效
        cache_key = f"script:detail:v3:{episode_id}"  # v3：+images 字段（T00766），旧缓存失效
        cached = await self.cache.get(cache_key)
        if cached:
            return cached

        # 先取 script_id，避免无条件扫 script 表
        result = await self.db.execute(
            select(Episode.script_id).where(Episode.id == episode_id)
        )
        script_id = result.scalar_one_or_none()
        if script_id is None:
            return None

        result = await self.db.execute(
            select(Script).where(Script.id == script_id)
        )
        script = result.scalar_one_or_none()
        if script is None:
            return None

        # 拼装 sources：遍历 segments 的 material_ids，联表查询 Material
        from app.models import Material
        sources = []
        segments = script.segments or []
        # 收集所有 material_ids（去重）
        all_material_ids = set()
        for seg in segments:
            material_ids = seg.get("material_ids") if isinstance(seg, dict) else None
            if material_ids:
                all_material_ids.update(material_ids)

        materials_map = {}
        if all_material_ids:
            mat_result = await self.db.execute(
                select(Material).where(Material.id.in_(list(all_material_ids)))
            )
            for mat in mat_result.scalars().all():
                materials_map[mat.id] = mat

        # 按 segment 顺序拼装 sources，并把每个 segment 第一个有封面的 material
        # 的 cover_url 注入 segment，供前端"虚化背景"和"分段配图"使用
        # 任务10+任务2：segments 缺少 cover_url 字段，前端无法显示分段图片
        # 任务11：sources 的 seq 必须从 1 重新编号（之前用 segment.seq 会从 2 开始，因为
        #   第 1 段通常是开场白没有 material_ids，sources 直接从第 2 段开始）
        enriched_segments = []
        source_seq = 0  # sources 自己的 1-based 序号
        # T00766：节目级全量图片集——按素材顺序聚合各素材 images_json（封面在前），
        # 去重后截断上限（轮播 9 张足够，避免超长文章拖垮首屏）。
        # T00809：聚合规则抽到 material_images 助手，与审核详情共用同一口径
        ordered_mats: list = []
        for seg in segments:
            if not isinstance(seg, dict):
                enriched_segments.append(seg)
                continue
            material_ids = seg.get("material_ids") or []
            seg_cover = None
            for mid in material_ids:
                mat = materials_map.get(mid)
                if mat:
                    source_seq += 1
                    sources.append({
                        "seq": source_seq,
                        "title": mat.title,
                        "url": mat.url,
                        "category": mat.category,
                        "source": mat.source,
                        "cover_url": mat.cover_url,
                    })
                    # 取该 segment 第一个有封面的 material 作为分段封面
                    if not seg_cover and mat.cover_url:
                        seg_cover = mat.cover_url
                    ordered_mats.append(mat)
            enriched_seg = dict(seg)
            if seg_cover:
                enriched_seg["cover_url"] = seg_cover
            enriched_segments.append(enriched_seg)

        episode_images = aggregate_material_images(ordered_mats)

        data = {
            "episode_id": episode_id,
            "script": script.full_text,
            "segments": enriched_segments,
            "sources": sources,
            # T00766：节目级图片集（去重、上限 9），前端轮播优先消费；
            # 空数组时前端回退 segments 封面 / 正文图片标记
            "images": episode_images[:9],
        }
        await self.cache.set(cache_key, data, ttl=TTL_SCRIPT)
        return data

    async def publish_episode(self, workflow_id: str, review_id: int) -> int:
        """审核通过后创建 episode 并发布。

        流程：
        1. 从 review 表读取 script_id + audio_url + episode_date
        2. 从 script 表读取 categories + estimated_duration
        3. 从 workflow 表读取 channel_id（多频道架构下节目归属频道）
        4. 创建 episode 记录（status=published）
        5. 主动失效缓存：DEL episode:today + episode:list:page:* + episode:detail:{id}
        6. 返回 episode_id
        """
        # 1. 读 review
        result = await self.db.execute(
            select(Review).where(Review.id == review_id)
        )
        review = result.scalar_one_or_none()
        if review is None:
            from app.core.exceptions import NotFoundError
            raise NotFoundError("审核记录不存在")

        # 2. 读 script 获取分类与时长
        result = await self.db.execute(
            select(Script).where(Script.id == review.script_id)
        )
        script = result.scalar_one_or_none()

        # 3. 读 workflow 获取 channel_id（多频道架构）
        channel_id, channel_name = await self._resolve_publish_channel(workflow_id)
        # 任务1：标题必须含频道名（无 channel_name 时降级为原模板，避免破坏既有数据）
        date_part = f"{review.episode_date.month}月{review.episode_date.day}日"
        if channel_name:
            title = f"{date_part} · {channel_name}"
        else:
            title = f"{date_part} · 今日要闻"

        # 4. 创建 episode
        # 时长口径（T01925→T02028）：优先用拼接阶段落库的成品实测值，其次才是发布期探测，
        # 最后回退稿件估算。estimated_duration 是按字数反算的，不含拼接阶段的 BGM/静音补足与
        # atempo 压缩，两者可差数百秒，落估算值会让进度条与完播口径偏移。
        # supplement_sec>0 说明成品时长含「凑出来的秒数」，快照到 episode 供运营按内容核验。
        measured_duration = review.measured_duration_sec or await self._measure_audio_duration(
            review.audio_url
        )
        episode = Episode(
            date=review.episode_date,
            title=title,
            duration=measured_duration or (script.estimated_duration if script else 600),
            audio_url=review.audio_url,
            # HLS URL 从 review 拷贝：拼接阶段生成，发布时落入 episode 表
            hls_url=review.hls_url,
            supplement_sec=review.supplement_sec,
            original_duration_sec=review.original_duration_sec,
            script_id=review.script_id,
            review_id=review.id,
            categories=script.categories if script else None,
            status=EpisodeStatus.published,
            workflow_id=workflow_id,
            channel_id=channel_id,
            published_at=localnow_naive(),
        )
        self.db.add(episode)
        await self.db.commit()
        await self.db.refresh(episode)

        # 5. 缓存失效（发布后旧缓存必须清除，否则小程序看到旧节目）
        # TTLCache 不支持 SCAN，用 delete_pattern 一次性清理列表前缀
        # 修复：key 必须与 get_today_episode 中实际写入的 all_key 一致
        # （原代码 delete("episode:today") 是精确匹配，不会命中 "episode:today:all"）
        await self.cache.delete("episode:today:all")
        await self.cache.delete_pattern("episode:today:ch:*")
        await self.cache.delete_pattern("episode:list:page:*")
        await self.cache.delete_pattern("episode:search:*")

        # T00656：讲书稿模式——标题用书名（而非"日期 · 频道名"），并在**发布成功后**推进取书进度。
        if channel_id:
            await self._advance_book_pool_after_publish(date_part, episode, review)

        return episode.id

    async def _measure_audio_duration(self, audio_url: str | None) -> int | None:
        """探测成品音频实际时长（秒）；不可探测时返回 None，由调用方回退估算值。

        T02028 起这是**兜底路径**：拼接阶段已把实测时长落到 `review.measured_duration_sec`，
        发布优先取该值，只有老 review（列为 NULL）才会走到这里探测。

        只对外链（http/https）探测：COS 未配置时 audio_url 是 `/audio/...` 本地相对路径，
        ffprobe 读不了，回退估算值即可，不该为此阻塞发布。探测是同步子进程，
        ffmpeg_wrapper 内部已用 to_thread 包装。
        """
        if not audio_url or not audio_url.startswith(("http://", "https://")):
            return None
        try:
            from app.workflow.stitch.ffmpeg_wrapper import get_audio_duration_f

            return int(round(await get_audio_duration_f(audio_url)))
        except Exception as e:  # 发布是运营动作，探测失败（网络/超时/文件缺失）不阻塞
            logger.warning(
                "成品时长探测失败，回退稿件估算时长 audio_url=%s err=%s",
                audio_url, str(e)[:200],
            )
            return None

    async def _resolve_publish_channel(self, workflow_id: int | None) -> tuple[int | None, str | None]:
        """读 workflow 获取 channel_id 与频道名（多频道架构）。

        Workflow 主键字段名为 id（comment=workflow_id），不是 workflow_id。
        返回 (channel_id, channel_name)，workflow 不存在/无频道时为 (None, None)。
        """
        if not workflow_id:
            return None, None
        from app.models import Workflow, Channel
        wf_result = await self.db.execute(
            select(Workflow.channel_id).where(Workflow.id == workflow_id)
        )
        channel_id = wf_result.scalar_one_or_none()
        if not channel_id:
            return None, None
        ch_result = await self.db.execute(
            select(Channel.name).where(Channel.id == channel_id)
        )
        return channel_id, ch_result.scalar_one_or_none()

    async def _advance_book_pool_after_publish(self, date_part: str, episode, review) -> None:
        """T00656 讲书稿模式收尾：标题改用书名，并在发布成功后推进取书进度。

        为什么放在这里：publish_episode 是所有发布路径（自动审批/人工审核/内部回调）
        的收敛点，且"发布成功"是唯一确定的成功点——放 crawl 会在失败重跑时丢书。
        进度推进失败仅告警，不影响节目发布结果。
        """
        try:
            from app.services import book_pool_service as book_pool_svc
            pick = await book_pool_svc.pick_next_book(self.db, episode.channel_id, review.episode_date)
            if pick.get("status") == "ok":
                book_title = ((pick.get("item") or {}).get("title") or "").strip()
                if book_title:
                    episode.title = f"{date_part} · 《{book_title}》讲书"[:256]
                    await self.db.commit()
                await book_pool_svc.mark_published(
                    self.db, episode.channel_id, book_title, review.episode_date,
                )
        except Exception as e:  # noqa: BLE001 — 进度推进失败不应影响节目发布
            logger.warning("讲书稿进度推进失败（不影响发布）: {}", e)

    @staticmethod
    def _resolve_audio_base_url() -> str:
        """解析音频/封面静态资源最终生效的对外访问 URL。

        优先级：
        1. tunnel_service.public_url（运行时动态获取的内网穿透地址）
           —— 隧道运行时，外网用户必须通过公网域名访问，否则 audio_url 会指向内网 IP
        2. settings.audio_base_url_resolved（.env 配置或自动检测局域网 IP）
           —— 无隧道时走配置值或局域网 IP

        为什么不直接在 settings.audio_base_url_resolved 里判断：
        get_settings() 用了 @lru_cache，是启动时加载的静态快照；
        而 tunnel 状态是运行时动态变化的（启动/停止），必须在请求时实时查询。
        """
        try:
            from app.services.tunnel_service import get_tunnel_service
            tunnel = get_tunnel_service()
            url = tunnel.public_url
            if url:
                return url.rstrip("/")
        except Exception:
            # tunnel_service 未初始化或导入失败属于降级场景，DEBUG 即可；
            # 必须保留 exc_info=True 便于排障时回溯隧道服务异常根因
            logger.debug("tunnel_service 不可用，回退到静态配置", exc_info=True)
        from app.config import get_settings
        return get_settings().audio_base_url_resolved

    async def _channel_cover_url(self, channel_id: int) -> str | None:
        """频道封面绝对 URL（T00731：预制封面），无封面返回 None。"""
        from app.models import Channel as ChannelModel
        row = await self.db.execute(
            select(ChannelModel.cover_url).where(ChannelModel.id == channel_id)
        )
        curl = row.scalar_one_or_none()
        if not curl:
            return None
        return curl if curl.startswith("http") else self._resolve_audio_base_url() + curl

    async def _channel_icon_url(self, channel_id: int) -> str | None:
        """频道图标绝对 URL（T00730：上传/AI 生成），无图标返回 None。"""
        from app.models import Channel as ChannelModel
        row = await self.db.execute(
            select(ChannelModel.icon_url).where(ChannelModel.id == channel_id)
        )
        iurl = row.scalar_one_or_none()
        if not iurl:
            return None
        return iurl if iurl.startswith("http") else self._resolve_audio_base_url() + iurl

    @staticmethod
    def _channel_art_maps(rows) -> tuple[dict, dict]:
        """把 (id, cover_url, icon_url) 行转为绝对 URL 映射（批量防 N+1）。

        返回 (cover_map, icon_map)，缺省的键不出现，前端按 falsy 回退。
        """
        base = ContentService._resolve_audio_base_url()

        def _abs(p):
            if not p:
                return None
            return p if p.startswith("http") else base + p

        cover_map, icon_map = {}, {}
        for cid, curl, iurl in rows:
            if curl:
                cover_map[cid] = _abs(curl)
            if iurl:
                icon_map[cid] = _abs(iurl)
        return cover_map, icon_map

    @staticmethod
    def _episode_to_dict(episode: Episode) -> dict:
        """统一 Episode 序列化，避免多处重复。

        音频 URL 转换：相对路径 /audio/... 转换为完整 URL 供小程序播放。
        基础 URL 由 _resolve_audio_base_url 解析：
        - 隧道运行时用公网域名（外网用户可访问）
        - 无隧道时用 .env 配置或自动检测的局域网 IP（局域网真机调试）
        """
        base = ContentService._resolve_audio_base_url()

        audio_url = episode.audio_url
        if audio_url and audio_url.startswith('/audio/') and not audio_url.startswith('http'):
            audio_url = base + audio_url
        # Percent-encode Chinese/special chars in URL path for BackgroundAudioManager compatibility
        if audio_url and audio_url.startswith('http'):
            from urllib.parse import urlparse, urlunparse, quote
            parsed = urlparse(audio_url)
            encoded_path = quote(parsed.path, safe='/_:')
            audio_url = urlunparse((parsed.scheme, parsed.netloc, encoded_path, parsed.params, parsed.query, parsed.fragment))

        cover_url = episode.cover_url
        if cover_url and cover_url.startswith('/') and not cover_url.startswith('http'):
            cover_url = base + cover_url

        # Same URL encoding for cover images
        if cover_url and cover_url.startswith('http'):
            from urllib.parse import urlparse, urlunparse, quote
            parsed = urlparse(cover_url)
            encoded_path = quote(parsed.path, safe='/_:')
            cover_url = urlunparse((parsed.scheme, parsed.netloc, encoded_path, parsed.params, parsed.query, parsed.fragment))

        # HLS m3u8 清单 URL 处理：与 audio_url 同样的相对路径转换 + URL 编码
        # 为什么单独处理：HLS 目录位于 /audio/hls/ 子路径下，m3u8 内部引用的 ts 分片
        # 用相对路径，播放器会基于 m3u8 URL 解析。此处仅转换 m3u8 自身 URL。
        # 为空表示该节目未生成 HLS（HLS_ENABLE=false 或旧节目），客户端回退到 audio_url
        hls_url = episode.hls_url
        if hls_url and hls_url.startswith('/audio/') and not hls_url.startswith('http'):
            hls_url = base + hls_url
        if hls_url and hls_url.startswith('http'):
            from urllib.parse import urlparse, urlunparse, quote
            parsed = urlparse(hls_url)
            encoded_path = quote(parsed.path, safe='/_:')
            hls_url = urlunparse((parsed.scheme, parsed.netloc, encoded_path, parsed.params, parsed.query, parsed.fragment))

        # 任务1：把 channel_id 一起序列化，前端在频道列表加载完前可回退到此字段
        return {
            "id": episode.id,
            "date": episode.date.isoformat() if episode.date else None,
            "title": episode.title,
            "duration": episode.duration,
            "audio_url": audio_url,
            # HLS 清单 URL：为空时小程序回退到 audio_url 播放
            "hls_url": hls_url,
            "cover_url": cover_url,
            "categories": episode.categories or [],
            "status": episode.status if episode.status else None,
            "channel_id": episode.channel_id,
            "comment_count": 0,
        }
