<template>
  <div data-guide="rss-health-page" class="page-container rss-health-page">
    <!-- 顶部操作区：最近巡检与刷新（T00811：移除与导航栏重复的页面标题） -->
    <div class="top-bar">
      <span class="last-check" data-guide="rss-health-last-check" aria-live="polite">
        {{ lastCheckText }}
      </span>
      <div class="actions">
        <span
          v-if="refreshing"
          data-guide="rss-refresh-status"
          class="refresh-status"
          role="status"
          aria-live="polite"
        >
          <el-icon class="is-loading"><Loading /></el-icon>
          正在巡检 {{ rawData.total || '全部' }} 个源，预计 1–2 分钟，请勿重复点击
        </span>
        <el-button
          type="primary"
          :loading="refreshing"
          :disabled="initialLoading || loading"
          :icon="Refresh"
          @click="refresh"
        >立即巡检</el-button>
      </div>
    </div>

    <!-- T02626（FR-UX-302）：巡检数据取不到时，汇总卡/表格里的 0 不能读成「没有失败源」 -->
    <ListLoadError
      v-if="listError"
      :message="listError"
      :stale="rawData.sources.length > 0"
      :retrying="loading"
      @retry="loadData"
    />

    <!-- 汇总卡片：总数 / OK / 失败 / 未知 -->
    <el-row
      v-if="!listError || rawData.sources.length > 0"
      :gutter="16"
      class="summary-row"
      :aria-busy="initialLoading"
    >
      <el-col v-for="s in summaryCards" :key="s.key" :xs="12" :sm="6">
        <el-card shadow="hover">
          <div class="summary-card" :class="s.cls">
            <div class="summary-label">{{ s.label }}</div>
            <div class="summary-value" :class="{ 'is-placeholder': initialLoading }">
              {{ initialLoading ? '—' : s.value }}
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- D46：本页「源总数」数的是 rss.yaml 全局清单，频道健康度卡片上的
         「本频道已配源」数的是各频道自己的配置——两个数字本来就不必相等。
         不写明，运营会拿它们互相当校验，然后报「数据不一致」 -->
    <div data-guide="rss-source-scope" class="scope-note">
      <span class="scope-note__text">
        本页源清单来自后端 rss.yaml（全局）；频道健康度卡片里的「本频道已配源」是各频道自己的配置，两处数字不必相等。
      </span>
    </div>

    <!-- T02508（FR-UX-503）：巡检状态与「连续失败」次数保存在服务进程内存里，重启即归零。
         不标起点，运维会把"刚重启所以全是正常"当成持续结论 -->
    <div data-guide="rss-health-scope" class="scope-note">
      <span class="scope-note__text">{{ scopeNote }}</span>
      <span v-if="uptimeNote" class="scope-note__uptime">已运行 {{ uptimeNote }}</span>
    </div>

    <!-- 筛选区：状态筛选 + 品类筛选 + 搜索 -->
    <div
      v-if="!initialLoading && (!listError || rawData.sources.length > 0)"
      class="filter-bar"
    >
      <el-radio-group v-model="statusFilter" aria-label="RSS 源状态筛选">
        <el-radio-button value="all">全部（{{ allCount }}）</el-radio-button>
        <el-radio-button value="ok">正常（{{ okCount }}）</el-radio-button>
        <el-radio-button value="fail">失败（{{ failCount }}）</el-radio-button>
        <el-radio-button value="unknown">未巡检（{{ unknownCount }}）</el-radio-button>
      </el-radio-group>
      <el-input
        v-model="keyword"
        placeholder="按源名/URL/品类搜索"
        clearable
        :prefix-icon="Search"
        class="filter-input"
      />
    </div>

    <!-- 源状态表格：主表只保留高频字段，URL / 错误 / 建议收进「诊断」弹窗，
         避免 9 列硬塞导致右侧关键列被裁掉 -->
    <el-card v-if="!listError || rawData.sources.length > 0" shadow="never" class="table-card">
      <el-table
        data-guide="rss-health-table"
        v-loading="loading"
        :data="pagedSources"
        :aria-busy="refreshing"
        stripe
        :default-sort="{ prop: 'status', order: 'ascending' }"
        @sort-change="onSortChange"
      >
        <el-table-column label="源名" min-width="180">
          <template #default="{ row }">
            <div class="source-name">
              <div class="source-title">
                <span class="name-text" :title="row.name">{{ row.name }}</span>
                <el-tag
                  v-if="row.category_hint"
                  size="small"
                  type="info"
                  effect="plain"
                  class="category-tag"
                >{{ row.category_hint }}</el-tag>
              </div>
              <span v-if="row.url" class="source-url" :title="row.url">{{ row.url }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="状态" prop="status" width="84" sortable="custom">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small" effect="light">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>

        <!-- INT-UX-03 / T02526：列名与数值单位都取自接口 meta，表头不再写死「 ms」 -->
        <el-table-column :label="latencyLabel" prop="latency_ms" width="120" sortable="custom">
          <template #default="{ row }">
            <span v-if="row.latency_ms > 0" :class="latencyClass(row.latency_ms)">
              {{ metricText(row.latency_ms, meta.latency_ms) }}
            </span>
            <span v-else class="muted">-</span>
          </template>
        </el-table-column>

        <el-table-column :label="failuresLabel" prop="consecutive_failures" width="120" sortable="custom">
          <template #default="{ row }">
            <el-badge
              v-if="row.consecutive_failures > 0"
              :value="row.consecutive_failures"
              :type="row.consecutive_failures >= 3 ? 'danger' : 'warning'"
            />
            <span v-else class="muted">0</span>
          </template>
        </el-table-column>

        <el-table-column label="最近巡检" prop="last_check" width="150" sortable="custom">
          <template #default="{ row }">
            <span v-if="row.last_check">{{ formatTime(row.last_check) }}</span>
            <span v-else class="muted">未巡检</span>
          </template>
        </el-table-column>

        <el-table-column label="诊断" width="72">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              :aria-label="`查看 ${row.name} 的诊断详情`"
              @click="openDetail(row)"
            >诊断</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty v-if="!initialLoading && !listError" :description="emptyText" :image-size="90" />
          <span v-else-if="initialLoading" class="muted">正在加载源清单…</span>
        </template>
      </el-table>
      <div v-if="sortedSources.length > 0" class="table-footer">
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          :page-sizes="[20, 50, 100]"
          :total="filteredSources.length"
          layout="total, sizes, prev, pager, next"
          background
          @size-change="onPageSizeChange"
        />
      </div>
    </el-card>

    <!-- 每行诊断详情：URL、错误信息与修复建议不再挤在表格列里 -->
    <el-dialog
      v-model="detailVisible"
      :title="detailTitle"
      width="560px"
      class="rss-detail-dialog"
    >
      <div v-if="detailRow" class="detail-grid">
        <div class="detail-row">
          <span class="detail-label">状态</span>
          <el-tag :type="statusTagType(detailRow.status)" size="small" effect="light">
            {{ statusLabel(detailRow.status) }}
          </el-tag>
        </div>
        <div class="detail-row">
          <span class="detail-label">URL</span>
          <a
            v-if="detailRow.url"
            :href="detailRow.url"
            target="_blank"
            rel="noopener noreferrer"
            class="url-link"
          >{{ detailRow.url }}</a>
          <span v-else class="muted">-</span>
        </div>
        <div class="detail-row">
          <span class="detail-label">最近巡检</span>
          <span v-if="detailRow.last_check">{{ formatTime(detailRow.last_check) }}</span>
          <span v-else class="muted">未巡检</span>
        </div>
        <div class="detail-row detail-row--block">
          <span class="detail-label">错误信息</span>
          <span v-if="detailRow.last_error" class="error-text">{{ detailRow.last_error }}</span>
          <span v-else class="muted">无错误信息</span>
        </div>
        <div class="detail-row detail-row--block">
          <span class="detail-label">修复建议</span>
          <span
            v-if="detailSuggestion"
            :class="detailRow.status === 'ok' ? 'muted' : 'suggestion-text'"
          >{{ detailSuggestion }}</span>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { Refresh, Search, Loading } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { getRssHealth } from '../../api/stats'
import { cumulativeScopeText, uptimeText as formatUptime } from '../../utils/scope'
import { metricLabel, metricText } from '../../utils/format'
import ListLoadError from '../../components/ListLoadError.vue'

// 全量巡检 130 个源、并发 5、单源 8s 超时，最坏会超过 1 分钟；页面超时必须比后端宽，
// 否则请求已经完成却先被前端判成失败（真实环境实测一次约 54s）。
const REFRESH_TIMEOUT_MS = 180000

const loading = ref(false)
const refreshing = ref(false)
// 首屏还没拿到数据时，汇总卡不能先摆一排 0；否则 130 个未巡检源会被读成「全部正常」。
const initialLoading = ref(true)
// T02626：失败文案（空串=无错）。rawData 在失败时保留上一次成功的值，
// 汇总卡与表格因此可以带 stale 标记继续展示，而不是清零冒充「全 0 正常」。
const listError = ref('')
const rawData = ref({ total: 0, ok: 0, fail: 0, unknown: 0, sources: [] })
// INT-UX-03 / T02526：带单位的列（延迟、连续失败）的 unit/scale 由接口下发；
// 后端未升级时为空，列名退回页面自己的「延迟」文案、数值不带猜测单位。
const meta = ref({})
const lastCheckedAt = ref(null)
// 累计口径（T02508）：后端 /stats/rss-health 回传进程启动时刻与 PID，null 表示后端未升级
const startedAt = ref(null)
const processPid = ref(null)
const nowTick = ref(dayjs())
let clockTimer = null

// 「累计自 x 时间，重启清零」——巡检状态存在进程内存里，不写起点就会误读成持久结论
const scopeNote = computed(() =>
  cumulativeScopeText({
    startedAt: startedAt.value,
    pid: processPid.value,
    subject: '各源巡检状态与连续失败次数',
  })
)
// 已运行时长每分钟更新一次，长开页面不会停在打开页面那一刻
const uptimeNote = computed(() => formatUptime({ startedAt: startedAt.value, now: nowTick.value }))

// 首屏读状态时不要写「尚未巡检」，否则会把「还没取到」说成「后端从未巡检」
const lastCheckText = computed(() => {
  if (initialLoading.value) return '正在读取最近巡检状态…'
  if (!lastCheckedAt.value) return '尚未巡检，点击右侧「立即巡检」探测全部源'
  return `最近巡检：${formatTime(lastCheckedAt.value)}`
})

// 筛选状态：statusFilter 多状态单选 + keyword 模糊搜索
const statusFilter = ref('all')
const keyword = ref('')

// D56（FR-UX-704）：计数必须跟着搜索走。此前搜索后表格只剩 2 行，
// 汇总卡与 4 个 radio 仍显示全量数字，看起来像「筛选失效」。
const keywordActive = computed(() => !!keyword.value.trim())
const keywordMatched = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return rawData.value.sources
  return rawData.value.sources.filter((s) => {
    const hay = `${s.name || ''} ${s.url || ''} ${s.category_hint || ''}`.toLowerCase()
    return hay.includes(kw)
  })
})
const filteredSources = computed(() =>
  keywordMatched.value.filter((s) => statusFilter.value === 'all' || s.status === statusFilter.value),
)

