<template>
  <div data-guide="channel-health-page" class="page-container channel-health-page">
    <!-- 顶部操作区：回溯天数切换（T00811：移除与导航栏重复的页面标题） -->
    <div class="top-bar">
      <div class="range-controls">
        <el-radio-group v-model="rangeDays" aria-label="统计区间" @change="loadData">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="14">近 14 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
        <!-- 刷新期间保留旧卡片与汇总，用显式状态说明「数字还是上一次的」 -->
        <span v-if="loading" class="loading-note" role="status">
          <el-icon class="is-loading"><Loading /></el-icon>
          更新中…
        </span>
      </div>
      <!-- T02508（FR-UX-503）：写明"近 N 天"到底是哪几天，区间直接读后端下发的日期 -->
      <span v-if="trendWindow" class="window-note" aria-live="polite">统计区间 {{ trendWindow }}</span>
    </div>

    <!-- T02626：失败时页内说明 + 重试；已有旧数据时注明是上次成功的数据 -->
    <ListLoadError
      v-if="healthLoadError"
      :message="healthLoadMessage"
      :stale="channels.length > 0"
      :retrying="healthLoadRetrying"
      @retry="healthLoadRetry"
    />

    <!-- 汇总卡片：healthy / warning / critical / total。失败且无旧数据时不渲染一排 0 -->
    <el-row
      v-if="!healthLoadError || channels.length > 0"
      :gutter="16"
      class="summary-row"
      :aria-busy="loading"
    >
      <el-col v-for="s in summaryCards" :key="s.key" :xs="12" :sm="6">
        <el-card shadow="hover">
          <div class="summary-card" :class="s.cls">
            <div class="summary-label">{{ s.label }}</div>
            <div class="summary-value">{{ s.value }}</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 频道卡片网格：每卡片含基础信息 + mini 折线图。
         切换区间时不再用 v-if 把旧卡片整块撤掉，否则页面会从 1400+px 瞬间塌成 200px。 -->
    <div
      class="channel-grid"
      :class="{ 'is-refreshing': loading && channels.length > 0 }"
      :aria-busy="loading"
    >
      <div v-if="loading && channels.length === 0" class="channel-initial-loading" role="status">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>正在加载频道健康度…</span>
      </div>

      <!-- T02626：失败态不出「暂无频道数据」 -->
      <el-empty v-if="!loading && !healthLoadError && channels.length === 0" data-guide="channel-health-empty" description="暂无频道数据" />

      <el-row
        v-if="channels.length > 0"
        data-guide="channel-health-cards"
        :gutter="16"
      >
        <el-col
          v-for="ch in sortedChannels"
          :key="ch.channel_id"
          :xs="24"
          :sm="channelSpanSm"
          :md="channelSpanMd"
          :lg="channelSpanLg"
        >
          <el-card shadow="hover" class="channel-card">
            <!-- 卡片头：频道名 + 健康徽章 -->
            <div class="card-header">
              <div class="channel-name">
                <span class="name-text" :title="ch.name">{{ ch.name }}</span>
                <el-tag v-if="!ch.is_active" size="small" type="info">未激活</el-tag>
              </div>
              <el-tag :type="statusTagType(ch.health_status)" size="small" effect="light">
                {{ statusLabel(ch.health_status) }}
              </el-tag>
            </div>

            <!-- 关键指标四宫格 -->
            <div class="metric-grid">
              <div class="metric-item">
                <div class="metric-label">今日待改写</div>
                <div class="metric-value">{{ ch.today_pending }}</div>
              </div>
              <div class="metric-item">
                <div class="metric-label">区间入库</div>
                <div class="metric-value">{{ ch.range_total }}</div>
              </div>
              <!-- D46：这个数字只数本频道配置里的源（channel.rss_sources），
                   与「RSS 源状态」页的全局清单（rss.yaml）不是同一份口径。
                   标签写清归属，tooltip 指出去哪儿看全局可达性 -->
              <div class="metric-item">
                <el-tooltip
                  content="本频道配置的 RSS 源条数（channel.rss_sources）；全局源清单与可达性请看「数据分析 → RSS 源状态」"
                  placement="top"
                >
                  <div
                    class="metric-label metric-label--hint"
                    tabindex="0"
                    aria-label="本频道已配源：本频道配置的 RSS 源条数；全局源清单与可达性请看数据分析中的 RSS 源状态"
                  >
                    本频道已配源（个）
                  </div>
                </el-tooltip>
                <div class="metric-value">{{ ch.rss_source_count }}</div>
              </div>
              <div class="metric-item">
                <div class="metric-label">关键词</div>
                <div class="metric-value">{{ ch.keyword_count }}</div>
              </div>
            </div>

            <!-- mini 折线图：近 N 天每日入库数 -->
            <div class="trend-area">
              <!-- T02508（FR-UX-503）：卡片里的折线是缩略图，刻意不画坐标轴。
                   既然不给刻度，就必须写明"仅趋势"并让悬停能读到准确条数，
                   否则"那条线翘起来了"会被读成有量，实际可能只是 0→1 条 -->
              <div class="trend-title" data-guide="channel-health-trend-caption">
                <span>每日入库趋势</span>
                <!-- D45：卡片间同标尺后，峰值数字让「看着高=真的多」可被核对 -->
                <span class="trend-scope">
                  峰值 {{ peakOf(ch) }} {{ countUnit }} · 各卡同标尺（上限 {{ sharedTrendMax }} {{ countUnit }}）
                </span>
              </div>
              <div
                class="trend-canvas"
                :role="ch.daily_trend?.length ? 'img' : undefined"
                :aria-label="trendAriaLabel(ch)"
              >
                <Line
                  v-if="ch.daily_trend && ch.daily_trend.length > 0"
                  :data="buildTrendData(ch.daily_trend, ch.health_status)"
                  :options="trendOptions"
                />
                <el-empty v-else :image-size="40" description="无数据" />
              </div>
            </div>
          </el-card>
        </el-col>
      </el-row>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { Loading } from '@element-plus/icons-vue'
