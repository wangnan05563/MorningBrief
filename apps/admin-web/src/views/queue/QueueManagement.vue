<template>
  <div data-guide="queue-page" class="page-container queue-management">
    <!-- 顶部统计卡片：4 种状态计数，左边框色区分；文案取自枚举字典（T02504）
         统计接口失败时显示「—」而不是 0：0 会被误读成「队列真的空了」 -->
    <el-alert
      v-if="statsError"
      type="warning"
      :closable="false"
      show-icon
      title="队列统计加载失败"
      description="上方统计数字暂不可用；任务列表仍独立刷新，系统会在下一轮轮询中重试。"
    />
    <el-row :gutter="16" class="stats-row">
      <el-col v-for="c in STAT_CARDS" :key="c.key" :span="6">
        <el-card shadow="never" class="stat-card" :class="`stat-${c.key}`">
          <div class="stat-label">{{ c.label }}</div>
          <div class="stat-value">{{ stats?.[c.key] ?? '—' }}</div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 地址栏带来的非法 / 越界参数已按规则修正，这里如实点名（T02764）：
         `?page=abc` 回落到第 1 页、`?size=7` 就近取档位、`?page=999` 落到最后一页，
         若不提示，用户会以为分享出去的链接原样生效了 -->
    <el-alert
      v-if="invalidParams.length"
      data-guide="queue-url-corrected"
      type="warning"
      :closable="false"
      show-icon
      :title="`链接里的参数已修正：${invalidParams.map((p) => p.key).join('、')}`"
      :description="invalidParams.map((p) => `${p.key}=${p.raw}（${p.reason}）`).join('；')"
    />

    <!-- 配置面板：模式 + 并发数（仅并行模式显示） -->
    <el-card shadow="never" class="config-panel glass">
      <!-- T02594（FR-UX-104）：加载失败必须说出来，不能让默认值冒充已加载配置 -->
      <ConfigLoadError
        :visible="configError"
        :message="configErrorMsg"
        :retrying="configRetrying"
        @retry="retryLoad"
      />
      <div class="config-row">
        <span class="config-label">执行模式</span>
        <el-radio-group
          v-model="config.mode"
          aria-label="执行模式"
          :disabled="!canOperate || !configReady"
        >
          <el-radio value="serial">串行</el-radio>
          <el-radio value="parallel">并行</el-radio>
        </el-radio-group>
        <template v-if="config.mode === 'parallel'">
          <span class="config-label">并发数</span>
          <el-slider
            v-model="config.concurrency"
            :min="1"
            :max="5"
            class="concurrency-slider"
            :class="{ 'is-readonly': !canOperate || !configReady }"
            aria-label="并发数"
            :disabled="!canOperate || !configReady"
          />
          <span class="config-value">{{ config.concurrency }}</span>
        </template>
        <span v-if="!canOperate" class="config-readonly">仅管理员可修改</span>
        <IconButton
          v-if="canOperate"
          type="primary"
          :loading="savingConfig"
          :disabled="!configReady"
          :icon="Check"
          label="保存配置"
          desc="保存执行模式与并发数配置"
          @click="saveConfig"
        />
      </div>
    </el-card>

    <!-- 筛选区 -->
    <el-card shadow="never" class="filter-panel">
      <el-row :gutter="16">
        <el-col :span="6">
          <el-select
            v-model="filter.status"
            placeholder="状态筛选"
            clearable
            aria-label="按状态筛选任务"
            style="width: 100%"
            @change="handleFilterChange"
          >
            <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-col>
        <el-col :span="6">
          <el-select
            v-model="filter.channel_id"
            placeholder="频道筛选"
            clearable
            aria-label="按频道筛选任务"
            style="width: 100%"
            @change="handleFilterChange"
          >
            <el-option v-for="c in channels" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-col>
        <el-col :span="6">
          <el-select
            v-model="filter.priority"
            placeholder="优先级筛选"
            clearable
            aria-label="按优先级筛选任务"
            style="width: 100%"
            @change="handleFilterChange"
          >
            <el-option v-for="p in priorityOptions" :key="p" :label="`优先级 ${p}`" :value="p" />
          </el-select>
        </el-col>
        <!-- 批量删除：仅 admin 可见，未选中时禁用；选中时显示计数 -->
        <el-col :span="6" class="batch-delete-col" v-if="canOperate">
          <IconButton
            type="danger"
            :disabled="selectedRows.length === 0 || deleting"
            :loading="deleting"
            :icon="Delete"
            label="批量删除"
            desc="删除选中的任务及其关联记录"
            @click="handleBatchDelete"
          />
          <span v-if="selectedRows.length > 0" class="selected-count">
            已选 {{ selectedRows.length }} 项
          </span>
        </el-col>
      </el-row>
    </el-card>

    <!-- 任务表格 -->
    <el-card shadow="never">
      <!-- T02496（FR-UX-302）：请求失败必须与「真的没有队列任务」区分开 -->
      <ListLoadError
        v-if="listError"
        :message="listError"
        :retrying="retryingList"
        :stale="tasks.length > 0"
        @retry="retryLoadTasks"
      />
      <el-table data-guide="queue-table"
        ref="tableRef"
        :data="tasks"
        row-key="id"
        v-loading="loading"
        stripe
        :default-sort="defaultSort"
        @sort-change="handleSortChange"
        @selection-change="handleSelectionChange"
      >
        <!-- 多选列：row-key + reserve-selection 保证轮询刷新后勾选状态按 id 保留；
             running/queued 由后端拒绝批量删除，直接禁选，避免先勾选再被整体回滚 -->
        <el-table-column type="selection" width="48" :reserve-selection="true" :selectable="canSelectRow" />
        <el-table-column prop="channel_name" label="频道" min-width="120" sortable="custom" show-overflow-tooltip />
        <el-table-column prop="priority" label="优先级" width="90" sortable="custom" />
        <el-table-column prop="status" label="状态" width="100" sortable="custom">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="started_at" label="开始时间" min-width="170" sortable="custom">
          <template #default="{ row }">{{ formatTime(row.started_at) }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="120">
          <template #default="{ row }">{{ formatTaskDuration(row) }}</template>
        </el-table-column>
        <!-- 失败原因不再只藏在列表行字段里：运维不必逐条打开详情或跳工作流监控才能看见 -->
        <el-table-column prop="error" label="错误信息" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span :class="{ 'error-text--empty': !row.error }">{{ row.error || '—' }}</span>
          </template>
        </el-table-column>
        <!-- 操作列：admin 可执行取消/改优先级/重试，operator 只能查看详情；T00894 右侧冻结 -->
        <el-table-column v-if="canOperate" label="操作" width="300" fixed="right">
          <template #default="{ row }">
            <IconButton
              v-if="row.status === 'queued'"
              size="small"
              type="danger"
              :loading="cancelingIds.has(row.id)"
              :icon="Close"
              label="取消"
              desc="取消该任务"
              @click="handleCancel(row)"
            />
            <!-- 只有排队中的任务能改优先级：后端对 success/failed 直接 400，
                 旧版给每一行都挂这个按钮，点下去只会得到一个失败提示 -->
            <el-popover
              v-if="row.status === 'queued'"
              trigger="click"
              width="240"
              placement="top"
              @show="editingPriority = row.priority"
            >
              <!-- T00812：popover reference 与内部按钮关闭 Tooltip，避免悬浮提示与弹层/下拉同时弹出、阻断 popover 触发 -->
              <template #reference>
                <IconButton size="small" type="warning" :loading="priorityIds.has(row.id)" :icon="Edit" label="改优先级" desc="修改该任务的优先级" :tooltip="false" />
              </template>
              <div class="priority-popover">
                <el-input-number v-model="editingPriority" :min="0" :max="10" aria-label="新优先级" />
                <IconButton size="small" type="primary" :loading="priorityIds.has(row.id)" :icon="Check" label="确定" desc="应用新的优先级" :tooltip="false" @click="handlePriority(row)" />
              </div>
            </el-popover>
            <IconButton
              v-if="row.status === 'failed'"
              size="small"
              type="primary"
              :loading="retryingIds.has(row.id)"
              :icon="Refresh"
              label="重试"
              desc="从失败步骤断点续跑该任务"
              @click="handleRetry(row)"
            />
            <IconButton size="small" :icon="View" label="详情" desc="查看任务详情" @click="openDetail(row)" />
          </template>
        </el-table-column>
        <el-table-column v-else label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <IconButton size="small" :icon="View" label="详情" desc="查看任务详情" @click="openDetail(row)" />
          </template>
        </el-table-column>
        <!-- 失败态由表上方 ListLoadError 承担：请求没成功时不能谎报「暂无队列任务」 -->
        <template #empty>
          <el-empty v-if="!listError" description="暂无队列任务" :image-size="90" />
        </template>
      </el-table>

      <div class="pagination">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="PAGE_SIZE_OPTIONS"
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
          @current-change="handlePageChange"
        />
      </div>
    </el-card>

    <!-- 详情抽屉：基础信息 + 失败原因 + 步骤时间线。列表接口不含 steps，
         打开时必须再拉一次 /workflows/{id}，否则抽屉会永远显示「暂无步骤数据」 -->
    <el-drawer v-model="detailVisible" title="任务详情" size="480px">
      <div
        v-if="currentTask"
        v-loading="detailLoading"
        class="task-detail"
        element-loading-text="正在加载任务详情…"
      >
        <el-alert
          v-if="currentTask.error"
          class="task-error"
          type="error"
          :closable="false"
          show-icon
          title="失败原因"
        >
          <div class="task-error__text">{{ currentTask.error }}</div>
        </el-alert>

        <el-descriptions :column="1" border>
          <el-descriptions-item label="任务 ID">{{ currentTask.id }}</el-descriptions-item>
          <el-descriptions-item label="频道">{{ currentTask.channel_name }}</el-descriptions-item>
          <el-descriptions-item label="优先级">{{ currentTask.priority }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="statusTagType(currentTask.status)">{{ statusLabel(currentTask.status) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="开始时间">{{ formatTime(currentTask.started_at) }}</el-descriptions-item>
          <el-descriptions-item label="结束时间">{{ formatTime(currentTask.finished_at) }}</el-descriptions-item>
          <el-descriptions-item label="耗时">{{ formatTaskDuration(currentTask) }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="steps-title">
          步骤时间线
          <span v-if="detailTimeline.length" class="steps-progress">
            已执行 {{ detailExecutedCount }} / {{ detailTimeline.length }} 步
          </span>
        </h4>
        <ListLoadError
          v-if="detailError"
          :message="detailError"
          :retrying="detailLoading"
          @retry="loadDetail(currentTask.id)"
        />
        <el-timeline v-else-if="detailTimeline.length">
          <el-timeline-item
            v-for="(step, i) in detailTimeline"
            :key="`${step.name}-${i}`"
            :type="stepStatusType(step.status)"
          >
            <div class="step-name">{{ enumLabel(WORKFLOW_STEP_NAME, step.name) }}</div>
            <div class="step-status">
              <el-tag size="small" :type="stepStatusType(step.status)">{{ stepStatusLabel(step.status) }}</el-tag>
            </div>
            <div v-if="step.started_at" class="step-time">
              {{ formatTime(step.started_at) }} ~ {{ step.finished_at ? formatTime(step.finished_at) : '进行中' }}
              <span v-if="formatTaskDuration(step) !== '-'" class="step-duration">（{{ formatTaskDuration(step) }}）</span>
            </div>
            <div v-if="step.retry_count" class="step-meta">重试次数 {{ step.retry_count }}</div>
            <div v-if="step.error" class="step-error">{{ step.error }}</div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else-if="!detailLoading" description="暂无步骤数据" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
defineOptions({ name: 'QueueManagement' })
import { ref, reactive, computed, onMounted, onUnmounted, onActivated, onDeactivated } from 'vue'
import { ElMessage } from '../../utils/message'
import { Delete, Check, Close, Edit, Refresh, View } from '@element-plus/icons-vue'
import {
  getQueueStats,
  listQueueTasks,
  cancelTask,
  updatePriority,
  retryTask,
  batchDeleteTasks,
  getQueueConfig,
  updateQueueConfig,
} from '../../api/queue'
import { listChannels } from '../../api/channels'
import { batchDeletePreview, getWorkflowDetail } from '../../api/workflow'
import { dangerConfirm } from '../../utils/dangerConfirm'
import { errorText } from '../../utils/errorText'
import { subscribe } from '../../utils/sse'
import { formatTime, formatDuration } from '../../utils/format'
import { useConfigLoad } from '../../composables/useConfigLoad'
import { useUrlState } from '../../composables/useUrlState'
import { PAGE_SIZE_OPTIONS, MAX_PAGE_SIZE, clampPageSize } from '../../constants/pagination'
import ListLoadError from '../../components/ListLoadError.vue'
import ConfigLoadError from '../../components/ConfigLoadError.vue'
import {
  WORKFLOW_STATUS,
  WORKFLOW_STEP_STATUS,
  WORKFLOW_STEP_NAME,
  enumLabel,
  enumTagType,
  enumOptions,
} from '../../constants/enums'

// 角色控制：直接读 localStorage，operator 隐藏操作按钮
const role = localStorage.getItem('admin_role') || ''
const canOperate = role === 'admin'

// 状态文案与标签色统一取 src/constants/enums.js（FR-UX-405 / T02504）：
// 此前本页叫「已完成/执行中」、工作流列表与详情叫「成功/运行中」，同一枚举两套口径
const STAT_CARDS = ['queued', 'running', 'success', 'failed'].map((key) => ({
  key,
  label: enumLabel(WORKFLOW_STATUS, key),
}))
const statusOptions = enumOptions(WORKFLOW_STATUS)
// 优先级范围与后端保持一致：0-10（0 也是合法值，旧版筛选和输入都从 1 起，管理员无法设置最低优先级）
const priorityOptions = Array.from({ length: 11 }, (_, i) => i)

function statusTagType(s) {
  return enumTagType(WORKFLOW_STATUS, s)
}
function statusLabel(s) {
  return enumLabel(WORKFLOW_STATUS, s)
}
// 步骤状态是另一个枚举（WorkflowStepStatus：pending/running/success/failed/retrying），
// 此前误用工作流状态映射，pending / retrying 直接漏出英文原值
function stepStatusLabel(s) {
  return enumLabel(WORKFLOW_STEP_STATUS, s)
}
function stepStatusType(s) {
  return enumTagType(WORKFLOW_STEP_STATUS, s)
}

// 统计数据：null 表示尚未成功加载，模板显示「—」而不是伪装成 0
const stats = ref(null)
const statsError = ref(false)
// 配置（串行/并行 + 并发数）
const config = reactive({ mode: 'serial', concurrency: 1 })
const savingConfig = ref(false)
// 筛选条件
const filter = reactive({ status: '', channel_id: '', priority: '' })
// 频道列表（供筛选下拉使用）
const channels = ref([])
// 任务列表
const tasks = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)

// T02764（FR-UX-602 收尾）：page/size 此前只活在组件内存里——刷新回到第 1 页、
// 分享出去的链接不带分页。接线方式与 views/review/ReviewList.vue 完全一致：
// 状态变更后显式 pushToUrl()，地址栏被外部改动时走 applyFromUrl 灌回状态并重载。
// size.max 按 NFR-UX-03 收在 100（后端 queue 列表也是 le=100，越界是 HTTP 400）。
const URL_SPECS = {
  page: { default: 1, type: 'int', min: 1 },
  size: { default: 20, type: 'int', min: 1, max: MAX_PAGE_SIZE },
}
const urlState = useUrlState(
  URL_SPECS,
  () => ({ page: page.value, size: size.value }),
  { onExternalChange: applyFromUrl },
)

/**
 * 地址栏的 size 是合法整数但不在可选档位里时（`?size=7`），按就近档位收敛：
 * 原样发请求会渲染出「7 行 + 一个显示不出当前值的尺寸选择器」。校正过程记进
 * sizeClamp，由页内告警点名（与 ReviewList.resolveSize 同口径）。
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

/** 地址栏被外部改动（手改 URL / 前进后退）时：校验后的值灌回状态并重载 */
function applyFromUrl(values) {
  const nextSize = resolveSize(values.size)
  const changed = values.page !== page.value || nextSize !== size.value
  page.value = values.page
  size.value = nextSize
  // 外部改动后旧的「越界已修正」提示不再对应当前地址；若新地址仍越界，loadTasks 会重新记一条
  pageClamp.value = null
  if (changed) loadTasks()
}

// 页码越界要拿到 total 才知道上限，这条校正是加载后补记的（readUrlState 只能管
// 「是不是整数 / 有没有小于下限」）。单独存一份而不是写进 urlState.invalid：
// 后者在每次读 URL 时整体重写，钳制后回写地址会当场把提示清掉。
const pageClamp = ref(null)
const sizeClamp = ref(null)
const invalidParams = computed(() => {
  const extra = []
  if (pageClamp.value) extra.push(pageClamp.value)
  if (sizeClamp.value) extra.push(sizeClamp.value)
  return extra.length ? [...urlState.invalid.value, ...extra] : urlState.invalid.value
})

// T02496（FR-UX-302）：非空即「这次请求没成功」，页面据此显示错误态而非空态
const listError = ref('')
const retryingList = ref(false)

// 排序状态：默认视觉提示为 started_at 倒序，与后端默认排序（failed 优先+started_at 倒序）保持视觉一致
// userSort 仅在用户主动点击表头时填充；为 null 时不传参，后端走默认排序
const defaultSort = { prop: 'started_at', order: 'descending' }
const userSort = ref(null)
// el-table 实例引用：轮询刷新 data 后需调用 sort() 恢复视觉指示器，否则会被清除
const tableRef = ref(null)
// 防止 sort() 恢复视觉时触发 sort-change → loadTasks → sort() 无限循环
let isRestoringSort = false

// 批量删除状态：selectedRows 保存选中行，deleting 控制按钮 loading/禁用
const selectedRows = ref([])
const deleting = ref(false)

// 详情抽屉：列表接口不下发 steps，打开时再拉 /workflows/{id}
const detailVisible = ref(false)
const currentTask = ref(null)
const detailLoading = ref(false)
const detailError = ref('')
let detailSeq = 0

// 后端只持久化「已经跑过」的步骤；失败在 rewrite 的任务只有 2 条记录，
// 直接渲染会看不出完整六步进度（FR-QUEUE-04 / FR-QUEUE-06 要求 6 步时间线）。
// 这里按调度器真实顺序补齐未执行的步骤为「等待中」，有记录的步骤仍以接口数据为准。
const PIPELINE_STEP_NAMES = ['crawl', 'rewrite', 'quality_check', 'tts', 'stitch', 'review']
const detailTimeline = computed(() => {
  const steps = currentTask.value?.steps || []
  if (!steps.length) return []
  const byName = new Map(steps.map((s) => [s.name, s]))
  const timeline = PIPELINE_STEP_NAMES.map((name) => byName.get(name) || {
    name,
    status: 'pending',
    started_at: null,
    finished_at: null,
    retry_count: 0,
    error: null,
  })
  // 保留接口里存在但不在这条主链路里的步骤（例如 publish），不丢后端真实数据
  for (const step of steps) {
    if (!PIPELINE_STEP_NAMES.includes(step.name)) timeline.push(step)
  }
  return timeline
})
const detailExecutedCount = computed(
  () => detailTimeline.value.filter((step) => step.status !== 'pending').length,
)

// 改优先级 popover 的临时编辑值（单例，show 时初始化为当前行优先级）
const editingPriority = ref(5)

// 行级按钮 loading 状态（P1-2.2 防重复点击）
// 用 Set 而非单个 ref，因为表格中多个按钮可能同时操作不同行
const cancelingIds = ref(new Set())
const priorityIds = ref(new Set())
const retryingIds = ref(new Set())

// 轮询定时器
let pollTimer = null
// 列表请求序号：首屏/筛选/分页/排序/轮询/SSE 共用 loadTasks，只允许最新请求写状态。
let taskListSeq = 0
// 运行中任务的耗时每秒不会变，但模板依赖 Date.now() 不会自动重渲染；
// 用 nowTick 驱动 5s 一次刷新，避免「状态没变 = 耗时停在旧值」。
const nowTick = ref(Date.now())
let clockTimer = null

// 耗时计算：只负责把起止时间算出「秒」，文案与单位统一交给 utils/format.js 的 formatDuration
function formatTaskDuration(task) {
  if (!task?.started_at) return '-'
  const start = new Date(task.started_at).getTime()
  if (Number.isNaN(start)) return '-'
  // 未结束的任务以 nowTick 为准；读 ref 让模板在定时器推进时重新渲染。
  const end = task.finished_at ? new Date(task.finished_at).getTime() : nowTick.value
  if (Number.isNaN(end)) return '-'
  const ms = Math.max(0, end - start)
  return formatDuration(Math.floor(ms / 1000))
}

// 是否存在活动任务（决定轮询频率）
function hasActiveTasks() {
  return tasks.value.some((t) => t.status === 'queued' || t.status === 'running')
}

async function loadStats() {
  try {
    const data = await getQueueStats()
    stats.value = data || {}
    statsError.value = false
  } catch {
    // 统计失败不能把四张卡当成 0：0 会被误读成「队列真的空了」。
    // 保留 null 让模板显示「—」，并给出页内说明；下一轮轮询会自动重试。
    stats.value = null
    statsError.value = true
  }
}

// 加载失败必须让异常冒泡：本页默认值是「串行 + 并发 1」，
// 吞掉异常后保存会把默认值当已加载配置覆盖线上队列设置。
async function loadConfig() {
  const data = await getQueueConfig()
  if (!data) return null
  // 后端字段为 execution_mode / max_concurrent，对齐 SRS 5.1 API 规范
  config.mode = data.execution_mode || 'serial'
  config.concurrency = data.max_concurrent || 1
  return data
}

// T02594（FR-UX-104）：加载失败 → 页内错误态 + 重试，保存禁用
const configLoad = useConfigLoad(loadConfig)
const configReady = configLoad.isReady
const configError = configLoad.isError
const configErrorMsg = configLoad.errorMessage
const configRetrying = configLoad.retrying

function retryLoad() {
  return configLoad.retry()
}

async function saveConfig() {
  if (!configLoad.isReady.value) {
    ElMessage.error('配置未加载成功，已禁止保存（会用默认值覆盖线上配置）')
    return
  }
  savingConfig.value = true
  try {
    // 后端字段为 execution_mode / max_concurrent，串行模式并发数无意义统一传 1
    await updateQueueConfig({
      execution_mode: config.mode,
      max_concurrent: config.mode === 'parallel' ? config.concurrency : 1,
    })
    ElMessage.success('配置已保存')
  } finally {
    savingConfig.value = false
  }
}

async function loadChannels() {
  try {
    const data = await listChannels(false)
    // 兼容后端返回数组或 { list } 两种结构
    channels.value = Array.isArray(data) ? data : (data.list || [])
  } catch {
    // 频道列表仅用于筛选，失败时不影响主表格
  }
}

async function loadTasks({ background = false } = {}) {
  // 轮询/SSE 刷新不闪整表 loading：每 5s 盖一层遮罩会让用户点不中按钮，
  // 也让 Playwright 的点击在遮罩出现/消失之间反复等待。只有用户主动触发的加载才显示遮罩。
  // 用户请求在途时轮询直接让路，避免后台旧响应和用户新操作互相覆盖。
  if (background && loading.value) return false
  const seq = ++taskListSeq
  // 请求参数在发第一枪前快照：后续 await 期间用户改筛选/翻页，旧请求也不能拿新状态发第二轮。
  const snapshot = {
    page: page.value,
    size: size.value,
    status: filter.status,
    channelId: filter.channel_id,
    priority: filter.priority,
    sort: userSort.value ? { prop: userSort.value.prop, order: userSort.value.order } : null,
  }
  if (!background) loading.value = true
  let itemsChanged = false
  try {
    // 最多两轮：第一轮拿到 total 后若发现深链页码越界，校正到最后一页再取一次。
    // 固定轮次而非递归，`?page=999` 不会把轮询 / 重试打成无限请求（同 ReviewList）。
    for (let attempt = 0; attempt < 2; attempt++) {
      const params = { page: snapshot.page, size: snapshot.size }
      if (snapshot.status) params.status = snapshot.status
      if (snapshot.channelId !== '' && snapshot.channelId != null) {
        params.channel_id = snapshot.channelId
      }
      // 0 是合法优先级，不能用 truthy 判断；空串/null 才表示「全部」。
      if (snapshot.priority !== '' && snapshot.priority != null) {
        params.priority = snapshot.priority
      }
      // 仅当用户主动选择排序时传参，否则后端走默认排序（failed 优先+started_at 倒序）
      if (snapshot.sort) {
        params.sort_by = snapshot.sort.prop
        params.sort_order = snapshot.sort.order === 'ascending' ? 'asc' : 'desc'
      }
      const data = await listQueueTasks(params)
      // 旧筛选/旧页/旧轮询的响应晚到：整段丢弃，不碰 tasks/total/listError/loading。
      if (seq !== taskListSeq) return false
      const nextItems = data.items || []
      // 轮询数据没变时不要重新赋值：每次赋值都会让 el-table 重建行，正在点的按钮会被换掉
      if (JSON.stringify(nextItems) !== JSON.stringify(tasks.value)) {
        tasks.value = nextItems
        itemsChanged = true
      }
      total.value = data.total || 0
      listError.value = ''
      // 轮询可能把已选中的 queued/running 行留在 reserve-selection 里；提交前先摘掉。
      pruneInvalidSelection(nextItems)
      const maxPage = Math.max(1, Math.ceil((data.total || 0) / snapshot.size))
      // 动态上限：让后续 readUrlState 也知道「这一页最多到几」
      URL_SPECS.page.max = maxPage
      // 深链可能指向不存在的页（`?page=999`，或别人分享后数据变少）：落到**最后一页**
      // 而不是退回第 1 页，否则「尾部数据」会变成让人以为数据丢了的空表。
      if (snapshot.page > maxPage && attempt === 0) {
        pageClamp.value = {
          key: 'page',
          raw: String(snapshot.page),
          reason: `超过上限 ${maxPage}：已落到最后一页`,
        }
        snapshot.page = maxPage
        page.value = maxPage
        continue
      }
      break
    }
    // 状态落定后显式回写（默认值不写进 URL，见 utils/urlState.js 的约定）
    if (seq !== taskListSeq) return false
    urlState.pushToUrl()
  } catch (e) {
    if (seq !== taskListSeq) return false
    // 旧行为是把 tasks 清空——界面于是显示「暂无队列任务」，
    // 用户以为队列真的空了（ACC-UX-301 第 3 条要消除的正是这个误读）。
    // 现在保留上一次的行并进入错误态；拦截器的 toast 仍照常弹（不在此重复弹）。
    listError.value = errorText(e, '队列任务加载失败')
  } finally {
    if (!background && seq === taskListSeq) loading.value = false
  }
  if (seq !== taskListSeq) return false
  // 轮询刷新 data 后 el-table 会清除排序视觉指示器，需手动恢复
  // userSort 有值时恢复用户选择的排序，否则恢复默认排序视觉
  // isRestoringSort 标志防止 sort() 触发 sort-change → loadTasks 无限循环
  if (tableRef.value && (!background || itemsChanged)) {
    isRestoringSort = true
    const sortProp = userSort.value ? userSort.value.prop : defaultSort.prop
    const sortOrder = userSort.value ? userSort.value.order : defaultSort.order
    tableRef.value.sort(sortProp, sortOrder)
    isRestoringSort = false
  }
}

// 错误态里的「重试」：走同一条 loadTasks，成功后 listError 自动清空
async function retryLoadTasks() {
  retryingList.value = true
  try {
    await loadTasks()
  } finally {
    retryingList.value = false
  }
}

// 筛选变化时回到第一页，避免在旧页码上找不到数据
function handleFilterChange() {
  page.value = 1
  pageClamp.value = null
  loadTasks()
}

/** 翻页（T02764）：用户主动选了合法页码，越界提示随即失去意义 */
function handlePageChange() {
  pageClamp.value = null
  loadTasks()
}

/** 换分页尺寸回到第 1 页：第 8 页 × 20 行换成 100 行/页时，第 8 页已不存在 */
function handleSizeChange() {
  page.value = 1
  pageClamp.value = null
  loadTasks()
}

// 表头排序变化：el-table sort-change 事件
// order 为 null 表示用户取消排序（第三次点击），回到后端默认排序
// isRestoringSort 为 true 时是 loadTasks 内 sort() 恢复视觉触发，跳过避免循环
function handleSortChange({ prop, order }) {
  if (isRestoringSort) return
  userSort.value = order ? { prop, order } : null
  page.value = 1
  pageClamp.value = null
  loadTasks()
}

async function handleCancel(row) {
  const id = row.id
  // 防重复点击：同一任务取消中直接忽略
  if (cancelingIds.value.has(id)) return
  // T02596：取消会把任务从队列摘掉，已排队/执行中的进度作废，按破坏性动作写全对象与后果
  const ok = await dangerConfirm({
    action: '取消队列任务',
    target: `任务 ${id}（${row.channel_name || '未关联频道'}）`,
    scope: '队列任务 1 条',
    lines: ['取消后该任务不会再被执行。'],
    irreversible: '已排队/执行中的进度不会保留：需要重新提交任务才会从第一步开始跑。',
    confirmLabel: '确认取消',
  })
  if (!ok) return
  cancelingIds.value.add(id)
  try {
    await cancelTask(id)
    ElMessage.success('已取消')
    await Promise.all([loadTasks(), loadStats()])
  } catch (e) {
    console.warn('handleCancel failed:', e)
  } finally {
    cancelingIds.value.delete(id)
  }
}

async function handlePriority(row) {
  if (priorityIds.value.has(row.id)) return
  // el-input-number 清空后是 null；直接把 null 发给后端会 400。空串/NaN 同理。
  // 同时冻结本次提交值，避免请求在途时用户继续改输入，成功提示却按新值回写。
  if (editingPriority.value === null || editingPriority.value === undefined || editingPriority.value === '') {
    ElMessage.warning('优先级必须是 0-10 的整数')
    return
  }
  const next = Number(editingPriority.value)
  if (!Number.isInteger(next) || next < 0 || next > 10) {
    ElMessage.warning('优先级必须是 0-10 的整数')
    return
  }
  priorityIds.value.add(row.id)
  try {
    // 参数在调用前一刻求值，同步块内读到的仍是刚校验过的值；成功后回写冻结的 next，
    // 即使请求在途时用户又改了输入框，列表也不会按未提交的新值显示。
    await updatePriority(row.id, editingPriority.value)
    row.priority = next
    ElMessage.success('优先级已更新')
  } catch (e) {
    console.warn('handlePriority failed:', e)
  } finally {
    priorityIds.value.delete(row.id)
  }
}

async function handleRetry(row) {
  const id = row.id
  if (retryingIds.value.has(id)) return
  // T02596：续跑会重新占用队列与合成资源，属不可撤回的服务端动作
  const ok = await dangerConfirm({
    action: '重试失败任务',
    target: `任务 ${id}（${row.channel_name || '未关联频道'}）`,
    scope: '队列任务 1 条（在原工作流上从失败步骤续跑）',
    lines: ['已成功的步骤（爬虫/改写等）不会重复执行。'],
    irreversible: '本次续跑无法撤回：重新入队后就会开始执行。',
    confirmLabel: '确认重试',
  })
  if (!ok) return
  retryingIds.value.add(id)
  try {
    await retryTask(id)
    ElMessage.success('已从失败步骤断点续跑，原工作流已重新入队')
    await Promise.all([loadTasks(), loadStats()])
  } catch (e) {
    console.warn('handleRetry failed:', e)
  } finally {
    retryingIds.value.delete(id)
  }
}

function openDetail(row) {
  // 先用列表行立即渲染基础信息；步骤与错误明细由详情接口补齐
  currentTask.value = { ...row, steps: [] }
  detailError.value = ''
  detailVisible.value = true
  loadDetail(row.id)
}

async function loadDetail(workflowId) {
  const seq = ++detailSeq
  detailLoading.value = true
  detailError.value = ''
  try {
    const data = await getWorkflowDetail(workflowId, { silent: true })
    if (seq !== detailSeq) return
    currentTask.value = {
      ...(currentTask.value || {}),
      ...(data || {}),
      // 详情接口的主键叫 workflow_id，抽屉里的「任务 ID」保持与列表一致
      id: data?.workflow_id || currentTask.value?.id || workflowId,
    }
  } catch (e) {
    if (seq !== detailSeq) return
    // 失败时保留已渲染的基础信息；错误态由抽屉内的 ListLoadError 呈现，
    // 不再用「暂无步骤数据」掩盖「详情没加载成功」
    detailError.value = errorText(e, '任务详情加载失败')
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

// 运行中/排队中的任务会被后端批量删除整体回滚，直接禁止勾选
function canSelectRow(row) {
  return row.status !== 'queued' && row.status !== 'running'
}

// reserve-selection 会跨轮询保留勾选；但 queued/running 行一旦被调度器推进，
// 旧勾选仍留在 selectedRows 里，批量删除会被后端整批拒绝。每次列表落定后按
// 当前状态摘掉失效勾选，并明确告诉用户移除了几行。
function pruneInvalidSelection(items) {
  if (!selectedRows.value.length) return
  const currentById = new Map((items || []).map((item) => [item.id, item]))
  const invalid = selectedRows.value.filter((row) => {
    const latest = currentById.get(row.id) || row
    return !canSelectRow(latest)
  })
  if (!invalid.length) return
  const invalidIds = new Set(invalid.map((row) => row.id))
  for (const row of invalid) {
    const latest = currentById.get(row.id)
    if (latest) tableRef.value?.toggleRowSelection(latest, false)
  }
  selectedRows.value = selectedRows.value.filter((row) => !invalidIds.has(row.id))
  ElMessage.warning(`已自动取消 ${invalid.length} 个排队/运行中任务的勾选`)
}

// 多选变化：el-table 的 selection-change 事件，rows 为当前选中行数组
function handleSelectionChange(rows) {
  selectedRows.value = rows
}

async function handleBatchDelete() {
  const ids = selectedRows.value.map((r) => r.id)
  if (ids.length === 0) return

  // T02596：影响条数来自服务端级联预览（队列任务即工作流，与批量删除工作流同一口径），
  // 预览失败禁止提交；running/queued 由后端在删除阶段拒绝（409），下面的 catch 兜底提示。
  let pv = null
  try {
    pv = await batchDeletePreview(ids, { silent: true })
  } catch (e) {
    ElMessage.error(`无法获取删除影响面预览，已禁止删除：${errorText(e, '请重试')}`)
    return
  }
  const ok = await dangerConfirm({
    action: '批量删除任务',
    target: `${ids.length} 个任务`,
    scope: `稿件 ${pv.scripts} 篇 / 审核 ${pv.reviews} 条 / 节目 ${pv.episodes} 个 / 播放记录 ${pv.play_logs} 条`,
    lines: [
      `· 工作流步骤 ${pv.workflow_steps} 条、自动审批统计 ${pv.auto_review_stats} 条随任务一并删除；`,
      `· 播放进度 ${pv.play_progress} 条、评论 ${pv.comments} 条、收藏 ${pv.favorites} 条随节目一并删除；`,
      `· 素材 ${pv.materials_retained} 条不删除，重置为待处理状态。`,
    ],
    irreversible: '此操作不可撤销：稿件/审核/节目/播放记录随之删除，SQLite 无回收站，只能靠事先备份还原。',
    confirmWord: 'DELETE',
    confirmLabel: '确定删除',
  })
  if (!ok) return

  deleting.value = true
  try {
    const data = await batchDeleteTasks(ids)
    const deletedCount = data.deleted?.length || ids.length
    ElMessage.success(`已删除 ${deletedCount} 个任务`)

    // 重置选中状态：避免删除后 selectedRows 仍引用已删记录
    tableRef.value?.clearSelection()
    selectedRows.value = []

    // 刷新列表与统计：删除后总数减少，可能需要页码修正
    await Promise.all([loadTasks(), loadStats()])
  } catch (e) {
    // 后端拒绝（如含 running/queued 任务）时响应拦截器已弹错误提示，此处兜底
    console.warn('handleBatchDelete failed:', e)
  } finally {
    deleting.value = false
  }
}

// 轮询策略：有 queued/running 任务时 5s 轮询，否则降到 30s 减少无效请求
// 页面不可见时不轮询，避免最小化窗口时产生无效请求
// SSE 正常推送时轮询仍保留作为兜底（SSE 断开时仍能感知状态变化）
function scheduleNextPoll() {
  if (pollTimer) clearTimeout(pollTimer)
  if (document.hidden) return
  const interval = hasActiveTasks() ? 5000 : 30000
  pollTimer = setTimeout(async () => {
    // 用 try-finally 确保 scheduleNextPoll 总是被调用，避免单次请求失败导致轮询链断裂
    try {
      await Promise.all([loadTasks({ background: true }), loadStats()])
    } finally {
      scheduleNextPoll()
    }
  }, interval)
}

// SSE 订阅：收到工作流状态变更事件后刷新任务列表和统计
// 频道启停事件也触发刷新（频道禁用会取消该频道 queued 任务）
let unsubscribeSseHandlers = []
let unsubscribeLocalDelete = null
function setupSSE() {
  const eventTypes = [
    'workflow.started',
    'workflow.completed',
    'workflow.failed',
    'workflow.step.completed',
    'workflow.step.failed',
    'channel.active_changed',
  ]
  unsubscribeSseHandlers = eventTypes.map((type) =>
    subscribe(type, () => {
      if (document.hidden) return
      // SSE 事件触发即刷新，无需等待轮询周期
      // .catch 防止 unhandled rejection（loadTasks/loadStats 内部已有 catch，此处兜底）
      Promise.all([loadTasks({ background: true }), loadStats()]).catch(() => {})
    })
  )
  // 跨标签页本地事件：其他标签页删除工作流后刷新
  unsubscribeLocalDelete = subscribe('local.workflow.deleted', () => {
    if (document.hidden) return
    Promise.all([loadTasks({ background: true }), loadStats()]).catch(() => {})
  })
}

// 页面可见性变化：恢复可见时延迟 500ms 重启轮询
function handleVisibilityChange() {
  if (!document.hidden) {
    setTimeout(scheduleNextPoll, 500)
  }
}

onMounted(async () => {
  // 深链优先：URL 上有 page/size 就按 URL 起（非法值由 readFromUrl 回落并在页内点名）
  const v = urlState.readFromUrl()
  page.value = v.page
  size.value = resolveSize(v.size)
  loadChannels()
  setupSSE()
  clockTimer = setInterval(() => { nowTick.value = Date.now() }, 5000)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  // 首轮数据落定后再排轮询：提前排定会在 tasks 仍为空时把间隔定成 30s，
  // 活跃队列要等半分钟才刷新（T02837）
  await Promise.all([configLoad.load(), loadTasks(), loadStats()])
  scheduleNextPoll()
})

// keep-alive 缓存时暂停轮询，恢复时重启轮询
onActivated(() => {
  scheduleNextPoll()
})
onDeactivated(() => {
  if (pollTimer) clearTimeout(pollTimer)
})

onUnmounted(() => {
  // 离开页面时清理定时器和事件监听，避免内存泄漏与无效请求
  if (pollTimer) clearTimeout(pollTimer)
  if (clockTimer) clearInterval(clockTimer)
  clockTimer = null
  unsubscribeSseHandlers.forEach((fn) => fn())
  unsubscribeSseHandlers = []
  if (unsubscribeLocalDelete) unsubscribeLocalDelete()
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.queue-management {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.stats-row {
  .stat-card {
    border-left: 4px solid transparent;

    .stat-label {
      font-size: 13px;
      color: $color-text-secondary;
      margin-bottom: 8px;
    }

    .stat-value {
      font-size: 28px;
      font-weight: 700;
      color: $color-text-primary;
    }

    &.stat-queued { border-left-color: $color-warning; }
    &.stat-running { border-left-color: $color-primary; }
    &.stat-success { border-left-color: $color-success; }
    &.stat-failed { border-left-color: $color-danger; }
  }
}

.config-panel {
  .config-row {
    display: flex;
    align-items: center;
    gap: 16px;
    flex-wrap: wrap;

    .config-label {
      font-size: 14px;
      color: $color-text-primary;
      font-weight: 500;
    }

    .config-value {
      font-size: 14px;
      color: $color-primary-dark;
      font-weight: 600;
    }

    .config-readonly {
      font-size: 12px;
      color: $color-text-secondary;
    }

    .concurrency-slider {
      width: 160px;

      // Element Plus 的 disabled 只把 runway 标灰，本站主题下按钮/轨道仍像可拖，
      // operator 视角会误以为还能改。这里显式降低整体对比度并禁用指针事件。
      &.is-readonly {
        opacity: 0.55;
        pointer-events: none;

        :deep(.el-slider__button) {
          cursor: not-allowed;
        }
      }
    }
  }
}

.pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.error-text--empty {
  color: $color-text-secondary;
}

.task-detail {
  min-height: 160px;

  .task-error {
    margin-bottom: 16px;

    &__text {
      white-space: pre-wrap;
      word-break: break-word;
      line-height: 1.6;
    }
  }
}

// 批量删除列：按钮与选中计数右对齐，与筛选下拉区分
.batch-delete-col {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;

  // 选中计数：与按钮区分，用次要文字色避免抢眼
  .selected-count {
    font-size: 13px;
    color: $color-text-secondary;
  }
}

.priority-popover {
  display: flex;
  gap: 8px;
  align-items: center;
}

.steps-title {
  margin: 20px 0 12px;
  font-size: 15px;
  color: $color-text-primary;

  .steps-progress {
    margin-left: 8px;
    font-size: 12px;
    font-weight: 400;
    color: $color-text-secondary;
  }
}

.step-name {
  font-weight: 600;
  color: $color-text-primary;
}

.step-status {
  margin-top: 4px;
}

.step-time {
  margin-top: 4px;
  font-size: 12px;
  color: $color-text-secondary;

  .step-duration {
    margin-left: 2px;
  }
}

.step-meta {
  margin-top: 4px;
  font-size: 12px;
  color: $color-warning;
}

.step-error {
  margin-top: 6px;
  padding: 6px 8px;
  border-radius: 4px;
  background: var(--el-color-danger-light-9);
  color: $color-danger;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