// 默认把失败排最前，其次未巡检，最后正常；否则 130 行里失败源会被正常源淹没。
// 排序必须发生在分页之前：Element 的本地排序只排当前页，分页后会给人「全局排序」的错觉。
const statusRank = { fail: 0, unknown: 1, ok: 2 }
const sortState = ref({ prop: 'status', order: 'ascending' })
const currentPage = ref(1)
const pageSize = ref(20)

function compareRows(a, b, prop) {
  if (prop === 'status') {
    return (statusRank[a.status] ?? 9) - (statusRank[b.status] ?? 9)
  }
  if (prop === 'last_check') {
    const av = a.last_check ? dayjs(a.last_check).valueOf() : null
    const bv = b.last_check ? dayjs(b.last_check).valueOf() : null
    if (av === null && bv === null) return 0
    // 未巡检不应因为「空值最小」排到最前；无论升降序都放最后
    if (av === null) return 1
    if (bv === null) return -1
    return av - bv
  }
  return Number(a[prop] || 0) - Number(b[prop] || 0)
}

const sortedSources = computed(() => {
  const rows = [...filteredSources.value]
  const { prop, order } = sortState.value
  if (!prop || !order) return rows
  const dir = order === 'descending' ? -1 : 1
  return rows.sort((a, b) => {
    const primary = compareRows(a, b, prop) * dir
    if (primary !== 0) return primary
    return String(a.name || '').localeCompare(String(b.name || ''), 'zh-CN')
  })
})