import { Line } from 'vue-chartjs'
// 按需注册 Chart.js 组件，避免一次性引入全量包
import {
  Chart as ChartJS,
  CategoryScale,
  LinearScale,
  PointElement,
  LineElement,
  Filler,
  Tooltip,
} from 'chart.js'
import { getChannelHealth } from '../../api/stats'
import ListLoadError from '../../components/ListLoadError.vue'
import { useLoadState } from '../../composables/useLoadState'

ChartJS.register(CategoryScale, LinearScale, PointElement, LineElement, Filler, Tooltip)

const rangeDays = ref(7)
const summary = ref({ healthy: 0, warning: 0, critical: 0, total: 0 })
const channels = ref([])
// INT-UX-03 / T02526：折线没有坐标轴，单位字「条」由接口 meta 下发，页面不再自己写
const meta = ref({})
// T02626（FR-UX-302）：三态收敛到 useLoadState。失败时保留上次成功的频道与汇总，
// 空态只在 ready 且确为空时出现——不再把接口挂了说成「暂无频道数据」。
// 切换区间时中止上一条请求：旧请求若失败，不应在成功的新页面外再弹一条错误 toast。
// silent: true 由页内 ListLoadError 统一收口；若按区间并发，旧响应由 useLoadState 的序号门控丢弃。
let healthAbortController = null
const healthLoad = useLoadState(
  async () => {
    healthAbortController?.abort()
    const controller = new AbortController()
    healthAbortController = controller
    const data = await getChannelHealth(rangeDays.value, {
      signal: controller.signal,
      silent: true,
    })
    channels.value = data.channels || []
    summary.value = data.summary || { healthy: 0, warning: 0, critical: 0, total: 0 }
    meta.value = data.meta || {}
    return data
  },
  { failMessage: '频道健康度加载失败' },
)
// ⚠ useLoadState 返回的是普通对象，属性本身是 ref。模板里直接写 `healthLoad.isError`
// 拿到的是那个 ref 对象（恒真 → 错误横幅常驻、空态永不出现）；必须解构到顶层再给模板用。
const {
  isError: healthLoadError,
  errorMessage: healthLoadMessage,
  retrying: healthLoadRetrying,
  retry: healthLoadRetry,
} = healthLoad
const loading = healthLoad.isLoading
const countUnit = computed(() => meta.value.count?.display?.unit || '条')

// 首屏还没拿到任何频道时，汇总卡不能先摆一排 0 假装「真的是 0」；
// 已有一轮数据后再切区间，则保留旧值并靠顶部「更新中…」说明口径。
const initialLoading = computed(() => loading.value && channels.value.length === 0)

// 汇总卡片配置：cls 用于按状态染色，便于一眼识别整体健康度
const summaryCards = computed(() => [
  { key: 'healthy', label: '健康', value: initialLoading.value ? '—' : summary.value.healthy, cls: 'is-healthy' },
  { key: 'warning', label: '警告', value: initialLoading.value ? '—' : summary.value.warning, cls: 'is-warning' },
  { key: 'critical', label: '严重', value: initialLoading.value ? '—' : summary.value.critical, cls: 'is-critical' },
  { key: 'total', label: '频道总数', value: initialLoading.value ? '—' : summary.value.total, cls: 'is-total' },
])

