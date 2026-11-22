/**
 * Mock 数据集中管理
 *
 * 所有响应均遵循后端统一格式：{ code, message, data }
 * code === 0 表示业务成功，axios 拦截器会解包返回 data
 */

// 统计指标单位元数据夹具：由后端 stats_metrics.py 生成，见 helpers/statsMeta.js
import { statsMetricMeta } from './statsMeta'

// ============== 当月日期：日历/排期 mock 需覆盖当前渲染月份，否则每月失效（T00811 建议2） ==============
const _now = new Date()
const _y = _now.getFullYear()
const _m = String(_now.getMonth() + 1).padStart(2, '0')
const _last = String(new Date(_y, _now.getMonth() + 1, 0).getDate()).padStart(2, '0')
const monthStart = `${_y}-${_m}-01`
const monthEnd = `${_y}-${_m}-${_last}`

// ============== 登录相关 ==============
export const loginSuccessResponse = {
  code: 0,
  message: 'success',
  data: {
    token: 'test-token-admin',
    username: 'admin',
    role: 'admin',
  },
}

// operator 角色用于工作流权限测试
export const loginOperatorResponse = {
  code: 0,
  message: 'success',
  data: {
    token: 'test-token-operator',
    username: 'operator01',
    role: 'operator',
  },
}

// 业务错误：用户名或密码错误（HTTP 200，code !== 0）
export const loginFailResponse = {
  code: 1001,
  message: '用户名或密码错误',
  data: null,
}

export const logoutResponse = { code: 0, message: 'success', data: null }

// ============== 审核相关 ==============
export const reviewListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    list: [
      {
        id: 1,
        episode_date: '2026-07-08',
        workflow_id: 'wf-001',
        status: 'pending',
        created_at: '2026-07-08T05:00:00',
      },
      {
        id: 2,
        episode_date: '2026-07-07',
        workflow_id: 'wf-002',
        status: 'pending',
        created_at: '2026-07-07T05:00:00',
      },
    ],
  },
}

export const reviewApprovedListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 1,
    list: [
      {
        id: 3,
        episode_date: '2026-07-06',
        workflow_id: 'wf-003',
        status: 'approved',
        created_at: '2026-07-06T05:00:00',
      },
    ],
  },
}

export const reviewRejectedListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 1,
    list: [
      {
        id: 4,
        episode_date: '2026-07-05',
        workflow_id: 'wf-004',
        status: 'rejected',
        created_at: '2026-07-05T05:00:00',
      },
    ],
  },
}

// 第 4 态 replaced 的列表数据：后端 replace 动作产出，前端必须有可见去向（T02501）
export const reviewReplacedListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 1,
    list: [
      {
        id: 5,
        episode_date: '2026-07-04',
        workflow_id: 'wf-005',
        status: 'replaced',
        created_at: '2026-07-04T05:00:00',
      },
    ],
  },
}

export const reviewReplacedDetailResponse = {
  code: 0,
  message: 'success',
  data: {
    id: 5,
    episode_date: '2026-07-04',
    workflow_id: 'wf-005',
    status: 'replaced',
    audio_url: 'https://example.com/audio/005.mp3',
    reason: '第 2 条新闻来源有误，已替换段落',
    script: {
      full_text: '<p>替换后的稿件内容。</p>',
      referenced_materials: ['https://source1.com'],
      segments: [{ seq: 1, title: '头条新闻' }],
    },
  },
}

export const reviewDetailResponse = {
  code: 0,
  message: 'success',
  data: {
    id: 1,
    episode_date: '2026-07-08',
    workflow_id: 'wf-001',
    status: 'pending',
    audio_url: 'https://example.com/audio/001.mp3',
    script: {
      full_text: '<p>这是第一条稿件内容。</p><p>这是第二条稿件内容。</p>',
      referenced_materials: ['https://source1.com', 'https://source2.com'],
      segments: [
        { seq: 1, title: '头条新闻' },
        { seq: 2, title: '科技快讯' },
      ],
    },
  },
}