const pagedSources = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return sortedSources.value.slice(start, start + pageSize.value)
})

function onSortChange({ prop, order }) {
  // 第三次点击清除排序时回到「失败优先」的业务默认，而不是恢复后端 id 顺序
  sortState.value = order ? { prop, order } : { prop: 'status', order: 'ascending' }
  currentPage.value = 1
}

function onPageSizeChange() {
  currentPage.value = 1
}

// 筛选/搜索后必须回到第 1 页；否则可能停在一个已经不存在的页码上，表格空白
watch([statusFilter, keyword], () => {
  currentPage.value = 1
})

// 数据刷新或筛选后页码越界时收回到最后一页
watch(
  () => sortedSources.value.length,
  (len) => {
    const maxPage = Math.max(1, Math.ceil(len / pageSize.value))
    if (currentPage.value > maxPage) currentPage.value = maxPage
  },
)
const countBy = (status) =>
  keywordActive.value
    ? keywordMatched.value.filter((s) => s.status === status).length
    : rawData.value[status] || 0

const allCount = computed(() => (keywordActive.value ? keywordMatched.value.length : rawData.value.total))
// 列名跟着 meta 走（「响应延迟(ms)」），缺 meta 时退回不带单位的旧文案
const latencyLabel = computed(() =>
  meta.value.latency_ms ? metricLabel(meta.value.latency_ms) : '延迟',
)
const failuresLabel = computed(() =>
  meta.value.consecutive_failures ? metricLabel(meta.value.consecutive_failures) : '连续失败',
)
const okCount = computed(() => countBy('ok'))
const failCount = computed(() => countBy('fail'))
const unknownCount = computed(() => countBy('unknown'))

