<template>
  <div data-guide="stats-page" class="page-container stats-page">
    <!-- 顶部操作区：日期选择（T00811：移除与导航栏重复的页面标题） -->
    <div class="top-bar">
      <el-date-picker
        v-model="selectedDate"
        type="date"
        :clearable="false"
        format="YYYY-MM-DD"
        value-format="YYYY-MM-DD"
        placeholder="选择日期"
        aria-label="选择统计日期"
        @change="loadOverview"
      />
    </div>

    <!-- T02508（FR-UX-503）：日期选择器只管卡片，趋势图固定从今天往前取，两者互不影响。
         实测切日期时趋势图一动不动，页面不写出来的话，运维会以为数据坏了 -->
    <div data-guide="stats-scope-note" class="scope-note">
      <span class="scope-note__item">上方日期只影响下面这组当日卡片</span>
      <span class="scope-note__item">
        趋势图固定按「近 {{ rangeDays }} 天」从今天往前取{{ trendWindow ? `（${trendWindow}）` : '' }}，不随所选日期改变
      </span>
    </div>

    <!-- T02496（FR-UX-302）：概览请求失败要说清「没取到」，不能让 5 个「-」看着像当天真的全是 0 -->
    <ListLoadError
      v-if="overviewError"
      :message="overviewError"
      :retrying="retryingOverview"
      :stale="overviewStale"
      @retry="retryOverview"
    />

    <!-- 指标卡片：5 个核心指标等宽铺满一行。
         D38：loading 只罩卡片区，不罩整页——改日期只影响卡片，趋势图不应跟着闪 -->
    <div class="metric-grid" v-loading="loading">
      <el-card v-for="m in metrics" :key="m.key" shadow="hover">
        <div data-guide="stats-metric-card" class="metric-card">
          <div class="metric-label">{{ m.label }}</div>
          <div class="metric-value">{{ m.value }}</div>
        </div>
      </el-card>
    </div>

    <!-- D39 口径脚注：推算类指标必须在页面上自证。放在卡片下方而不是卡内，
         避免长脚注把其中一张卡撑高、其余四张留出空洞 -->
    <div v-if="metricNotes.length" class="metric-notes">
      <p v-for="m in metricNotes" :key="m.key" class="metric-note">
        <strong>{{ m.label }}</strong>：{{ m.note }}
      </p>
    </div>

    <!-- 趋势图卡片：指标 + 时间范围切换 -->
    <el-card class="trend-card" shadow="never">
      <div class="trend-header">
        <span class="trend-title">趋势分析</span>
        <div class="trend-controls">
          <!-- 指标切换：仅这 3 个指标有意义做趋势 -->
          <el-radio-group
            v-model="metric"
            aria-label="趋势指标"
            @change="onTrendParamChange"
          >
            <el-radio-button value="dau">DAU</el-radio-button>
            <el-radio-button value="play_count">播放量</el-radio-button>
            <el-radio-button value="completion_rate">完播率</el-radio-button>
          </el-radio-group>
          <el-radio-group
            v-model="range"
            aria-label="趋势区间"
            @change="onTrendParamChange"
          >
            <el-radio-button value="7d">7 天</el-radio-button>
            <el-radio-button value="30d">30 天</el-radio-button>
          </el-radio-group>
        </div>
      </div>
      <div class="trend-canvas" v-loading="trendLoading && !trendError">
        <!-- T02496（FR-UX-302）：失败态优先于空态；空档期（values 全为 null）不画 0 折线 -->
        <ListLoadError
          v-if="trendError"
          :message="trendError"
          :retrying="retryingTrend"
          @retry="retryTrend"
        />
        <template v-else>
          <!-- T02507（FR-UX-502）：纵轴单位与峰值写在图上方——既给视力正常的人一个
               不用数刻度的结论，也让「三处同刻度」可被自动化断言 -->
          <div class="trend-summary" data-guide="stats-trend-summary">
            <span class="trend-summary__axis">纵轴 {{ axisTitle }}</span>
            <span v-if="trendWindow" class="trend-summary__window">区间 {{ trendWindow }}</span>
            <span v-if="peak" class="trend-summary__peak">
              峰值 {{ peak.text }}（{{ peak.date }}）
            </span>
            <span v-else class="trend-summary__peak">峰值 暂无数据</span>
          </div>
          <div
            class="trend-plot"
            :role="hasTrend ? 'img' : null"
            :aria-label="hasTrend ? trendAriaLabel : null"
          >
            <Line v-if="hasTrend" :data="trendData" :options="trendOptions" />
            <el-empty v-else description="暂无趋势数据" />
          </div>
        </template>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { Line } from 'vue-chartjs'