export const reviewActionSuccessResponse = {
  code: 0,
  message: 'success',
  data: null,
}

// 批量审核成功响应：2 条成功、0 跳过、0 失败
export const reviewBatchActionSuccessResponse = {
  code: 0,
  message: 'success',
  data: {
    succeeded: [
      { id: 1, workflow_id: 'wf-001', need_publish: true },
      { id: 2, workflow_id: 'wf-002', need_publish: true },
    ],
    failed: [],
    skipped: [],
    published: [
      { id: 1, episode_id: 101 },
      { id: 2, episode_id: 102 },
    ],
    publish_failed: [],
    total: 2,
  },
}

// ============== 广告相关 ==============
export const adMaterialsListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    list: [
      {
        id: 1,
        name: '品牌广告A',
        description: '品牌宣传音频',
        duration: 15,
        file_url: 'https://example.com/ads/a.mp3',
        is_default: true,
      },
      {
        id: 2,
        name: '促销广告B',
        description: '促销活动音频',
        duration: 30,
        file_url: 'https://example.com/ads/b.mp3',
        is_default: false,
      },
    ],
  },
}

export const adMaterialCreateSuccessResponse = {
  code: 0,
  message: 'success',
  data: { id: 3 },
}

export const adPlacementsListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    list: [
      {
        id: 1,
        material_id: 1,
        material_name: '品牌广告A',
        position: 'head',
        start_date: '2026-07-01',
        end_date: '2026-07-31',
        enabled: 1,
        // T02602：开关开着但区间已结束——状态必须如实显示「已过期」
        status: 'expired',
      },
      {
        id: 2,
        material_id: 2,
        material_name: '促销广告B',
        position: 'mid',
        start_date: '2026-07-05',
        end_date: '2026-07-10',
        enabled: 0,
        status: 'disabled',
      },
    ],
  },
}

export const adPlacementCreateSuccessResponse = {
  code: 0,
  message: 'success',
  data: { id: 3 },
}

export const adScheduleResponse = {
  code: 0,
  message: 'success',
  data: {
    placements: [
      {
        material_name: '品牌广告A',
        position: 'head',
        start_date: monthStart,
        end_date: monthEnd,
        enabled: 1,
        status: 'active',
      },
      {
        material_name: '促销广告B',
        position: 'mid',
        start_date: `${_y}-${_m}-05`,
        end_date: `${_y}-${_m}-10`,
        enabled: 0,
        status: 'disabled',
      },
    ],
  },
}

// ============== 统计相关 ==============
// avg_listen_duration 是「秒」（PlayLog.duration 存秒，stats_service.py:42），
// 展示端按 meta 换算成分钟：512 秒 → 8.5 分钟。
// 此前这里写成 8.5 并让 stats.spec.js 断言原样显示，等于把「标签分钟、值秒」
// 的真 bug 固化成夹具契约，CI 从此看不见它（FR-UX-501 / T02506）。
export const statsOverviewResponse = {
  code: 0,
  message: 'success',
  data: {
    dau: 12345,
    play_count: 67890,
    completion_rate: 0.65,
    avg_listen_duration: 512,
    ad_impression: 5432,
    meta: statsMetricMeta,
  },
}

export const statsTrendResponse = {
  code: 0,
  message: 'success',
  data: {
    dates: ['2026-07-01', '2026-07-02', '2026-07-03'],
    values: [1000, 1200, 1500],
    metric: 'dau',
    meta: { dau: statsMetricMeta.dau },
  },
}

// T02507（FR-UX-502）：完播率趋势夹具。
// values 是后端真实口径——0~1 的 ratio（stats_service.py 用 func.avg(PlayLog.completed)），
// 峰值 0.65 与上面概览卡片的 completion_rate: 0.65 是同一个数，
// 用例据此断言「卡片 65.0% == 趋势峰值 65.0%」。
// 若这里被改成 65（已经是百分数），换算后会显示 6500%，刻度回归会被抓到。
export const statsTrendCompletionResponse = {
  code: 0,
  message: 'success',
  data: {
    dates: ['2026-07-01', '2026-07-02', '2026-07-03'],
    values: [0.5, 0.65, 0.42],
    metric: 'completion_rate',
    meta: { completion_rate: statsMetricMeta.completion_rate },
  },
}