const emptyText = computed(() => {
  if (keywordActive.value) return `没有匹配「${keyword.value.trim()}」的 RSS 源`
  if (statusFilter.value === 'fail') return '当前没有失败的 RSS 源'
  if (statusFilter.value === 'ok') return '当前没有正常的 RSS 源'
  if (statusFilter.value === 'unknown') return '当前没有未巡检的 RSS 源'
  return '暂无 RSS 源'
})

// 汇总卡片：4 个数字染色区分，便于快速识别整体可达性；
// 搜索时改口为「搜索命中」，避免与全局清单数字混读（D56）
const summaryCards = computed(() => {
  const matched = keywordActive.value
  const of = (status) =>
    matched
      ? keywordMatched.value.filter((s) => s.status === status).length
      : rawData.value[status] || 0
  return [
    {
      key: 'total',
      label: matched ? '搜索命中' : '全局源清单总数',
      value: matched ? keywordMatched.value.length : rawData.value.total,
      cls: 'is-total',
    },
    { key: 'ok', label: '正常', value: of('ok'), cls: 'is-ok' },
    { key: 'fail', label: '失败', value: of('fail'), cls: 'is-fail' },
    { key: 'unknown', label: '未巡检', value: of('unknown'), cls: 'is-unknown' },
  ]
})

const detailVisible = ref(false)
const detailRow = ref(null)
const detailTitle = computed(() => (detailRow.value ? `诊断详情：${detailRow.value.name}` : '诊断详情'))