// 按需注册 Chart.js 组件，避免一次性引入全量包
import {
  Chart as ChartJS,
  CategoryScale,
  LinearScale,
  PointElement,
  LineElement,
  Title,
  Tooltip,
  Legend,
  Filler,
} from 'chart.js'
import dayjs from 'dayjs'
import { getOverview, getTrend } from '../../api/stats'
import ListLoadError from '../../components/ListLoadError.vue'
import { metricLabel, metricNumber, metricText, metricValue } from '../../utils/format'

ChartJS.register(CategoryScale, LinearScale, PointElement, LineElement, Title, Tooltip, Legend, Filler)

// 概览数据：当日汇总
const overview = ref({})
// 默认查今日，避免空日期引发后端默认行为不一致
const selectedDate = ref(dayjs().format('YYYY-MM-DD'))

// 指标卡片：键序取自响应本身，名称、单位与换算取自 meta（FR-UX-501 / T02506），
// 页面不再抄一份「平均收听(分钟)」「完播率(%)」——抄一次就漂移一次。
// meta 缺失时仍然渲染卡片但显示 '-'（宁可空着，也不把秒当分钟猜一个单位）
const metrics = computed(() =>
  Object.keys(overview.value)
    .filter((key) => key !== 'meta')
    .map((key) => {
      const meta = overview.value.meta?.[key]
      return {
        key,
        label: metricLabel(meta),
        value: metricValue(overview.value[key], meta),
        // D39：口径说明随 meta 下发（如推算曝光），不在页面里认 key 写死
        note: meta?.note || '',
      }
    }),
)
// 脚注只渲染有口径说明的指标，且统一放到卡片行下方，避免撑高单张卡片
const metricNotes = computed(() => metrics.value.filter((m) => m.note))

// 趋势查询参数
// D53（T02544）：指标与区间此前只活在组件内存里，刷新后回到 DAU/7 天，
// 运营每天重新点一遍。选择结果落 localStorage，并在读取时校验取值。
const TREND_PREF_KEY = 'admin_stats_trend_pref'
const trendPref = (() => {
  try {
    return JSON.parse(localStorage.getItem(TREND_PREF_KEY) || 'null') || {}
  } catch {
    return {}
  }
})()
const metric = ref(
  ['dau', 'play_count', 'completion_rate'].includes(trendPref.metric) ? trendPref.metric : 'dau',
)
const range = ref(['7d', '30d'].includes(trendPref.range) ? trendPref.range : '7d')
const trend = ref({ dates: [], values: [] })
// D38（T02544）：趋势请求此前与整页共用一个 spinner（页面级 v-loading），
// 切换指标时既看不出「趋势在刷新」，也会把整页盖住。拆出趋势自己的加载态。
const trendLoading = ref(false)

// T02496（FR-UX-302）：后端现在对没有记录的日期返回 null（而不是补 0），
// 因此「有没有趋势」要看实际数据点，而不是 dates 长度——dates 恒等于区间天数，
// 用它判断会让空档期画出一条贴着 0 的折线，被读成「这些天都是 0」。
const hasTrend = computed(() =>
  (trend.value.values || []).some((v) => v !== null && v !== undefined),
)

// 趋势曲线名称同样取自 meta（FR-UX-501 / T02506）
// meta 按「响应自带的 metric」取，而不是按当前选中项：切换指标到响应到达之间，
// 图上画的还是上一份数据，坐标轴与换算必须跟着数据走，否则会出现
// 「曲线是 DAU、轴写完播率(%)」这种自己和自己不一致的中间态（T02507）
const trendMeta = computed(
  () => trend.value.meta?.[trend.value.metric || metric.value],
)
const chartLabel = computed(() => trendMeta.value?.label || '')
// FR-UX-502 / T02507：纵轴单位也取自 meta（"完播率(%)"），页面不写死 %
const axisTitle = computed(() => metricLabel(trendMeta.value))
const axisUnit = computed(() => trendMeta.value?.display?.unit || '')

// FR-UX-502 / T02507：曲线值与卡片值必须同一刻度。
// 后端按原始单位下发（完播率是 0~1 的 ratio），换算只走 metaNumber 这一个出口；
// 缺 meta 时得到 null（断点）而不是把 0.65 当 65% 猜——与卡片「宁可空着」同规则。
const trendPoints = computed(() =>
  (trend.value.values || []).map((v) => metricNumber(v, trendMeta.value)),
)

// 峰值（区间内最大展示值及其日期）：null 数据点不参与比较，全空时不给峰值
const peak = computed(() => {
  const points = trendPoints.value
  let index = -1
  for (let i = 0; i < points.length; i++) {
    const v = points[i]
    if (v === null) continue
    if (index < 0 || v > points[index]) index = i
  }
  if (index < 0) return null
  return {
    value: points[index],
    date: trend.value.dates?.[index] || '',
    text: metricText(trend.value.values[index], trendMeta.value),
  }
})

