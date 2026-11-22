<template>
  <div data-guide="ads-materials-page" class="page-container ad-materials">
    <!-- 顶部工具栏：主操作按钮（T00811：移除与导航栏重复的页面标题） -->
    <div class="toolbar">
      <!-- D6（T02544）：素材量大时只能翻页找名字；后端 /ads/materials 早已支持
           keyword，这里接上，检索走服务端而不是只筛当前页 -->
      <div class="toolbar-left">
        <el-input
          v-model="keyword"
          data-guide="ads-materials-search"
          aria-label="按素材名称搜索"
          placeholder="按素材名称搜索"
          clearable
          style="width: 220px"
          @keyup.enter="onSearch"
          @clear="onSearch"
        />
        <IconButton
          label="搜索"
          desc="按素材名称检索"
          :icon="Search"
          inline-text="搜索"
          @click="onSearch"
        />
      </div>
      <IconButton
        type="primary"
        label="新增素材"
        desc="打开新增素材对话框"
        :icon="Plus"
        inline-text="新增素材"
        :disabled="listLoadError"
        @click="openCreateDialog"
      />
    </div>

    <!-- 表格卡片化：复用全局 .card-soft 保持视觉一致 -->
    <div class="card-soft table-card">
      <!-- T02626：失败时页内说明 + 重试；已有旧行时注明是上次成功的数据 -->
      <ListLoadError
        v-if="listLoadError"
        :message="listLoadMessage"
        :stale="tableData.length > 0"
        :retrying="listLoadRetrying"
        @retry="listLoadRetry"
      />
      <el-table data-guide="ads-materials-table" :data="tableData" v-loading="loading" stripe>
        <el-table-column prop="name" label="名称" min-width="180" show-overflow-tooltip />
        <el-table-column
          prop="description"
          label="描述"
          min-width="200"
          show-overflow-tooltip
        />
        <el-table-column prop="duration" label="时长(秒)" width="100" align="center" />
        <!-- D6（T02544）：后端一直下发 created_at，列表却没有这列，运营无法判断
             「这条素材是什么时候传的」——补列，格式与全站时间列一致 -->
        <el-table-column label="创建时间" width="170" align="center">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <el-table-column label="默认占位" width="100" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.is_default" type="success" size="small">默认</el-tag>
            <span v-else class="text-muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" align="center" fixed="right">
          <template #default="{ row }">
            <IconButton
              link
              type="primary"
              :label="playingId === row.id ? '停止试听' : '试听'"
              :desc="playingId === row.id ? '停止当前播放的素材' : '播放该素材音频'"
              :icon="playingId === row.id ? VideoPause : VideoPlay"
              :disabled="listLoadError"
              @click="playAudio(row)"
            />
            <IconButton
              link
              type="danger"
              :disabled="row.is_default || listLoadError"
              label="删除"
              desc="删除该素材"
              :icon="Delete"
              @click="handleDelete(row)"
            />
          </template>
        </el-table-column>
        <!-- T02626：失败态不出「暂无广告素材」——那会把接口挂了说成还没上传；
             T02544 / D83：按钮在工具栏右侧，文案必须与真实位置一致。
             关键字无结果时也不能说「暂无素材」，否则会把「搜不到」说成「库里没有」。 -->
        <template #empty>
          <el-empty v-if="!listLoadError" :description="emptyDescription" :image-size="90">
            <IconButton
              v-if="queryKeyword"
              label="清空搜索"
              desc="清除关键字并重新加载列表"
              :icon="RefreshLeft"
              inline-text="清空搜索"
              @click="clearSearch"
            />
            <span v-else class="empty-hint">点击右上角「新增素材」添加</span>
          </el-empty>
          <!-- 失败态不能落回 Element Plus 默认的「暂无数据」：那会与上方错误横幅自相矛盾 -->
          <span v-else class="empty-error-hint">数据未加载，请先重试上方请求</span>
        </template>
      </el-table>

      <div v-if="tableData.some((row) => row.is_default)" class="table-note">
        默认占位素材用于无投放时兜底，不可删除。
      </div>

      <!-- 分页：素材量可能较大，必须支持分页 -->
      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
          @size-change="handleSizeChange"
          @current-change="fetchList"
        />
      </div>
    </div>

    <!-- 新增素材对话框：后端要求 JSON 提交 file_url+duration，而非 multipart 文件上传 -->
    <el-dialog v-model="dialogVisible" title="新增素材" width="500px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="名称" prop="name">
          <el-input
            v-model="form.name"
            aria-label="素材名称"
            placeholder="请输入素材名称"
            maxlength="50"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input
            v-model="form.description"
            aria-label="素材描述"
            type="textarea"
            :rows="3"
            placeholder="可选，素材描述"
          />
        </el-form-item>
        <el-form-item label="文件URL" prop="file_url">
          <el-input v-model="form.file_url" aria-label="文件URL" placeholder="http(s) 音频直链" />
          <div class="form-hint">需可公开访问的 MP3 音频直链；时长限制 1–60 秒。</div>
        </el-form-item>
        <el-form-item label="时长(秒)" prop="duration">
          <div class="duration-row">
            <el-input-number
              v-model="form.duration"
              aria-label="素材时长"
              :min="1"
              :max="60"
              controls-position="right"
            />
            <IconButton
              label="识别时长"
              desc="读取音频元数据并自动填入时长"
              :icon="Timer"
              :loading="detectingDuration"
              inline-text="识别时长"
              @click="detectDuration"
            />
          </div>
          <div class="form-hint">SRS 要求广告素材不超过 60 秒；识别失败时可手动填写。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <IconButton
          label="取消"
          desc="关闭对话框"
          :icon="Close"
          inline-text="取消"
          :disabled="submitting"
          @click="dialogVisible = false"
        />
        <IconButton
          type="primary"
          :loading="submitting"
          label="确定"
          desc="提交新增素材"
          :icon="Check"
          inline-text="确定"
          @click="handleSubmit"
        />
      </template>
    </el-dialog>

    <!-- 隐藏的 audio 元素：通过 ref 控制 src 和播放，避免页面上出现多个原生播放器 -->
    <audio ref="audioRef" style="display: none"></audio>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from '../../utils/message'