// 频道素材健康度：3 个频道覆盖 healthy/warning/critical 三种状态
export const channelHealthResponse = {
  code: 0,
  message: 'success',
  data: {
    channels: [
      {
        channel_id: 1,
        name: '科技前沿',
        description: '科技资讯',
        is_active: true,
        rss_source_count: 5,
        keyword_count: 12,
        today_pending: 8,
        range_total: 35,
        daily_trend: [
          { date: '2026-07-15', count: 5 },
          { date: '2026-07-16', count: 6 },
          { date: '2026-07-17', count: 4 },
          { date: '2026-07-18', count: 7 },
          { date: '2026-07-19', count: 5 },
          { date: '2026-07-20', count: 4 },
          { date: '2026-07-21', count: 4 },
        ],
        health_status: 'healthy',
      },
      {
        channel_id: 2,
        name: '财经观察',
        description: '财经动态',
        is_active: true,
        rss_source_count: 3,
        keyword_count: 10,
        today_pending: 2,
        range_total: 18,
        daily_trend: [
          { date: '2026-07-15', count: 0 },
          { date: '2026-07-16', count: 8 },
          { date: '2026-07-17', count: 0 },
          { date: '2026-07-18', count: 0 },
          { date: '2026-07-19', count: 10 },
          { date: '2026-07-20', count: 0 },
          { date: '2026-07-21', count: 0 },
        ],
        health_status: 'warning',
      },
      {
        channel_id: 3,
        name: '主机游戏',
        description: '主机游戏资讯',
        is_active: true,
        rss_source_count: 4,
        keyword_count: 15,
        today_pending: 0,
        range_total: 0,
        daily_trend: [
          { date: '2026-07-15', count: 0 },
          { date: '2026-07-16', count: 0 },
          { date: '2026-07-17', count: 0 },
          { date: '2026-07-18', count: 0 },
          { date: '2026-07-19', count: 0 },
          { date: '2026-07-20', count: 0 },
          { date: '2026-07-21', count: 0 },
        ],
        health_status: 'critical',
      },
    ],
    summary: { healthy: 1, warning: 1, critical: 1, total: 3 },
  },
}

// RSS 源可达性：覆盖 ok/fail/unknown 三种状态
export const rssHealthResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 3,
    ok: 1,
    fail: 1,
    unknown: 1,
    checked_at: '2026-07-21T05:00:00+00:00',
    // T02508（FR-UX-503）：巡检状态存在进程内存里，接口回传累计口径字段
    started_at: '2026-07-18T09:30:00',
    pid: 4321,
    meta: {
      latency_ms: statsMetricMeta.latency_ms,
      consecutive_failures: statsMetricMeta.consecutive_failures,
    },
    sources: [
      {
        name: '人民网-国内',
        url: 'http://www.people.com.cn/rss/politics.xml',
        category_hint: '时政',
        status: 'ok',
        latency_ms: 320,
        consecutive_failures: 0,
        last_check: '2026-07-21T05:00:00+00:00',
        last_error: null,
      },
      {
        name: 'rsshub 失效源',
        url: 'https://rsshub.app/failed',
        category_hint: '科技',
        status: 'fail',
        latency_ms: 8000,
        consecutive_failures: 3,
        last_check: '2026-07-21T05:00:00+00:00',
        last_error: 'ConnectError: DNS resolution failed',
        suggestion: 'rsshub.app 公共实例在大陆被 DNS 污染，建议改用原生 RSS 或自建 RSSHub',
      },
      {
        name: '未巡检源',
        url: 'http://example.com/rss',
        category_hint: '科技',
        status: 'unknown',
        latency_ms: 0,
        consecutive_failures: 0,
        last_check: null,
        last_error: null,
      },
    ],
  },
}