// 趋势实际取数区间：直接读响应里的 dates，而不是本地按 range 算——
// 后端把区间锚定在「今天」往前推，与上方日期选择器无关（T02508 / FR-UX-503）。
// 把窗口写出来，"切日期趋势图为什么不动"这个问题就不需要口口相传了
const trendWindow = computed(() => {
  const dates = trend.value.dates || []
  if (!dates.length) return ''
  return `${dates[0]} ~ ${dates[dates.length - 1]}`
})

// 趋势回溯天数：range 是 '7d'/'30d' 字符串，展示给人看要还原成"7 天"
const rangeDays = computed(() => parseInt(range.value, 10) || 0)

// 无障碍/自动化读取的图摘要：读屏用户拿不到 canvas，这段是他们的「纵轴 + 峰值」
const trendAriaLabel = computed(() => {
  const parts = [`${axisTitle.value}趋势图`]
  if (trendWindow.value) parts.push(`区间 ${trendWindow.value}`)
  parts.push(peak.value ? `峰值 ${peak.value.text}（${peak.value.date}）` : '峰值 暂无数据')
  return parts.join('，')
})

// 刻度与 tooltip 都按展示值格式化：轴上写 65 而不是 0.65，百分比紧跟符号
function formatAxisValue(v) {
  const n = Number(v)
  if (!Number.isFinite(n)) return ''
  const text = axisUnit.value === '%' ? String(n) : n.toLocaleString('zh-CN')
  return axisUnit.value === '%' ? `${text}%` : text
}

// 适配 Chart.js 数据结构：薄荷青主线 + 半透明填充
const trendData = computed(() => ({
  labels: trend.value.dates,
  datasets: [
    {
      label: chartLabel.value,
      data: trendPoints.value,
      borderColor: '#7ECEC1',
      backgroundColor: 'rgba(126, 206, 193, 0.18)',
      fill: true,
      tension: 0.4,
      pointBackgroundColor: '#7ECEC1',
      pointRadius: 3,
      pointHoverRadius: 5,
    },
  ],
}))

// 必须是 computed：vue-chartjs 只在 options 引用变化时 setOptions，
// 静态对象切指标后纵轴单位与换算会停在上一份 meta 上（T02507）
const trendOptions = computed(() => ({
  responsive: true,
  maintainAspectRatio: false,
  // 关动画有两个理由：一是运维会连着切好几个指标，入场动画每次拖 1s 反而挡读数；
  // 二是曲线位置变得确定，e2e 才能用像素证明「画进 canvas 的是换算后的刻度」
  // ——曲线刻度是本单最容易「测试全绿但图还是 0~1」的死角（T02507）
  animation: false,
  plugins: {
    legend: { display: false },
    tooltip: {
      mode: 'index',
      intersect: false,
      callbacks: {
        label: (ctx) => `${chartLabel.value}: ${formatAxisValue(ctx.parsed.y)}`,
      },
    },
  },
  scales: {
    y: {
      beginAtZero: true,
      // PRD FR-UX-502「Y 轴标注单位与最大值」：单位进轴标题，
      // 最大值用 suggestedMax 保证峰值落在刻度范围内（不裁顶）
      title: { display: true, text: axisTitle.value },
      suggestedMax: peak.value?.value ?? 0,
      ticks: { callback: (v) => formatAxisValue(v) },
    },
  },
}))

const loading = ref(false)
// T02496（FR-UX-302）：概览/趋势各自的失败态与重试标志
const overviewError = ref('')
const trendError = ref('')
const retryingOverview = ref(false)
const retryingTrend = ref(false)
// D42：HTTP 500 的 Axios message 是英文「Request failed with status code 500」，
// 后端其实回了中文 message（toast 也用它）。页内错误必须优先用后端文案，
// 拿不到时才退回中文兜底，不能把英文异常名甩给运维
function loadErrorText(e, fallback) {
  const backend = e?.response?.data?.message
  if (backend) return String(backend)
  const raw = String(e?.message || '').trim()
  if (!raw || /^(Request failed with status code|Network Error|timeout of)/i.test(raw)) {
    return fallback
  }
  return raw
}
// D40：二次加载失败时保留上一次成功数据，但必须让错误组件说明「这是旧数据」，
// 不能把旧日期的卡片挂在错误提示下面冒充新日期的结果
const overviewStale = ref(false)
// D41：日期/趋势参数可被连续快速切换，旧请求晚到会覆盖新结果——只认最后一次
let overviewSeq = 0
let trendSeq = 0