import { dangerConfirm } from '../../utils/dangerConfirm'
import { Plus, Search, VideoPlay, VideoPause, Delete, Close, Check, Timer, RefreshLeft } from '@element-plus/icons-vue'

import api from '../../api'
import ListLoadError from '../../components/ListLoadError.vue'
import { useLoadState } from '../../composables/useLoadState'
import { formatTime } from '../../utils/format'

const tableData = ref([])
// T02626（FR-UX-302）：列表三态收敛到 useLoadState；失败时保留上次成功的行，
// 空态只在 ready 且确为空时出现，绝不再把「接口挂了」说成「还没上传」。
const listLoad = useLoadState(
  async () => {
    const data = await api.get('/ads/materials', {
      params: {
        page: page.value,
        size: size.value,
        // D6（T02544）：检索必须落到服务端，否则只筛当前页等于撒谎
        keyword: queryKeyword.value.trim() || undefined,
      },
    })
    tableData.value = data.list || []
    total.value = data.total || 0
    return data
  },
  { failMessage: '广告素材列表加载失败' },
)
// ⚠ useLoadState 返回的是普通对象，属性本身是 ref。模板里直接写 `listLoad.isError`
// 拿到的是那个 ref 对象（恒真 → 错误横幅常驻、按钮恒禁用）；必须解构到顶层再给模板用。
const {
  isError: listLoadError,
  errorMessage: listLoadMessage,
  retrying: listLoadRetrying,
  retry: listLoadRetry,
} = listLoad
const loading = listLoad.isLoading
const page = ref(1)
const size = ref(20)
const total = ref(0)
// D6（T02544）：按名称检索；条件变化时回到第 1 页，避免停在第 5 页看到空表。
// keyword 是输入框里的即时值，queryKeyword 是真正发给后端的已提交值：
// 用户改了词但没点搜索时，翻页/空态仍必须按上一次搜索解释。
const keyword = ref('')
const queryKeyword = ref('')
const emptyDescription = computed(() => (
  queryKeyword.value
    ? `没有匹配「${queryKeyword.value}」的广告素材`
    : '暂无广告素材'
))