// LLM 字数硬约束重试命中率：覆盖触发率/改善率/未改善率三种典型场景数据
// mock 值典型场景：100 次调用 → 30 次触发 → 20 次改善 + 10 次未改善
export const llmMetricsResponse = {
  code: 0,
  message: 'success',
  data: {
    total_calls: 100,
    triggered: 30,
    improved: 20,
    not_improved: 10,
    trigger_rate: 30.0,
    improve_rate: 66.67,
    not_improve_rate: 33.33,
    // T02508（FR-UX-503）：以上计数全部是进程内累计，接口用 started_at / pid 标注起点
    started_at: '2026-07-18T09:30:00',
    pid: 4321,
    // INT-UX-03 / T02526：率与计数的单位随接口下发，与后端 meta_for 同一份真源
    meta: {
      trigger_rate: statsMetricMeta.trigger_rate,
      improve_rate: statsMetricMeta.improve_rate,
      not_improve_rate: statsMetricMeta.not_improve_rate,
      total_calls: statsMetricMeta.total_calls,
      triggered: statsMetricMeta.triggered,
      improved: statsMetricMeta.improved,
      not_improved: statsMetricMeta.not_improved,
    },
  },
}

// 老版本后端：没有口径字段，页面必须退化为「后端未返回累计起点时间」而不是编一个日期
export const llmMetricsLegacyResponse = {
  code: 0,
  message: 'success',
  data: {
    total_calls: 100,
    triggered: 30,
    improved: 20,
    not_improved: 10,
    trigger_rate: 30.0,
    improve_rate: 66.67,
    not_improve_rate: 33.33,
  },
}

// ============== 工作流相关 ==============
export const workflowListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    list: [
      {
        id: 'wf-001',
        episode_date: '2026-07-08',
        source: 'cron',
        status: 'success',
        started_at: '2026-07-08T05:00:00',
        finished_at: '2026-07-08T05:30:00',
      },
      {
        id: 'wf-002',
        episode_date: '2026-07-07',
        source: 'manual',
        status: 'running',
        started_at: '2026-07-07T05:00:00',
        finished_at: null,
      },
    ],
  },
}

export const workflowTriggerResponse = {
  code: 0,
  message: 'success',
  data: { workflow_id: 'wf-003' },
}

export const workflowDetailResponse = {
  code: 0,
  message: 'success',
  data: {
    workflow_id: 'wf-001',
    episode_date: '2026-07-08',
    source: 'cron',
    status: 'success',
    started_at: '2026-07-08T05:00:00',
    finished_at: '2026-07-08T05:30:00',
    error: null,
    steps: [
      { name: 'crawl', status: 'success', started_at: '2026-07-08T05:00:00', finished_at: '2026-07-08T05:10:00', retry_count: 0, error: null },
      { name: 'rewrite', status: 'success', started_at: '2026-07-08T05:10:00', finished_at: '2026-07-08T05:20:00', retry_count: 0, error: null },
      { name: 'tts', status: 'success', started_at: '2026-07-08T05:20:00', finished_at: '2026-07-08T05:25:00', retry_count: 0, error: null },
      { name: 'stitch', status: 'success', started_at: '2026-07-08T05:25:00', finished_at: '2026-07-08T05:28:00', retry_count: 0, error: null },
      { name: 'review', status: 'success', started_at: '2026-07-08T05:28:00', finished_at: '2026-07-08T05:30:00', retry_count: 0, error: null },
    ],
  },
}

export const workflowRetryResponse = {
  code: 0,
  message: 'success',
  data: { new_workflow_id: 'wf-004' },
}