const detailSuggestion = computed(() => {
  const row = detailRow.value
  if (!row) return ''
  if (row.suggestion) return row.suggestion
  if (row.status === 'fail') {
    return '建议先核对源站是否仍提供 RSS；若被 WAF 或反爬拦截，可改用原生 RSS 地址或第三方 RSS 转换服务。'
  }
  if (row.status === 'unknown') {
    return '尚未巡检，建议点击“立即巡检”确认源站可访问。'
  }
  return '该源最近一次巡检正常，无需处理。'
})

function openDetail(row) {
  detailRow.value = row
  detailVisible.value = true
}

function statusTagType(status) {
  if (status === 'ok') return 'success'
  if (status === 'fail') return 'danger'
  return 'info'
}

function statusLabel(status) {
  if (status === 'ok') return '正常'
  if (status === 'fail') return '失败'
  return '未巡检'
}

// 延迟颜色编码：<500ms 绿、500-2000ms 橙、>2000ms 红
function latencyClass(ms) {
  if (ms < 500) return 'latency-ok'
  if (ms < 2000) return 'latency-warn'
  return 'latency-bad'
}

function formatTime(iso) {
  if (!iso) return '-'
  return dayjs(iso).format('YYYY-MM-DD HH:mm')
}

// 页内错误优先展示后端中文 message；Axios 的 timeout/Network Error 是传输层噪声，
// 直接印出来会让运维以为巡检逻辑坏了，按场景换成可执行的中文。
function errorText(e, fallback) {
  const body = e?.response?.data
  const apiMessage = body?.message ?? body?.detail
  if (typeof apiMessage === 'string' && apiMessage.trim()) return apiMessage.trim()

  const raw = String(e?.message || '').trim()
  if (/^timeout of \d+ms exceeded$/i.test(raw)) return `${fallback}：请求超时`
  if (/^(Network Error|Failed to fetch|Load failed)$/i.test(raw)) return `${fallback}：网络中断`
  return raw || fallback
}

// 两个入口（普通读取 / 立即巡检）返回体结构一致，统一在这里落数据，
// 避免以后加字段时只改了一条路径（T02508 的口径字段就是这么差点漏掉）
function applyData(data) {
  rawData.value = {
    total: data.total || 0,
    ok: data.ok || 0,
    fail: data.fail || 0,
    unknown: data.unknown || 0,
    sources: data.sources || [],
  }
  startedAt.value = data.started_at || null
  processPid.value = data.pid || null
  meta.value = data.meta || {}
  // 推导最近巡检时间：所有源中最大的 last_check
  const checks = rawData.value.sources
    .map((s) => s.last_check)
    .filter(Boolean)
    .sort()
  lastCheckedAt.value = checks.length ? checks[checks.length - 1] : null
}

async function loadData() {
  loading.value = true
  try {
    // 首次读状态不触发巡检；放宽到 60s 是给后端重启/冷启动留余量，响应体本身很小
    const data = await getRssHealth({ timeout: 60000 })
    applyData(data)
    listError.value = ''
  } catch (e) {
    // 保留上一次成功的 rawData：stale 数据比「0 个失败源」诚实
    listError.value = errorText(e, 'RSS 源状态加载失败')
    console.error('[rss-health] 源状态加载失败', {
      status: e?.response?.status,
      message: e?.message,
    })
  } finally {
    loading.value = false
    initialLoading.value = false
  }
}

// 立即巡检：触发后端 HEAD/GET 探测全部源；130 个源实测约 54s，按钮与页内状态都要说明正在做什么
async function refresh() {
  refreshing.value = true
  try {
    const data = await getRssHealth({ params: { refresh: true }, timeout: REFRESH_TIMEOUT_MS })
    applyData(data)
    listError.value = ''
  } catch (e) {
    // 巡检失败同样要落成页面文字：按钮转一圈就结束、表格还是旧数字，看不出没巡检成
    listError.value = errorText(e, '立即巡检失败')
    console.error('[rss-health] 立即巡检失败', {
      status: e?.response?.status,
      message: e?.message,
    })
  } finally {
    refreshing.value = false
  }
}