const dialogVisible = ref(false)
const submitting = ref(false)
const detectingDuration = ref(false)
const formRef = ref()
const audioRef = ref()
const playingId = ref(null)

const form = reactive({
  name: '',
  description: '',
  file_url: '',
  duration: 10,
})

function validateFileUrl(_rule, value, callback) {
  const url = String(value || '').trim()
  if (!/^https?:\/\/.+/i.test(url)) {
    callback(new Error('请输入以 http(s) 开头的音频地址'))
    return
  }
  callback()
}

function validateDuration(_rule, value, callback) {
  const seconds = Number(value)
  if (!Number.isInteger(seconds) || seconds < 1 || seconds > 60) {
    callback(new Error('时长需为 1–60 秒的整数'))
    return
  }
  callback()
}

const rules = {
  name: [{ required: true, message: '请输入名称', trigger: 'blur' }],
  file_url: [
    { required: true, message: '请输入文件URL', trigger: 'blur' },
    { validator: validateFileUrl, trigger: 'blur' },
  ],
  duration: [
    { required: true, message: '请输入时长', trigger: 'change' },
    { validator: validateDuration, trigger: 'change' },
  ],
}

async function fetchList() {
  const ok = await listLoad.load()
  // 删除最后一页最后一条、或深链停在越界页时，接口会返回空表但 total 仍大于 0。
  // 此时退回最后一页，避免用户看到「暂无广告素材」而以为数据丢了。
  const maxPage = Math.max(1, Math.ceil(total.value / size.value))
  if (ok && page.value > maxPage && maxPage >= 1) {
    page.value = maxPage
    await listLoad.load()
  }
}

function handleSizeChange() {
  // 每页条数变化后回到第 1 页，避免停在旧页码看到一个空页。
  page.value = 1
  fetchList()
}

function onSearch() {
  queryKeyword.value = keyword.value.trim()
  page.value = 1
  fetchList()
}

function clearSearch() {
  keyword.value = ''
  queryKeyword.value = ''
  page.value = 1
  fetchList()
}

/**
 * 从音频 URL 读取元数据并自动填入时长（SRS 要求时长识别，当前后端不接收文件）。
 * 无法读取时保留手动输入，不阻塞创建。
 */
function detectDuration() {
  const url = form.file_url.trim()
  if (!/^https?:\/\/.+/i.test(url)) {
    ElMessage.warning('请先填写以 http(s) 开头的音频地址')
    return
  }
  detectingDuration.value = true
  const audio = new Audio()
  let settled = false
  const finish = (ok, message) => {
    if (settled) return
    settled = true
    detectingDuration.value = false
    audio.onloadedmetadata = null
    audio.onerror = null
    audio.src = ''
    if (message) ElMessage[ok ? 'success' : 'warning'](message)
  }
  const timer = setTimeout(() => finish(false, '读取音频超时，请手动填写时长'), 10000)
  audio.preload = 'metadata'
  audio.onloadedmetadata = () => {
    clearTimeout(timer)
    const seconds = Math.round(audio.duration)
    if (!Number.isFinite(seconds) || seconds <= 0) {
      finish(false, '无法读取音频时长，请手动填写')
      return
    }
    form.duration = Math.min(60, Math.max(1, seconds))
    finish(true, seconds > 60
      ? `识别到 ${seconds} 秒，已填入上限 60 秒`
      : `已识别时长：${seconds} 秒`)
  }
  audio.onerror = () => {
    clearTimeout(timer)
    finish(false, '音频地址无法访问，请检查 URL 或手动填写时长')
  }
  audio.src = url
}