// 异常频道优先：后端按 Channel.id 返回，若不在前端重排，5 个「严重」会被夹在
// 9 个「警告」中间，首屏只能看到 1 个严重频道。同状态内按区间入库量降序。
const statusRank = { critical: 0, warning: 1, healthy: 2 }
const sortedChannels = computed(() =>
  [...(channels.value || [])].sort((a, b) => {
    const rankDiff = (statusRank[a.health_status] ?? 3) - (statusRank[b.health_status] ?? 3)
    if (rankDiff !== 0) return rankDiff
    const totalDiff = Number(b.range_total || 0) - Number(a.range_total || 0)
    return totalDiff !== 0 ? totalDiff : a.channel_id - b.channel_id
  }),
)

// 频道很少（1~3 个）时让卡片铺满整行；≥4 个维持桌面 4 列 / 中等屏 3 列。
// 原实现固定 lg=6，新装只有 1 个频道时卡片只占 1/4 宽，右侧空 3/4。
function spanForCount(count, desktopSpan) {
  if (count === 1) return 24
  if (count === 2) return 12
  if (count === 3) return 8
  return desktopSpan
}
const channelSpanLg = computed(() => spanForCount(channels.value.length, 6))
const channelSpanMd = computed(() => spanForCount(channels.value.length, 8))
const channelSpanSm = computed(() => (channels.value.length === 1 ? 24 : 12))

// 统计区间：从后端下发的 daily_trend 取真实日期窗口，不在本地按"今天"倒推——
// 客户端日期与服务端聚合锚点不一致时，这里宁可显示数据里的区间（T02508 / FR-UX-503）
const trendWindow = computed(() => {
  const trend = channels.value.find((c) => c.daily_trend?.length)?.daily_trend || []
  if (!trend.length) return ''
  return `${trend[0].date} ~ ${trend[trend.length - 1].date}`
})

// D45（FR-UX-704）：此前每张卡片的 mini 折线各自自适应 Y 轴且 x/y 全部 display:false，
// 无刻度、无峰值标注 ⇒ 两条形状相似的曲线可能相差百倍量级，视觉斜率完全不可比，
// 首次用户会据此判断「A 频道比 B 频道活跃」。
// 修法是**统一标尺**而不是补坐标轴（缩略图放不下轴，且 T02508 已定「仅趋势」的定位）：
// 1) 所有卡片共用同一个 Y 上限（全体频道峰值），高线即大量，卡片之间可以直接比；
// 2) 卡片标题行显示本卡峰值与共用上限，读图时不必悬停也能校准视觉斜率。
const sharedTrendMax = computed(() => {
  let max = 0
  for (const ch of channels.value || []) {
    for (const point of ch.daily_trend || []) {
      const n = Number(point.count)
      if (Number.isFinite(n) && n > max) max = n
    }
  }
  return max
})

function peakOf(ch) {
  let max = 0
  for (const point of ch.daily_trend || []) {
    const n = Number(point.count)
    if (Number.isFinite(n) && n > max) max = n
  }
  return max
}

// canvas 本身没有语义；给包裹层一个可读的图名，把区间、峰值与共用上限一并说清。
function trendAriaLabel(ch) {
  if (!ch.daily_trend?.length) return `${ch.name}每日入库趋势：暂无数据`
  const range = trendWindow.value ? `统计区间 ${trendWindow.value}，` : ''
  return `${ch.name}每日入库趋势，${range}峰值 ${peakOf(ch)} ${countUnit.value}，各频道共用上限 ${sharedTrendMax.value} ${countUnit.value}`
}

// mini 折线图配置：隐藏图例和坐标轴标签，仅保留 tooltip，紧凑展示
const trendOptions = computed(() => ({
  responsive: true,
  maintainAspectRatio: false,
  plugins: {
    legend: { display: false },
    tooltip: {
      mode: 'index',
      intersect: false,
      // 不画坐标轴就更要把单位说清：这里的数字是"条素材"，不是百分比也不是次数
      callbacks: {
        label: (ctx) => `${ctx.parsed.y} ${countUnit.value}`,
      },
    },
  },
  scales: {
    x: { display: false },
    y: {
      display: false,
      beginAtZero: true,
      // 全体为 0 时不给 max（否则会造出一条贴着零线的假平线刻度）
      max: sharedTrendMax.value > 0 ? sharedTrendMax.value : undefined,
    },
  },
  elements: { point: { radius: 2, hoverRadius: 4 } },
}))

