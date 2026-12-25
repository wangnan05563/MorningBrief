"""B 端统计路由。"""
from datetime import date

from fastapi import APIRouter, Depends, Query
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.auth import AdminPayload, get_current_admin
from app.core.exceptions import BizError
from app.core.response import success
from app.core.runtime import runtime_fields
from app.database import get_db
from app.services.stats_metrics import (
    CHANNEL_HEALTH_METRICS,
    LLM_METRICS,
    RSS_HEALTH_METRICS,
    meta_for,
)
from app.services.stats_service import StatsService

router = APIRouter(prefix="/admin/api/v1/stats", tags=["B端-统计"])

# range 字符串到天数的映射，前端只允许这三个枚举值
RANGE_MAP = {"7d": 7, "30d": 30, "90d": 90}


@router.get("/overview")
async def get_overview(
    target_date: date = Query(..., description="日期，格式 YYYY-MM-DD", alias="date"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    svc = StatsService(db)
    data = await svc.get_overview(target_date=target_date)
    return success(data=data)


@router.get("/trend")
async def get_trend(
    metric: str = Query(..., description="指标：dau/play_count/completion_rate/avg_listen_duration"),
    range_str: str = Query("7d", alias="range", description="区间：7d/30d/90d"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    # range 在路由层解析为天数，service 只接收 int
    range_days = RANGE_MAP.get(range_str)
    if range_days is None:
        raise BizError(code=400, message=f"不支持的 range: {range_str}")
    svc = StatsService(db)
    data = await svc.get_trend(metric=metric, range_days=range_days)
    return success(data=data)


@router.get("/channel-health")
async def get_channel_health(
    range_days: int = Query(7, ge=1, le=30, description="回溯天数，默认 7 天（与 FALLBACK_DAYS 对齐）"),
    db: AsyncSession = Depends(get_db),
    admin: AdminPayload = Depends(get_current_admin),
):
    """频道素材健康度仪表盘。

    用于运维发现长期无新素材的频道、RSS 源衰退、关键词命中率异常等问题。
    返回每个频道近 N 天入库趋势 + 当日 pending 数 + 健康状态（healthy/warning/critical）。
    """
    svc = StatsService(db)
    data = await svc.get_channel_health(range_days=range_days)
    # INT-UX-03 / T02526：折线卡片不画坐标轴，「条」这个单位字也必须由接口下发
    return success(data={**data, "meta": meta_for(*CHANNEL_HEALTH_METRICS)})


@router.get("/rss-health")
async def get_rss_health(
    refresh: bool = Query(False, description="true 时立即触发一次巡检（耗时约 5-15s）"),
    admin: AdminPayload = Depends(get_current_admin),
):
    """RSS 源可达性健康度。

    默认返回最近一次巡检结果（不触发新巡检，响应快）。
    refresh=true 时立即触发一次巡检，适合运维手动验证源状态。
    巡检任务每 2 小时自动执行一次，连续失败 3 次的源会自动 WARNING 日志。

    T02508（FR-UX-503）：`consecutive_failures` 保存在进程内字典，重启即清零，
    因此回传 `started_at` / `pid` 标明累计口径，前端才能写出「累计自 x，重启清零」。
    """
    from app.services.rss_source_service import check_all_sources, get_source_status
    if refresh:
        data = await check_all_sources(persist=True)
    else:
        data = get_source_status()
    # INT-UX-03 / T02526：表格里带单位的列（延迟、连续失败）由这里下发单位，
    # 表头不再写死「 ms」——页面自己标单位时，后端改口径（比如换算成秒）没人发现。
    return success(data={**data, **runtime_fields(), "meta": meta_for(*RSS_HEALTH_METRICS)})


@router.get("/llm-metrics")
async def get_llm_metrics(
    admin: AdminPayload = Depends(get_current_admin),
):
    """LLM 字数硬约束重试命中率指标。

    返回自进程启动以来累计的计数与派生率：
    - total_calls: _rewrite_one 总调用次数（基线）
    - triggered: 触发硬约束重试的次数（首次生成字数 <70% 目标）
    - improved: 重试后字数有改善的次数
    - not_improved: 重试未改善（含异常失败）的次数
    - trigger_rate: 触发率 = triggered / total_calls × 100
    - improve_rate: 改善率 = improved / triggered × 100
    - not_improve_rate: 未改善率 = not_improved / triggered × 100

    用于运维评估 P2-2 改进效果：触发率高说明 LLM 字数缩水严重需优化 prompt；
    改善率低说明硬约束后缀效果不佳需更换策略。

    T02508（FR-UX-503）：全部计数都是进程内累计（重启清零），不是按日统计，
    因此额外回传 `started_at` / `pid` 作为累计起点，页面必须把它显示出来，
    否则运维会把"攒了半个月的触发率"读成"今天的触发率"。
    """
    from app.workflow.llm.rewriter import get_word_count_retry_stats
    data = get_word_count_retry_stats()
    # INT-UX-03 / T02526：三条率是「已经乘过 100 的百分数」，与 overview 的
    # completion_rate（0~1 比值）同名不同量级。单位必须随数据下发并标清 unit，
    # 否则页面各自写死 "%"，谁把它们接到同一个格式化器上就把 47% 显示成 4700%。
    return success(data={**data, **runtime_fields(), "meta": meta_for(*LLM_METRICS)})