function openCreateDialog() {
  // 重置表单，避免上次输入残留污染本次提交
  Object.assign(form, { name: '', description: '', file_url: '', duration: 10 })
  dialogVisible.value = true
}

async function handleSubmit() {
  try {
    await formRef.value.validate()
  } catch {
    // 校验失败时 Element Plus 已在字段下方给出原因，停在对话框等待修改
    return
  }
  submitting.value = true
  try {
    await api.post('/ads/materials', {
      ...form,
      name: form.name.trim(),
      file_url: form.file_url.trim(),
    })
    ElMessage.success('创建成功')
    dialogVisible.value = false
    fetchList()
  } catch {
    // 请求失败由全局拦截器提示，保留对话框让用户修改后重试
  } finally {
    submitting.value = false
  }
}

async function handleDelete(row) {
  // T02596：后端在「素材仍被投放引用」时直接拒绝删除，这句话必须提前讲，
  // 否则用户点完确认才收到 400，会以为界面出错
  const ok = await dangerConfirm({
    action: '删除广告素材',
    target: `「${row.name}」（ID ${row.id}）`,
    scope: '广告素材 1 条；关联的投放规则不会被连带删除',
    lines: ['若该素材仍被投放规则引用，后端会拒绝删除（需先修改或删除对应投放）。'],
    irreversible: '删除后不可恢复：素材记录从库中移除，没有回收站。',
    confirmLabel: '确认删除',
  })
  if (!ok) return
  await api.delete(`/ads/materials/${row.id}`)
  ElMessage.success('删除成功')
  fetchList()
}

function stopAudio() {
  const audio = audioRef.value
  if (!audio) return
  audio.pause()
  audio.removeAttribute('src')
  audio.load()
  playingId.value = null
}

function playAudio(row) {
  const audio = audioRef.value
  if (!audio) return
  // 再点一次同一行 = 停止试听；切到另一行时先停掉上一条，避免两条音频叠播。
  if (playingId.value === row.id) {
    stopAudio()
    return
  }
  stopAudio()
  audio.src = row.file_url
  playingId.value = row.id
  const startedId = row.id
  audio.play().catch(() => {
    // error 事件可能已经先把 playingId 清掉并提示过；这里只在仍由本次播放持有时补提示。
    if (playingId.value !== startedId) return
    playingId.value = null
    ElMessage.warning('音频播放失败，请检查文件URL')
  })
}

onMounted(() => {
  const audio = audioRef.value
  if (audio) {
    // play() 只在「连播放都没启动」时 reject；网络/解码错误走 error 事件。
    // 没有这层监听时，用户点试听后听不到声音，界面也不会给任何解释。
    audio.onerror = () => {
      if (playingId.value === null) return
      playingId.value = null
      ElMessage.warning('音频播放失败，请检查文件URL')
    }
    audio.onended = () => { playingId.value = null }
    audio.onpause = () => { playingId.value = null }
  }
  fetchList()
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.ad-materials {
  .toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 16px;

    .toolbar-left {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .page-title {
      font-size: 20px;
      font-weight: 700;
      color: $color-text-primary;
    }
  }

  .empty-hint {
    color: $color-text-secondary;
    font-size: 13px;
  }

  .empty-error-hint {
    display: inline-block;
    padding: 24px 0;
    color: $color-text-secondary;
    font-size: 13px;
  }

  .form-hint {
    width: 100%;
    margin-top: 4px;
    color: $color-text-secondary;
    font-size: 12px;
    line-height: 1.5;
  }

  .duration-row {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .table-card {
    padding: 16px;
  }

  .pagination-wrap {
    display: flex;
    justify-content: flex-end;
    margin-top: 16px;
  }

  .table-note {
    margin-top: 8px;
    color: $color-text-secondary;
    font-size: 12px;
    line-height: 1.5;
  }

  .text-muted {
    color: $color-text-secondary;
  }
}
</style>