onMounted(() => {
  loadData()
  clockTimer = setInterval(() => {
    nowTick.value = dayjs()
  }, 60000)
})

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.rss-health-page {
  .top-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    flex-wrap: wrap;
    margin-bottom: 16px;

    .last-check {
      font-size: 13px;
      color: $color-text-secondary;
    }

    .actions {
      display: flex;
      align-items: center;
      gap: 12px;
      flex-wrap: wrap;

      .refresh-status {
        display: inline-flex;
        align-items: center;
        gap: 6px;
        font-size: 12px;
        color: $color-primary-dark;
      }
    }
  }

  .summary-row {
    margin-bottom: 16px;

    .el-col {
      margin-bottom: 12px;
    }
  }

  .scope-note {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 4px 12px;
    margin-bottom: 12px;
    padding: 8px 12px;
    border-radius: $radius-sm;
    background: $color-bg;
    font-size: 12px;
    color: $color-text-secondary;

    .scope-note__text {
      font-weight: 600;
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

      &.is-placeholder {
        color: $color-text-secondary;
        font-weight: 600;
      }
    }

    &.is-total .summary-value { color: $color-text-primary; }
    &.is-ok .summary-value { color: $color-primary-dark; }
    &.is-fail .summary-value { color: $text-danger-strong; }
    &.is-unknown .summary-value { color: $color-text-secondary; }
  }

  .filter-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 16px;
    flex-wrap: wrap;

    .filter-input {
      max-width: 280px;
    }
  }

  .table-card {
    .source-name {
      display: flex;
      flex-direction: column;
      gap: 2px;
      min-width: 0;

      .source-title {
        display: flex;
        align-items: center;
        gap: 8px;
        min-width: 0;
      }

      .name-text {
        display: block;
        min-width: 0;
        max-width: calc(100% - 64px);
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        font-weight: 500;
      }

      .category-tag {
        flex: none;
      }

      .source-url {
        display: block;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
        font-size: 12px;
        color: $color-text-secondary;
      }
    }

    .url-link {
      color: $color-primary-dark;
      text-decoration: none;
      word-break: break-all;

      &:hover {
        text-decoration: underline;
      }
    }

    .muted {
      color: $color-text-secondary;
    }

    .error-text {
      color: $text-danger-strong;
      font-size: 12px;
      word-break: break-all;
    }

    // 修复建议：黄色提示，与错误信息（红色）区分
    .suggestion-text {
      color: #C7781E;
      font-size: 12px;
      line-height: 1.4;
      word-break: break-all;
    }

    // 延迟颜色编码
    .latency-ok { color: $color-primary-dark; font-weight: 500; }
    .latency-warn { color: $text-warning-strong; }
    .latency-bad { color: $text-danger-strong; font-weight: 500; }

    .table-footer {
      display: flex;
      justify-content: flex-end;
      padding-top: 12px;
      overflow-x: auto;
    }
  }
}

</style>

<!-- el-dialog 默认 teleport 到 body，scoped 样式无法穿透，故单独用非 scoped 样式块 -->
<style lang="scss">
.rss-detail-dialog {
  .detail-grid {
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .detail-row {
    display: grid;
    grid-template-columns: 74px minmax(0, 1fr);
    align-items: start;
    gap: 10px;
    font-size: 13px;
    line-height: 1.55;

    &--block {
      padding-top: 8px;
      border-top: 1px solid #ebeef5;
    }
  }

  .detail-label {
    color: #909399;
  }

  .detail-row .el-tag {
    justify-self: start;
  }

  .url-link {
    color: #0f766e;
    text-decoration: none;
    word-break: break-all;

    &:hover {
      text-decoration: underline;
    }
  }

  .muted {
    color: #909399;
  }

  .error-text {
    color: #c0392b;
    font-size: 12px;
    word-break: break-all;
  }

  .suggestion-text {
    color: #c7781e;
    font-size: 12px;
    line-height: 1.4;
    word-break: break-all;
  }
}
</style>