// 按健康状态映射折线颜色：与卡片徽章一致，方便视觉关联
function buildTrendData(dailyTrend, status) {
  const colorMap = {
    healthy: '#7ECEC1',
    warning: '#FFB84D',
    critical: '#FF6B6B',
  }
  const color = colorMap[status] || '#7ECEC1'
  return {
    labels: dailyTrend.map((d) => d.date),
    datasets: [
      {
        data: dailyTrend.map((d) => d.count),
        borderColor: color,
        backgroundColor: `${color}33`,
        fill: true,
        tension: 0.4,
        pointBackgroundColor: color,
      },
    ],
  }
}

function statusTagType(status) {
  // el-tag 的 type 映射：critical 用 danger，warning 用 warning，healthy 用 success
  if (status === 'critical') return 'danger'
  if (status === 'warning') return 'warning'
  return 'success'
}

function statusLabel(status) {
  if (status === 'critical') return '严重'
  if (status === 'warning') return '警告'
  return '健康'
}

// 顶部「近 7/14/30 天」切换与错误态重试都回到同一个三态入口
const loadData = healthLoad.load

onMounted(healthLoad.load)
onBeforeUnmount(() => healthAbortController?.abort())
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.channel-health-page {
  .top-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 16px;

    .range-controls {
      display: flex;
      align-items: center;
      gap: 12px;
      min-width: 0;
    }

    .loading-note {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      font-size: 12px;
      color: $color-text-secondary;
      white-space: nowrap;
    }

    // T02508：把"近 N 天"翻译成具体日期窗口，放在筛选器旁边而不是页面底部
    .window-note {
      font-size: 12px;
      color: $color-text-secondary;
      white-space: nowrap;
    }
  }

  .summary-row {
    margin-bottom: 16px;

    .el-col {
      margin-bottom: 12px;
    }
  }

  .summary-card {
    text-align: center;
    padding: 16px 12px;
    border-radius: $radius-md;

    .summary-label {
      font-size: 13px;
      color: $color-text-secondary;
      margin-bottom: 6px;
    }

    .summary-value {
      font-size: 26px;
      font-weight: 700;
    }

    // 按状态染色：与 el-tag 颜色体系一致
    &.is-healthy .summary-value { color: $color-primary-dark; }
    &.is-warning .summary-value { color: $text-warning-strong; }
    &.is-critical .summary-value { color: $text-danger-strong; }
    &.is-total .summary-value { color: $color-text-primary; }
  }

  .channel-grid {
    min-height: 200px;

    &.is-refreshing .el-row {
      opacity: 0.55;
      transition: opacity 0.18s ease;
    }

    .channel-initial-loading {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 8px;
      min-height: 200px;
      font-size: 13px;
      color: $color-text-secondary;
    }
  }

  .channel-card {
    margin-bottom: 16px;

    .card-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 12px;
      gap: 8px;

      .channel-name {
        display: flex;
        align-items: center;
        gap: 6px;
        flex: 1;
        min-width: 0;

        .name-text {
          flex: 1;
          font-size: 15px;
          font-weight: 600;
          color: $color-text-primary;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
          // 不再固定 140px：卡片变宽后应把剩余空间给频道名，
          // 只有本行真的放不下时才省略，完整名称仍在 title 里。
          min-width: 0;
        }
      }

      > .el-tag {
        flex: none;
      }
    }

    .metric-grid {
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 8px;
      margin-bottom: 12px;

      .metric-item {
        background: $color-bg;
        border-radius: $radius-sm;
        padding: 8px 10px;
        text-align: center;

        .metric-label {
          font-size: 11px;
          color: $color-text-secondary;
          margin-bottom: 2px;

          /* 可悬停取口径的标签给一个虚线提示，否则没人知道这里能 hover */
          &.metric-label--hint {
            display: inline-block;
            border-bottom: 1px dashed $color-border;
            cursor: help;
          }
        }

        .metric-value {
          font-size: 18px;
          font-weight: 600;
          color: $color-text-primary;
        }
      }
    }

    .trend-area {
      .trend-title {
        display: flex;
        flex-wrap: wrap;
        align-items: baseline;
        gap: 2px 6px;
        font-size: 12px;
        color: $color-text-secondary;
        margin-bottom: 4px;

        // 口径补充说明：比"每日入库趋势"更轻一档，避免和指标名抢视觉权重
        .trend-scope {
          font-size: 11px;
          color: $color-text-secondary;
        }
      }

      .trend-canvas {
        height: 80px;
      }
    }
  }
}
</style>