// 素材列表：按 workflow_id 过滤，覆盖工作流详情页「爬虫采集·素材」面板
export const materialsListResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    list: [
      {
        id: 1,
        source: '人民网',
        title: '测试素材一：AI 芯片突破',
        summary: '摘要内容一',
        category: '科技',
        status: 'selected',
        crawled_at: '2026-07-08T05:05:00',
        url: 'https://example.com/1',
      },
      {
        id: 2,
        source: '新华网',
        title: '测试素材二：新能源政策',
        summary: '摘要内容二',
        category: '财经',
        status: 'selected',
        crawled_at: '2026-07-08T05:06:00',
        url: 'https://example.com/2',
      },
    ],
  },
}

// 工作流音频列表：模拟【打包态/COS 模式】——本地 audio_cache 为空，
// TTS 片段与成品仅存于云端（remote: true）。验证 list_audio 回退到 DB 持久化
// 的 audio_url 后，详情页「语音合成·TTS 片段」「音频拼接·成品」面板仍能展示。
export const workflowAudioResponse = {
  code: 0,
  message: 'success',
  data: {
    tts_dir: [
      {
        name: 'seg_1.mp3',
        // 远端对象未知真实字节数，后端置 0（前端展示"大小未知"）
        size_bytes: 0,
        url: 'https://morbucket.cos.ap-beijing.myqcloud.com/tts/wf-001/1_abc.mp3',
        remote: true,
      },
      {
        name: 'seg_2.mp3',
        size_bytes: 0,
        url: 'https://morbucket.cos.ap-beijing.myqcloud.com/tts/wf-001/2_def.mp3',
        remote: true,
      },
    ],
    episode_file: {
      // 远端模式无本地路径，后端返回可读文案而非 null
      path: '云端(COS)',
      exists: true,
      remote: true,
      url: 'https://morbucket.cos.ap-beijing.myqcloud.com/episodes/20260708/tech_wf-001.mp3',
    },
  },
}

// 批量删除成功响应：返回被删除的 workflow_id 列表
export const workflowBatchDeleteResponse = {
  code: 0,
  message: 'success',
  data: { deleted: ['wf-001', 'wf-002'] },
}

// 多选删除测试专用列表：3 条 success 状态工作流均可删除
// 与 workflowListResponse 区分，避免影响其他测试用例
export const workflowListMultiSelectResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 3,
    list: [
      {
        id: 'wf-001',
        episode_date: '2026-07-08',
        source: 'cron',
        status: 'success',
        started_at: '2026-07-08T05:00:00',
        finished_at: '2026-07-08T05:30:00',
      },
      {
        id: 'wf-002',
        episode_date: '2026-07-07',
        source: 'manual',
        status: 'success',
        started_at: '2026-07-07T05:00:00',
        finished_at: '2026-07-07T05:30:00',
      },
      {
        id: 'wf-003',
        episode_date: '2026-07-06',
        source: 'cron',
        status: 'failed',
        started_at: '2026-07-06T05:00:00',
        finished_at: '2026-07-06T05:10:00',
      },
    ],
  },
}

// ============== 队列管理相关 ==============
// 后端响应字段为 execution_mode / max_concurrent（SRS 5.1 API 规范）
export const queueConfigResponse = {
  code: 0,
  message: 'success',
  data: {
    execution_mode: 'serial',
    max_concurrent: 1,
  },
}

export const queueStatsResponse = {
  code: 0,
  message: 'success',
  data: {
    queued: 3,
    running: 1,
    success: 10,
    failed: 2,
    cancelled: 1,
  },
}

// 任务列表：后端返回 items 字段（SRS 5.1），含 channel_name（joinedload）
export const queueTasksResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 2,
    items: [
      {
        id: 'wf-20260708-0001',
        episode_date: '2026-07-08',
        source: 'cron',
        status: 'queued',
        channel_id: 1,
        channel_name: '科技频道',
        priority: 8,
        started_at: '2026-07-08T05:00:00',
        finished_at: null,
        error: null,
      },
      {
        id: 'wf-20260708-0002',
        episode_date: '2026-07-08',
        source: 'manual',
        status: 'failed',
        channel_id: 2,
        channel_name: '财经频道',
        priority: 5,
        started_at: '2026-07-08T06:00:00',
        finished_at: '2026-07-08T06:10:00',
        error: 'TTS 合成失败',
      },
    ],
  },
}