async function loadOverview() {
  const seq = ++overviewSeq
  loading.value = true
  try {
    const data = await getOverview(selectedDate.value)
    if (seq !== overviewSeq) return
    overview.value = data
    overviewError.value = ''
    overviewStale.value = false
  } catch (e) {
    if (seq !== overviewSeq) return
    // 拦截器已弹 toast，这里补页内错误态：5 张卡片全是「-」不叫失败告知
    overviewError.value = loadErrorText(e, '统计概览加载失败')
    overviewStale.value =
      Object.keys(overview.value).filter((key) => key !== 'meta').length > 0
  } finally {
    if (seq === overviewSeq) loading.value = false
  }
}

async function loadTrend() {
  const seq = ++trendSeq
  trendLoading.value = true
  try {
    const data = await getTrend(metric.value, range.value)
    if (seq !== trendSeq) return
    // 失败时保留上一份数据（图上仍是旧曲线），但错误态必须显示出来
    trend.value = data
    trendError.value = ''
  } catch (e) {
    if (seq !== trendSeq) return
    trendError.value = loadErrorText(e, '趋势数据加载失败')
  } finally {
    if (seq === trendSeq) trendLoading.value = false
  }
}

// D53（T02544）：切换指标/区间时记住选择；刷新、离开再回来都保持同一口径
function onTrendParamChange() {
  try {
    localStorage.setItem(
      TREND_PREF_KEY,
      JSON.stringify({ metric: metric.value, range: range.value }),
    )
  } catch {
    /* 隐私模式/配额满：记住失败不影响本次查询 */
  }
  loadTrend()
}

async function retryOverview() {
  retryingOverview.value = true
  try {
    await loadOverview()
  } finally {
    retryingOverview.value = false
  }
}

async function retryTrend() {
  retryingTrend.value = true
  try {
    await loadTrend()
  } finally {
    retryingTrend.value = false
  }
}

onMounted(() => {
  loadOverview()
  loadTrend()
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.stats-page {
  .top-bar {
    display: flex;
    align-items: center;
    margin-bottom: 16px;
  }

  // T02508（FR-UX-503）：口径说明——两个互不相干的时间窗必须一句话说清
  .scope-note {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 16px;
    margin: -4px 0 14px;
    font-size: 12px;
    color: $color-text-secondary;

    // 只给第二句起加分隔点，否则第一句行首会挂一个孤零零的「·」
    .scope-note__item + .scope-note__item::before {
      content: '· ';
    }
  }

  // D38/D40：5 张卡片等宽铺满，不再用 24 栅格的 lg=4（5×4 只占 20 列，右侧空 1/6）；
  // 脚注移出卡片后所有卡片等高，页面不会出现一张卡被长文案撑高的错位
  .metric-grid {
    position: relative;
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    gap: 16px;
    margin-bottom: 12px;

    .el-card {
      min-width: 0;
    }
  }

  .metric-notes {
    margin: 0 0 16px;
    font-size: 12px;
    line-height: 1.6;
    color: $color-text-secondary;

    .metric-note {
      margin: 0;
    }
  }

  // 平板/窄屏：3 列时第 5 张跨 2 列补满，2 列时同样跨满，避免行尾豁口
  @media (max-width: 1199px) {
    .metric-grid {
      grid-template-columns: repeat(3, minmax(0, 1fr));

      > .el-card:last-child {
        grid-column: span 2;
      }
    }
  }

  @media (max-width: 767px) {
    .metric-grid {
      grid-template-columns: repeat(2, minmax(0, 1fr));

      > .el-card:last-child {
        grid-column: 1 / -1;
      }
    }
  }

  .trend-card {
    .trend-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 12px;
      margin-bottom: 16px;

      .trend-title {
        font-size: 16px;
        font-weight: 600;
        color: $color-text-primary;
      }

      .trend-controls {
        display: flex;
        gap: 12px;
        flex-wrap: wrap;
      }
    }

    .trend-canvas {
      display: flex;
      flex-direction: column;
      height: 360px;

      // T02507：图摘要占一行，画布吃剩余高度——直接给 canvas 定高会在窄屏挤压坐标轴
      .trend-summary {
        flex: 0 0 auto;
        display: flex;
        flex-wrap: wrap;
        gap: 4px 16px;
        margin-bottom: 8px;
        font-size: 13px;
        color: $color-text-secondary;

        .trend-summary__peak {
          font-weight: 600;
          color: $color-text-primary;
        }
      }

      .trend-plot {
        position: relative;
        flex: 1 1 auto;
        min-height: 0;
      }
    }
  }
}
</style>
