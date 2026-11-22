<template>
  <div data-guide="workflows-page" class="page-container workflow-list">
    <!-- 顶部操作区：查询条件 + 手动触发按钮（仅 admin 可见）
         去掉页面标题：导航栏已展示页面名称，避免重复 -->
    <div class="top-bar">
      <div class="filter-bar">
        <el-select
          v-model="filterChannelId"
          placeholder="频道"
          clearable
          style="width: 150px"
          @change="handleFilterChange"
        >
          <el-option
            v-for="ch in channels"
            :key="ch.id"
            :label="ch.name"
            :value="ch.id"
          />
        </el-select>
        <el-date-picker
          v-model="filterEpisodeDate"
          type="date"
          placeholder="节目日期"
          format="YYYY-MM-DD"
          value-format="YYYY-MM-DD"
          clearable
          style="width: 160px"
          @change="handleFilterChange"
        />
        <el-select
          v-model="filterStatus"
          placeholder="状态"
          clearable
          style="width: 130px"
          @change="handleFilterChange"
        >
          <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-select
          v-model="filterSource"
          placeholder="来源"
          clearable
          style="width: 120px"
          @change="handleFilterChange"
        >
          <el-option v-for="o in sourceOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <!-- T02496（FR-UX-302 / E1）：此前页面没有独立刷新入口，只能靠改筛选条件触发重载 -->
        <IconButton
          :icon="Refresh"
          label="刷新"
          desc="重新拉取工作流列表"
          :loading="loading"
          @click="retryLoadList"
        />
        <IconButton :icon="RefreshLeft" label="重置" desc="清空筛选条件并刷新列表" @click="resetFilters" />
      </div>
      <div class="top-actions">
        <!-- 全频道启动 / 手动触发：两者图标相同，必须同时给出可见文字。
             仅图标时只能靠 hover Tooltip 区分，且白色图标压在浅绿底上实测 1.34:1。 -->
        <span v-if="userStore.isAdmin" class="trigger-all-wrap">
          <IconButton
            type="success"
            inline-text="全频道启动"
            :loading="triggeringAll"
            :icon="VideoPlay"
            label="全频道启动"
            desc="立即触发所有活跃频道的工作流"
            @click="handleTriggerAll"
          />
        </span>
        <span v-if="userStore.isAdmin" class="trigger-one-wrap">
          <IconButton
            type="primary"
            inline-text="手动触发"
            :loading="triggering"
            :icon="VideoPlay"
            label="手动触发"
            desc="立即触发一期工作流"
            @click="handleTrigger"
          />
        </span>
        <!-- 跳过爬虫开关：文档/手动选题场景素材已入库，工作流从 rewrite 开始。
             课程/资料类频道手动触发须开启；新闻频道开启会因无素材而失败（运营自负）。-->
        <el-tooltip
          content="文档/手动选题场景：素材已入库，跳过爬虫从改写开始。课程/资料类频道手动触发须开启"
          placement="top"
          :fallback-placements="['bottom', 'left', 'right']"
        >
          <span class="skip-crawl-switch">
            <el-switch v-model="skipCrawl" :active-value="true" :inactive-value="false" />
            <span class="switch-label">跳过爬虫</span>
          </span>
        </el-tooltip>
        <!-- 批量删除：仅 admin 可见，未选中时禁用；选中时显示计数。
             破坏性动作同样需要可见文字，不能只留一个垃圾桶图标。 -->
        <span v-if="userStore.isAdmin" class="batch-delete-wrap">
          <IconButton
            type="danger"
            inline-text="批量删除"
            :disabled="selectedRows.length === 0 || deleting"
            :loading="deleting"
            :icon="Delete"
            label="批量删除"
            desc="删除选中的工作流及其关联记录"
            @click="handleBatchDelete"
          />
        </span>
        <!-- 选中计数提示：让用户明确即将删除的范围，避免误操作 -->
        <span v-if="selectedRows.length > 0" class="selected-count">
          已选 {{ selectedRows.length }} 项
        </span>
      </div>
    </div>

    <!-- 地址栏带来的非法筛选参数（如 ?status=done / ?source=auto）已按「未筛选」渲染，
         这里如实点名——列表数据与链接写明的条件不一致时必须让用户看见（T02512，与 T02511 同口径） -->
    <el-alert
      v-if="invalidParams.length"
      data-guide="workflows-url-corrected"
      type="warning"
      :closable="false"
      show-icon
      :title="`链接里的参数已修正：${invalidParams.map((p) => p.key).join('、')}`"
      :description="invalidParams.map((p) => `${p.key}=${p.raw}（${p.reason}）`).join('；')"
    />

    <!-- T02516（FR-UX-702）：SSE 断流与轮询失败是「持续性状态」，用健康度条常驻表达，
         并给出「立即重连并刷新」入口；下面的 ListLoadError 只表达这一次请求失败 -->
    <FeedHealthBanner :feed="feed" @refresh="feed.refreshNow()" />
    <!-- T02496（FR-UX-302 / E1）：请求失败必须显示错误态，不能落到「暂无工作流」空态 -->
    <ListLoadError
      v-if="listError"
      :message="listError"
      :retrying="retryingList"
      :stale="list.length > 0"
      @retry="retryLoadList"
    />

    <!-- 工作流列表。首屏失败且无旧数据时不渲染空表：否则表格会用默认文案
         「暂无数据」与上方错误条同时出现，等于把请求失败说成没有数据。 -->
    <el-card v-if="showListTable" shadow="never">
      <!--
        el-table 多选模式：
        - row-key + reserve-selection：列表刷新后选中状态自动保留（按 id 匹配而非对象引用）
          修复 loadList 重新拉数据后 selectedRows 引用失效导致勾选消失的问题
        - @selection-change 同步选中行到 selectedRows
        - ref 用于删除后调用 clearSelection() 重置选中状态
      -->
      <el-table data-guide="workflows-table"
        ref="tableRef"
        :data="list"
        row-key="id"
        v-loading="loading"
        stripe
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="40" :reserve-selection="true" />
        <el-table-column label="工作流 ID" :width="isCompact ? 180 : 160" show-overflow-tooltip>
          <template #default="{ row }">
            <!-- 点击跳详情：push 进入并挂 ?from=（T02512），详情页返回时按它带回这里的筛选 -->
            <el-link type="primary" underline="hover" @click="goDetail(row.id)">{{ row.id }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="频道" :width="isCompact ? 100 : 120">
          <template #default="{ row }">
            <!-- channel_id 悬空（频道被删除）时显示占位，避免空白列 -->
            <el-tooltip
              v-if="row.channel_name"
              :content="row.channel_name"
              placement="top"
              :show-after="300"
            >
              <el-tag size="small" type="info" class="channel-tag">{{ row.channel_name }}</el-tag>
            </el-tooltip>
            <span v-else class="text-muted">默认</span>
          </template>
        </el-table-column>
        <el-table-column prop="episode_date" label="节目日期" :width="isCompact ? 110 : 110" />
        <el-table-column v-if="!isCompact" prop="source" label="来源" width="64">
          <template #default="{ row }">
            <el-tag size="small" :type="enumTagType(WORKFLOW_SOURCE, row.source)">
              {{ enumLabel(WORKFLOW_SOURCE, row.source, '-') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" :width="isCompact ? 64 : 72">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <!-- 进度列：6 个阶段状态灯可视化，点击 failed 灯可看错误详情 -->
        <el-table-column label="进度" min-width="220">
          <template #default="{ row }">
            <WorkflowProgressIndicator
              :steps="row.steps_summary"
              :workflow-status="row.status"
              compact
            />
          </template>
        </el-table-column>
        <el-table-column v-if="!isCompact" label="开始时间" width="170">
          <template #default="{ row }">{{ formatTime(row.started_at) }}</template>
        </el-table-column>
        <el-table-column v-if="!isCompact" label="结束时间" width="170">
          <template #default="{ row }">{{ formatTime(row.finished_at) }}</template>
        </el-table-column>
        <template #empty>
          <!-- v-else 的占位 span 不能删：空 slot 会让 el-table 回落到默认「暂无数据」，
              首屏慢请求时就会在 loading 遮罩下透出假空态。 -->
          <el-empty
            v-if="!loading && !listError"
            :description="emptyDescription"
            :image-size="90"
          />
          <span v-else class="table-empty-placeholder" aria-hidden="true" />
        </template>
      </el-table>

      <!-- 分页：首屏加载中还没有 total，不显示「共 0 条」误导用户 -->
      <div v-if="!loading || list.length > 0" class="pagination">
        <!-- 分页事件用箭头函数绑定：el-pagination 会把新的 size/page 作为实参传进来，
             直接写 loadList 等于 loadList(20)——第一参是 silent，翻页/改页长会被当成
             静默轮询（不显示遮罩、跳过页码修正，T02512 之后还会漏掉 URL 回写） -->
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="PAGE_SIZE_OPTIONS"
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
          @current-change="() => loadList()"
        />
      </div>
    </el-card>

    <!-- 全频道触发结果对话框：统计概览 + 三类详情 Tab + 失败重试 -->
    <el-dialog
      v-model="triggerAllDialogVisible"
      title="全频道触发结果"
      width="720px"
      :close-on-click-modal="false"
    >
      <div v-if="triggerAllResult" class="trigger-all-result">
        <!-- 统计概览：四个色块直观展示触发结果分布 -->
        <div class="result-summary">
          <div class="stat-item">
            <span class="stat-value">{{ triggerAllResult.total }}</span>
            <span class="stat-label">总频道数</span>
          </div>
          <div class="stat-item stat-success">
            <span class="stat-value">{{ triggerAllResult.triggered.length }}</span>
            <span class="stat-label">成功触发</span>
          </div>
          <div class="stat-item stat-info">
            <span class="stat-value">{{ triggerAllResult.skipped.length }}</span>
            <span class="stat-label">已跳过</span>
          </div>
          <div class="stat-item stat-danger">
            <span class="stat-value">{{ triggerAllResult.failed.length }}</span>
            <span class="stat-label">失败</span>
          </div>
        </div>
        <!-- 详情列表：按成功/跳过/失败分 Tab 展示 -->
        <el-tabs>
          <el-tab-pane :label="`成功 (${triggerAllResult.triggered.length})`">
            <el-table :data="triggerAllResult.triggered" size="small" max-height="280">
              <el-table-column prop="channel_name" label="频道" width="180" />
              <el-table-column prop="workflow_id" label="工作流 ID" min-width="160" show-overflow-tooltip />
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="`跳过 (${triggerAllResult.skipped.length})`">
            <el-table :data="triggerAllResult.skipped" size="small" max-height="280">
              <el-table-column prop="channel_name" label="频道" width="180" />
              <el-table-column prop="reason" label="跳过原因" min-width="200" show-overflow-tooltip />
            </el-table>
          </el-tab-pane>
          <el-tab-pane :label="`失败 (${triggerAllResult.failed.length})`">
            <el-table :data="triggerAllResult.failed" size="small" max-height="280">
              <el-table-column prop="channel_name" label="频道" width="180" />
              <el-table-column prop="error" label="错误信息" min-width="240" show-overflow-tooltip />
            </el-table>
            <!-- 失败重试：仅在有失败频道时显示 -->
            <div v-if="triggerAllResult.failed.length > 0" class="retry-bar">
              <IconButton
                type="warning"
                :loading="retrying"
                :icon="Refresh"
                label="重试失败频道"
                desc="重新触发本次全频道启动中失败的频道"
                @click="retryFailedChannels"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
      <template #footer>
        <IconButton :icon="Close" label="关闭" desc="关闭结果对话框" @click="triggerAllDialogVisible = false" />
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from '../../utils/message'
import { VideoPlay, Delete, Refresh, RefreshLeft, Close } from '@element-plus/icons-vue'
import { useUserStore } from '../../stores/user'
import api from '../../api'
import { listChannels } from '../../api/channels'
import { triggerAllWorkflows, triggerWorkflow, batchDeletePreview } from '../../api/workflow'
import { dangerConfirm } from '../../utils/dangerConfirm'
import { subscribe, broadcastLocal } from '../../utils/sse'
import { cleanupLoadingMasks } from '../../utils/window-guard'
import { formatTime } from '../../utils/format'
import {
  WORKFLOW_STATUS,
  WORKFLOW_SOURCE,
  enumLabel,
  enumTagType,
  enumOptions,
} from '../../constants/enums'
import WorkflowProgressIndicator from './components/WorkflowProgressIndicator.vue'
import ListLoadError from '../../components/ListLoadError.vue'
import FeedHealthBanner from '../../components/FeedHealthBanner.vue'
import { useFeedHealth } from '../../composables/useFeedHealth'
import { useUrlState } from '../../composables/useUrlState'
import { detailLocation } from '../../utils/urlState'
import { PAGE_SIZE_OPTIONS, MAX_PAGE_SIZE, clampPageSize } from '../../constants/pagination'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const triggering = ref(false)
// 跳过爬虫开关：文档/手动选题场景素材已入库，从 rewrite 开始（默认关闭）
const skipCrawl = ref(false)
const deleting = ref(false)
// 全频道触发相关状态
const triggeringAll = ref(false)
const triggerAllDialogVisible = ref(false)
const triggerAllResult = ref(null)
const retrying = ref(false)
const list = ref([])
const total = ref(0)
// T02496（FR-UX-302）：非空即「这次请求没成功」，页面据此显示错误态而非空态
const listError = ref('')
const retryingList = ref(false)
// T02516（FR-UX-702）：SSE 状态 + 轮询成败的统一记账。
// onRefresh 复用 loadList()（非 silent、用户主动触发），不新增定时器——NFR-UX-03。
const feed = useFeedHealth({ onRefresh: () => loadList() })
const page = ref(1)
const size = ref(20)
// 1440 下当前 9 列合计 1318px，但内容区只有 1130px；结束时间被横向滚动藏掉。
// 收窄为可容纳的列宽，并在 <1380px 时折叠「来源/开始/结束时间」，优先保住
// ID、频道、日期、状态、进度这五类监控信息。
const isCompact = ref(typeof window !== 'undefined' && window.innerWidth < 1380)
const showListTable = computed(() => !listError.value || list.value.length > 0)

// 多选状态：selectedRows 保存选中行，tableRef 用于清除选中
const selectedRows = ref([])
const tableRef = ref(null)

// 查询条件：四项均可空，空时不传给后端（退化为不限制）
const channels = ref([])
const filterChannelId = ref(null)
const filterEpisodeDate = ref(null)
const filterStatus = ref(null)
const filterSource = ref(null)

const hasActiveFilters = computed(() =>
  filterChannelId.value !== null ||
  Boolean(filterEpisodeDate.value) ||
  Boolean(filterStatus.value) ||
  Boolean(filterSource.value)
)
const emptyDescription = computed(() =>
  hasActiveFilters.value ? '当前筛选条件下暂无工作流' : '暂无工作流'
)

/**
 * 筛选与分页写入 URL（T02512 / FR-UX-603「返回时保留来源筛选」）
 *
 * 详情页的「返回」必须带着这里的筛选回去，而 `router.back()` 只能回到那个**地址**，
 * 地址里没有筛选时列表一挂载就把四个下拉重置成空——用户从「来源=定时 / 状态=失败」的
 * 详情返回，看到的却是全量列表。所以筛选先上地址栏，返回才谈得上"保留"。
 *
 * 键名与后端参数对齐（channel_id/episode_date/status/source/page/size 去掉前缀），
 * 白名单从共享字典 `enumOptions(...)` 派生，本页不再另写一份枚举（FR-UX-405 / validate:nav 门禁）。
 * 默认值取 `null`（= 未筛选），等于默认值不写地址，`/workflows` 仍然是干净可读的。
 */
const URL_SPECS = {
  page: { default: 1, type: 'int', min: 1 },
  // size.max 收在 100（NFR-UX-03）：后端 list_workflows 是 `Query(20, ge=1, le=100)`，
  // 越界不是「被静默钳回」而是 RequestValidationError → HTTP 400（core/exceptions.py:70），
  // 少一个 max 就等于把深链变成必失败的请求
  size: { default: 20, type: 'int', min: 1, max: MAX_PAGE_SIZE },
  channel_id: { default: null, type: 'int', min: 1 },
  episode_date: { default: null, type: 'string', pattern: '^\\d{4}-\\d{2}-\\d{2}$' },
  status: { default: null, enum: enumOptions(WORKFLOW_STATUS).map((o) => o.value) },
  source: { default: null, enum: enumOptions(WORKFLOW_SOURCE).map((o) => o.value) },
}
const urlState = useUrlState(URL_SPECS, () => ({
  page: page.value,
  size: size.value,
  channel_id: filterChannelId.value,
  episode_date: filterEpisodeDate.value,
  status: filterStatus.value,
  source: filterSource.value,
}), { onExternalChange: applyFromUrl })

/** 被回落的非法参数（如 `?status=done`）：页内点名，不静默按空值渲染 */
const sizeClamp = ref(null)
const pageClamp = ref(null)
const invalidParams = computed(() => {
  const extra = [...urlState.invalid.value]
  if (sizeClamp.value) extra.push(sizeClamp.value)
  if (pageClamp.value) extra.push(pageClamp.value)
  return extra
})

/**
 * 把地址栏/内部 size 值收敛到本页可选档位（T02521 / NFR-UX-03，与 ReviewList 同一口径）。
 *
 * `?size=7` 过得了 `parseInteger`，但档位里没有 7：原样发请求就渲染出「7 行 +
 * 一个显示不出当前值的尺寸选择器」；`?size=999` 更糟，后端 `le=100` 直接判 400。
 * 这里就近取允许值并把校正记进 invalidParams，地址栏与界面最终一致。
 */
function resolveSize(raw) {
  const n = Number(raw)
  const clamped = clampPageSize(n, PAGE_SIZE_OPTIONS, 20)
  sizeClamp.value =
    Number.isFinite(n) && n > 0 && n !== clamped
      ? {
          key: 'size',
          raw: String(raw),
          reason: `不在可选尺寸 ${PAGE_SIZE_OPTIONS.join('/')} 中：已按 ${clamped} 处理`,
        }
      : null
  return clamped
}

/** 地址栏被外部改动（手改 / 前进后退 / 详情返回）时：灌回筛选并重载 */
function applyFromUrl(values) {
  const nextSize = resolveSize(values.size)
  const changed =
    values.page !== page.value ||
    nextSize !== size.value ||
    values.channel_id !== filterChannelId.value ||
    values.episode_date !== filterEpisodeDate.value ||
    values.status !== filterStatus.value ||
    values.source !== filterSource.value
  page.value = values.page
  size.value = nextSize
  filterChannelId.value = values.channel_id
  filterEpisodeDate.value = values.episode_date
  filterStatus.value = values.status
  filterSource.value = values.source
  if (changed) loadList()
}

async function loadChannels() {
  try {
    const data = await listChannels(false)
    channels.value = Array.isArray(data) ? data : (data.list || [])
  } catch {
    channels.value = []
  }
}

function handleFilterChange() {
  page.value = 1
  loadList()
}

/**
 * 改每页条数必须回到第 1 页。
 * 旧实现直接把新 size 发出去：第 9 页 × 100 条越界后先发一次空请求，
 * 再靠 loadList 的页码修正落到最后一页（实测请求 9→2，用户看到莫名跳页）。
 */
function handleSizeChange() {
  page.value = 1
  pageClamp.value = null
  loadList()
}

function resetFilters() {
  filterChannelId.value = null
  filterEpisodeDate.value = null
  filterStatus.value = null
  filterSource.value = null
  page.value = 1
  loadList()
}

// 状态/来源文案与标签色统一取 src/constants/enums.js（FR-UX-405 / T02504）：
// 此前本页与队列页、详情页各写一份映射，同一个 success 在列表叫「成功」、在队列叫「已完成」
const statusOptions = enumOptions(WORKFLOW_STATUS)
const sourceOptions = enumOptions(WORKFLOW_SOURCE)
function statusTagType(s) {
  return enumTagType(WORKFLOW_STATUS, s)
}
function statusLabel(s) {
  return enumLabel(WORKFLOW_STATUS, s)
}

// silent=true 时为轮询调用：不显示整表遮罩、不弹错误提示
// 实现进度字段局部刷新：仅更新数据，不触发 v-loading 整表卡死
// isPageCorrection=true 表示这一趟是「越界页码落到最后一页」的修正请求，
// 它必须**保留**上一趟记下的 pageClamp，否则告警会在修正成功后当场被抹掉
async function loadList(silent = false, isPageCorrection = false) {
  if (!silent) loading.value = true
  try {
    const params = { page: page.value, size: size.value }
    if (filterChannelId.value !== null) {
      params.channel_id = filterChannelId.value
    }
    if (filterEpisodeDate.value) {
      params.episode_date = filterEpisodeDate.value
    }
    if (filterStatus.value) {
      params.status = filterStatus.value
    }
    if (filterSource.value) {
      params.source = filterSource.value
    }
    const data = await api.get('/workflows', { params, silent })
    list.value = data.list || []
    total.value = data.total || 0
    listError.value = ''
    // 刷新成功即「数据新鲜度」的锚点，同时清掉失败计数（健康度条随之收起）
    feed.markPollSuccess()

    // 安全页码修正（T02521 / NFR-UX-03）：删除后当前页可能变空，深链 `?page=999`
    // 更是指向一个不存在的页。旧写法是 `page.value -= 1` 然后递归——每退一页发一次请求，
    // 而 el-pagination 会在这期间把 current-page 钳到 page-count 并触发 @current-change，
    // 两条路径交错实测产出 [999, 998, 5, 4] 这种页码序列（4 个请求、还落在倒数第二页）。
    // 现在按 total 一次落到**最后一页**：请求数从「页码差值」压到最多 1 次修正，
    // 且落点是用户真正想看的尾部数据。
    const maxPage = Math.max(1, Math.ceil((data.total || 0) / size.value))
    URL_SPECS.page.max = maxPage
    if (!silent && page.value > maxPage) {
      pageClamp.value = {
        key: 'page',
        raw: String(page.value),
        reason: `超过上限 ${maxPage}：已落到最后一页`,
      }
      page.value = maxPage
      await loadList(false, true)
      return
    }
    // 页码本来就在范围内（只有第一轮能判定）：清掉上一轮的越界提示，
    // 否则正常翻页后「参数已修正」的告警会一直挂着。不能无条件清——钳制后的第二轮
    // 就在范围内，会当场抹掉刚记下的那条（ReviewList 实测踩过）。
    if (!silent && !isPageCorrection) pageClamp.value = null
    // 地址栏跟着当前筛选走（等于默认值的参数会被省略，静默轮询时值没变也不会产生 replace）
    if (!silent) urlState.pushToUrl()

    // 根据最新列表状态启停轮询：有活跃工作流时启动，全部终态时停止
    startPollingIfNeeded()
  } catch (e) {
    // E1：此前只有 try/finally 没有 catch，异常直接冒泡——
    // silent 轮询时打断轮询链，首屏时留下「暂无工作流」的空态误导。
    // 拦截器已弹过一次 toast，这里只落页内错误态，不重复弹。
    listError.value = e?.message || '工作流列表加载失败'
    // 只有后台轮询失败才记到健康度条：非 silent 的加载/刷新失败已经由 ListLoadError
    // 明确表达，再记一次会让首屏或手动刷新同时出现「自动刷新失败」+「加载失败」两条，
    // 且把用户主动刷新误称为自动刷新。
    if (silent) feed.markPollFailure(e)
  } finally {
    if (!silent) loading.value = false
  }
}

// 错误态与「刷新」按钮共用：重试期间按钮转圈，成功后错误提示自动消失
async function retryLoadList() {
  retryingList.value = true
  try {
    await loadList()
  } finally {
    retryingList.value = false
  }
}

async function handleTrigger() {
  // 若已选择频道筛选，触发时携带频道 ID，rewrite 步骤据此读取频道级提示词
  const channelId = filterChannelId.value
  // T02596：触发会立即入队并消耗改写/合成资源，按统一口径写清对象、范围与不可撤回后果
  const channelName = channels.value.find((c) => String(c.id) === String(channelId))?.name
  const skip = skipCrawl.value
  const ok = await dangerConfirm({
    action: '触发工作流',
    target: channelName ? `频道「${channelName}」` : '未选频道（使用默认提示词）',
    scope: `工作流运行 1 次（${skip ? '跳过爬虫，从改写开始' : '包含爬虫采集'}）`,
    lines: [
      skip ? '使用频道级提示词，素材取自已入库内容。' : '将使用频道级提示词生成语音新闻。',
      ...(channelName ? [] : ['未选频道时素材与提示词都走默认配置，可能因无素材失败。']),
    ],
    irreversible: '触发无法撤回：运行会继续执行并消耗 LLM/语音合成资源，产出可在工作流侧删除。',
    confirmLabel: '确认触发',
  })
  if (!ok) return
  triggering.value = true
  try {
    const data = await triggerWorkflow(channelId, { skipCrawl: skip })
    ElMessage.success(`已触发，工作流 ID: ${data.workflow_id}`)
    // 触发成功后复位「跳过爬虫」开关，避免跨触发误触（尤其新闻频道）
    skipCrawl.value = false
    page.value = 1
    await loadList()
  } finally {
    triggering.value = false
  }
}

async function handleTriggerAll() {
  // T02596：全频道启动影响面大，确认框点名频道数与跳过规则
  const active = channels.value.filter((c) => c.is_active !== 0 && c.is_active !== false)
  const ok = await dangerConfirm({
    action: '全频道启动工作流',
    target: `全部活跃频道（${active.length} 个）`,
    scope: `工作流运行最多 ${active.length} 次（当日已有运行中的频道自动跳过）`,
    lines: ['失败频道可在结果对话框中逐个重试。'],
    irreversible: '启动无法整体撤回：已开始的运行会继续执行并消耗合成资源，产出可在工作流侧删除。',
    confirmLabel: '确认启动',
  })
  if (!ok) return

  triggeringAll.value = true
  try {
    const data = await triggerAllWorkflows()
    triggerAllResult.value = data
    triggerAllDialogVisible.value = true

    // 有触发成功时刷新列表，让用户看到新创建的工作流
    if (data.triggered.length > 0) {
      page.value = 1
      await loadList()
    }

    ElMessage.success(
      `触发完成：成功 ${data.triggered.length} | 跳过 ${data.skipped.length} | 失败 ${data.failed.length}`
    )
  } finally {
    triggeringAll.value = false
  }
}

async function retryFailedChannels() {
  if (!triggerAllResult.value || triggerAllResult.value.failed.length === 0) return

  retrying.value = true
  try {
    const failedList = triggerAllResult.value.failed
    // 并发重试所有失败频道：与全频道触发一致，trigger_workflow 仅入队不阻塞。
    // silent：每个频道的失败原因已经回填进下面的对话框，拦截器再各弹一条只会刷屏。
    const retryResults = await Promise.allSettled(
      failedList.map((ch) => triggerWorkflow(ch.channel_id, { silent: true }))
    )

    // 分类重试结果：成功的移到 triggered，仍失败的更新 error 信息
    const newTriggered = []
    const stillFailed = []
    retryResults.forEach((result, idx) => {
      if (result.status === 'fulfilled') {
        newTriggered.push({
          channel_id: failedList[idx].channel_id,
          channel_name: failedList[idx].channel_name,
          workflow_id: result.value.workflow_id,
        })
      } else {
        stillFailed.push({
          ...failedList[idx],
          error: result.reason?.message || '重试失败',
        })
      }
    })

    triggerAllResult.value = {
      ...triggerAllResult.value,
      triggered: [...triggerAllResult.value.triggered, ...newTriggered],
      failed: stillFailed,
    }

    if (newTriggered.length > 0) {
      ElMessage.success(`重试成功 ${newTriggered.length} 个频道`)
      page.value = 1
      await loadList()
    } else if (stillFailed.length > 0) {
      ElMessage.error(`重试失败 ${stillFailed.length} 个频道`)
    }
  } finally {
    retrying.value = false
  }
}

function handleSelectionChange(rows) {
  // el-table 的 selection-change 事件：rows 是当前选中行数组
  selectedRows.value = rows
}

async function handleBatchDelete() {
  const ids = selectedRows.value.map((r) => r.id)
  if (ids.length === 0) return

  // T02596：确认框的影响条数必须来自服务端真实级联计数，而不是前端选中的行数——
  // 「选中 3 个」低估了它连带删掉的稿件/审核/节目/播放记录。预览失败不得降级成
  // 一句空泛的「不可恢复」，直接禁止提交（与频道删除 C10 同一口径）。
  let pv = null
  try {
    pv = await batchDeletePreview(ids, { silent: true })
  } catch (e) {
    ElMessage.error(`无法获取删除影响面预览，已禁止删除：${e?.message || '请重试'}`)
    return
  }
  const ok = await dangerConfirm({
    action: '批量删除工作流',
    target: `${ids.length} 个工作流`,
    scope: `稿件 ${pv.scripts} 篇 / 审核 ${pv.reviews} 条 / 节目 ${pv.episodes} 个 / 播放记录 ${pv.play_logs} 条`,
    lines: [
      `· 工作流步骤 ${pv.workflow_steps} 条、自动审批统计 ${pv.auto_review_stats} 条随工作流一并删除；`,
      `· 播放进度 ${pv.play_progress} 条、评论 ${pv.comments} 条、收藏 ${pv.favorites} 条随节目一并删除；`,
      `· 素材 ${pv.materials_retained} 条不删除，重置为待处理状态（workflow_id 置空，可被后续工作流复用）。`,
    ],
    irreversible: '此操作不可撤销：稿件/审核/节目/播放记录随之删除，SQLite 无回收站，只能靠事先备份还原。',
    confirmWord: 'DELETE',
    confirmLabel: '确定删除',
  })
  if (!ok) return

  deleting.value = true
  try {
    const data = await api.post('/workflows/batch-delete', { workflow_ids: ids })
    const deletedCount = data.deleted?.length || ids.length
    ElMessage.success(`已删除 ${deletedCount} 个工作流`)

    // 重置选中状态：避免删除后 selectedRows 仍引用已删记录
    tableRef.value?.clearSelection()
    selectedRows.value = []

    // 刷新列表：删除后总数减少，可能需要页码修正
    await loadList()
  } finally {
    deleting.value = false
  }
}

function goDetail(id) {
  // T02512：把当前地址（含筛选/分页）挂到 ?from=，详情页返回时原样带回来
  router.push(detailLocation(route.fullPath, `/workflows/${id}`))
}

let unsubscribeSse = null
let unsubscribeLocalDelete = null
function setupSSE() {
  const eventTypes = [
    'workflow.started', 'workflow.completed', 'workflow.failed',
    'workflow.step.completed', 'workflow.step.failed',
  ]
  const handlers = eventTypes.map((type) =>
    subscribe(type, () => {
      // SSE 事件触发时使用 silent 刷新：不显示整表遮罩，不弹错误提示
      if (!document.hidden) loadList(true)
    })
  )
  unsubscribeLocalDelete = subscribe('local.workflow.deleted', () => {
    if (!document.hidden) loadList(true)
  })
  unsubscribeSse = () => {
    handlers.forEach((fn) => fn())
    if (unsubscribeLocalDelete) unsubscribeLocalDelete()
  }
}

// ===== 轮询兜底：SSE 断连或漏事件时仍能感知工作流状态变化 =====
// 仅当列表中存在 running/queued 工作流时启动 5s 轮询，全部终态时停止
// 避免无工作流运行时持续轮询浪费资源
// 轮询使用 silent 模式：不显示 v-loading 整表遮罩，避免遮罩残留导致"卡死"
// 仅更新 list 数据 + row-key + reserve-selection 自动保留勾选状态
let pollTimer = null
const RUNNING_STATUSES = new Set(['running', 'queued'])

function hasActiveWorkflow() {
  return list.value.some((w) => RUNNING_STATUSES.has(w.status))
}

function startPollingIfNeeded() {
  if (pollTimer && !hasActiveWorkflow()) {
    // 已无活跃工作流，停止轮询
    clearInterval(pollTimer)
    pollTimer = null
    return
  }
  if (!pollTimer && hasActiveWorkflow()) {
    // 有活跃工作流，启动 5s 轮询（silent=true 局部刷新）
    pollTimer = setInterval(() => {
      if (!document.hidden) loadList(true)
    }, 5000)
  }
}

// 页面恢复可见时立即刷新：弥补隐藏期间错过的 SSE 事件
// SSE 在页面隐藏时会断开（sse.js 的 visibilitychange 处理），
// 恢复可见后重连前的状态变化无法感知，需主动刷新一次
//
// 修复遮罩残留：页面最小化时浏览器暂停 CSS transition 和 setTimeout，
// Element Plus v-loading 指令的 mask 隐藏流程不执行，DOM 永久残留。
// 之前用 toggle (true→nextTick→false) 修复不可靠：值未变化时 watch 不触发，
// transitionend 不触发，setTimeout 被 throttle。改为直接调用
// cleanupLoadingMasks() 强制从 DOM 移除残留 mask，不依赖任何时序。
function handleVisibilityChange() {
  if (!document.hidden) {
    // 强制重置 Vue 状态：覆盖残留的 loading=true 情况
    loading.value = false
    triggering.value = false
    deleting.value = false
    triggeringAll.value = false
    retrying.value = false
    // 直接清理所有残留 mask（包括当前页面外的，保持全局一致性）
    cleanupLoadingMasks()
    // rAF 等待浏览器完成一帧渲染后加载新数据，确保 mask 清理后立即重建数据
    // 使用 silent=true：避免恢复可见时立即触发整表遮罩，造成"卡死"观感
    // reserve-selection 会自动保留勾选状态，无需担心丢失
    requestAnimationFrame(() => {
      loadList(true)
      startPollingIfNeeded()
    })
  }
}

function handleResize() {
  isCompact.value = window.innerWidth < 1380
}

onMounted(() => {
  handleResize()
  // 兜底：进入页面时清理可能的残留 mask（来自其他页面的最小化过程）
  cleanupLoadingMasks()
  // 深链优先：地址上有筛选/分页就先按地址起（详情页返回、分享链接、刷新都走这条路），
  // 非法值由 readUrlState 回落并记进 invalidParams
  const v = urlState.readFromUrl()
  page.value = v.page
  size.value = resolveSize(v.size)
  filterChannelId.value = v.channel_id
  filterEpisodeDate.value = v.episode_date
  filterStatus.value = v.status
  filterSource.value = v.source
  // loadList 内部会调用 startPollingIfNeeded，无需在此额外调用
  loadList()
  loadChannels()
  setupSSE()
  window.addEventListener('resize', handleResize)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
  if (unsubscribeSse) unsubscribeSse()
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.workflow-list {
  .top-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 16px;
    flex-wrap: wrap;
    gap: 12px;

    .filter-bar {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }

    .top-actions {
      display: flex;
      align-items: center;
      gap: 8px;

      // 跳过爬虫开关：与按钮同高对齐，标签用次要文字色
      .skip-crawl-switch {
        display: inline-flex;
        align-items: center;
        gap: 6px;
        font-size: 13px;
        color: $color-text-secondary;
        user-select: none;

        .switch-label {
          white-space: nowrap;
        }
      }

      .trigger-all-wrap,
      .trigger-one-wrap,
      .batch-delete-wrap {
        display: inline-flex;
      }

      // 浅绿底 + 白图标实测仅 1.34:1，白图标几乎消失。改为深绿底 + 白字；
      // 同时「全频道启动 / 手动触发 / 批量删除」三个图标按钮都带可见文字。
      .trigger-all-wrap :deep(.el-button:not(.is-disabled)) {
        --el-button-bg-color: var(--solid-success);
        --el-button-border-color: var(--solid-success);
        --el-button-text-color: var(--on-solid);
        --el-button-hover-bg-color: color-mix(in srgb, var(--solid-success) 85%, #000);
        --el-button-hover-border-color: color-mix(in srgb, var(--solid-success) 85%, #000);
        --el-button-hover-text-color: var(--on-solid);
        --el-button-active-bg-color: color-mix(in srgb, var(--solid-success) 78%, #000);
        --el-button-active-border-color: color-mix(in srgb, var(--solid-success) 78%, #000);
        --el-button-active-text-color: var(--on-solid);
      }

      .trigger-one-wrap :deep(.el-button:not(.is-disabled)) {
        // 浅薄荷底上 14px 文字需 4.5:1：主题的 --on-primary(#2D6B5F) 只有 3.4:1，
        // 这里用更深的青绿，实测 6.3:1。
        color: #123c35 !important;
        --el-button-text-color: #123c35;
        --el-button-hover-text-color: #123c35;
        --el-button-active-text-color: #123c35;
      }

      .batch-delete-wrap :deep(.el-button:not(.is-disabled)) {
        --el-button-bg-color: var(--text-danger-strong);
        --el-button-border-color: var(--text-danger-strong);
        --el-button-text-color: var(--on-solid);
        --el-button-hover-bg-color: color-mix(in srgb, var(--text-danger-strong) 85%, #000);
        --el-button-hover-border-color: color-mix(in srgb, var(--text-danger-strong) 85%, #000);
        --el-button-hover-text-color: var(--on-solid);
        --el-button-active-bg-color: color-mix(in srgb, var(--text-danger-strong) 78%, #000);
        --el-button-active-border-color: color-mix(in srgb, var(--text-danger-strong) 78%, #000);
        --el-button-active-text-color: var(--on-solid);
      }
    }

    // 选中计数：与按钮区分，用次要文字色避免抢眼
    .selected-count {
      font-size: 13px;
      color: $color-text-secondary;
    }
  }

  // 频道悬空时的占位文字：弱化显示，与有值时形成视觉对比
  .text-muted {
    font-size: 13px;
    color: $color-text-secondary;
  }

  // 频道名可能很长（如「银行从业资格考试课堂」），在窄列里用省略号 + Tooltip，
  // 不能让 el-tag 被表格单元格直接裁掉半个字。
  .channel-tag {
    display: inline-block;
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    vertical-align: middle;
  }

  .pagination {
    display: flex;
    justify-content: flex-end;
    margin-top: 16px;
  }

  // 加载中 / 错误态下占住空表区域，避免空 slot 回落到 el-table 默认「暂无数据」
  .table-empty-placeholder {
    display: block;
    min-height: 112px;
  }
}
</style>

<!-- 非 scoped：el-dialog 默认 teleport 到 body，scoped 样式无法穿透 -->
<style lang="scss">
.trigger-all-result {
  .result-summary {
    display: flex;
    justify-content: space-around;
    margin-bottom: 20px;
    padding: 20px 16px;
    background: var(--el-fill-color-light);
    border-radius: 8px;

    .stat-item {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 4px;

      .stat-value {
        font-size: 28px;
        font-weight: 600;
        color: var(--el-text-color-primary);
        line-height: 1.2;
      }

      .stat-label {
        font-size: 13px;
        color: var(--el-text-color-secondary);
      }

      &.stat-success .stat-value { color: var(--el-color-success); }
      &.stat-info .stat-value { color: var(--el-color-info); }
      &.stat-danger .stat-value { color: var(--el-color-danger); }
    }
  }

  .retry-bar {
    margin-top: 12px;
    text-align: right;
  }
}
</style>