export const queueActionSuccessResponse = {
  code: 0,
  message: 'success',
  data: null,
}

// ============== 频道管理相关 ==============
export const channelsListResponse = {
  code: 0,
  message: 'success',
  data: [
    {
      id: 1,
      name: '科技频道',
      description: '科技资讯',
      is_active: 1,
      created_at: '2026-07-01T10:00:00',
    },
    {
      id: 2,
      name: '财经频道',
      description: '财经动态',
      is_active: 1,
      created_at: '2026-07-02T10:00:00',
    },
  ],
}

export const channelCreateSuccessResponse = {
  code: 0,
  message: 'success',
  data: { id: 3 },
}

/**
 * 注入登录态到 localStorage
 * 用于跳过登录页直接进入受保护路由，简化非登录场景的测试
 */
/**
 * 测试登录态：NFR-M103 之后服务端会话是 HttpOnly Cookie。只写 localStorage 时前端路由能进页面，
 * 但任何没被 route mock 住的请求都会 401，随后被拦截器踢回 /login 或 /m/login——表现为
 * 「页面刚加载就跳登录」。这里对 admin 走一次真实登录拿 cookie；operator 仍用测试 token
 * （现有 RBAC 用例都自带 route mock，不依赖服务端会话）。
 */
let adminTokenPromise
async function getAdminToken(page) {
  adminTokenPromise ||= page.context().request
    .post('http://localhost:5181/news/admin/api/v1/auth/login', {
      data: { username: 'admin', password: 'admin123' },
    })
    .then(async (response) => {
      if (!response.ok()) throw new Error(`测试登录失败：HTTP ${response.status()}`)
      const body = await response.json()
      const token = body?.data?.token
      if (!token) throw new Error('测试登录失败：响应里没有 token')
      return token
    })
    // Playwright 的 webServer 只起 Vite，CI/纯 mock 环境可能没有本地后端。
    // 这时退回旧测试 token，至少不让所有用例卡在测试夹具的登录请求上；
    // 真正依赖真实接口的用例仍会在后续请求里如实失败。
    .catch((error) => {
      console.warn(`[e2e] admin 真实登录不可用，回退测试 token：${error.message}`)
      return 'test-token-admin'
    })
  return adminTokenPromise
}

export async function setLoginState(page, role = 'admin') {
  const username = role === 'admin' ? 'admin' : 'operator01'
  const token = role === 'admin' ? await getAdminToken(page) : 'test-token-operator'
  await page.addInitScript(([role, token, username]) => {
    localStorage.setItem('admin_token', token)
    localStorage.setItem('admin_username', username)
    localStorage.setItem('admin_role', role)
  }, [role, token, username])
  // context.request 与 browser context 共用 cookie jar；登录响应里的 HttpOnly admin_token
  // 已自动落到上下文，页面后续请求会带上。这里再显式补一次，避免 request 上下文差异。
  await page.context().addCookies([{
    name: 'admin_token',
    value: token,
    domain: 'localhost',
    path: '/',
    httpOnly: true,
    sameSite: 'Lax',
  }])
}

/**
 * 手机视口常量（T02511 / FR-UX-602 引入的用例口径）
 *
 * 移动端外壳（`/m` 与 `/m/…`）与 PC 外壳按**视口**分流：宽度 > 768 时打开 `/m/…`
 * 会被跨端策略换到对面同名页（移动端适配需求 IDD-M104「>768 引导回 PC」）。
 * 所以凡是断言移动端页面内容的用例，必须先把视口设成手机宽度——否则跑到的是
 * 重定向之后的 PC 页，断言会以「元素不存在」的形式失败，看起来像移动端坏了。
 */
export const MOBILE_VIEWPORT = { width: 375, height: 667 }

/** 在 `goto` 之前调用，把视口设成手机宽度 */
export async function useMobileViewport(page) {
  await page.setViewportSize(MOBILE_VIEWPORT)
}
