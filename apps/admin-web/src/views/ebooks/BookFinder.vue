<template>
  <div data-guide="ebooks-page" class="page-container book-finder">
    <!-- 顶部说明：讲清「找书自动化 / 取件人工」的分工与取件后去向，避免误期待 -->
    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="找书工具：检索结果来自第三方书源仓库，下载与入库需人工完成"
      description="书源链接指向城通网盘（无直链，无法自动下载）。请人工下载 EPUB/DOCX 后，到「内容运营 → 素材录入」上传，系统会按章节解析入库，再由频道工作流按章节顺序改写为讲书稿。书源内容来自网络搜集，其声明「请勿用于商业目的」，对外发布前请自行确认授权。"
      style="margin-bottom: 12px"
    />

    <!-- 索引状态条（T00612）：全量检索走本地索引，未构建时引导构建 -->
    <el-card shadow="never" class="index-card">
      <div class="index-row">
        <template v-if="building">
          <el-tag type="warning" size="small">索引构建中</el-tag>
          <!-- T05719：动态进度条替代静态文本，平滑填充（el-progress 自带 width 过渡），
               实时展示「已完成/总数 (百分比)」与基于平均速度的预计剩余时间 -->
          <el-progress
            class="index-progress"
            :percentage="buildPercent"
            :stroke-width="10"
          />
          <span class="index-text">
            <template v-if="buildTotal">
              构建中：{{ buildDone }} / {{ buildTotal }} 个分类
              <template v-if="buildPercent > 0">（{{ buildPercentText }}）</template>
              <template v-if="buildEtaText">，预计剩余 {{ buildEtaText }}</template>
            </template>
            <template v-else>正在初始化构建任务…</template>
            （首次约 2-5 分钟，期间可先选具体分类搜索）
          </span>
        </template>
        <template v-else-if="buildError">
          <!-- T05719：构建抛异常时停止进度动画，明确报错并给出重试入口（与底部「重建索引」按钮一致） -->
          <el-tag type="danger" size="small">索引构建失败</el-tag>
          <span class="index-text">
            {{ buildError }}，请检查网络或服务后
            <el-link type="primary" :underline="false" @click="onRebuildIndex">重试</el-link>
          </span>
        </template>
        <template v-else-if="indexReady">
          <!-- T00619：索引过期（默认 >14 天）时醒目提示；状态接口不会自动触发更新，
               只提示用户点右侧「重建索引」，不再谎称系统已自动更新 -->
          <el-tag v-if="indexInfo.stale" type="warning" size="small">索引已过期</el-tag>
          <el-tag v-else type="success" size="small">索引就绪</el-tag>
          <span class="index-text">
            共 {{ indexInfo.book_count }} 本书 / {{ indexInfo.category_count }} 个分类，
            构建于 {{ formatTime(indexInfo.built_at) }}
            <template v-if="indexInfo.stale">
              （{{ indexInfo.age_days }} 天前，索引已过期；建议点右侧「重建索引」，否则结果可能不含最新书籍）
            </template>
          </span>
        </template>
        <template v-else>
          <el-tag type="info" size="small">索引未构建</el-tag>
          <span class="index-text">
            不选分类的全量搜索与「随机」浏览都需先构建本地索引；也可先选择具体分类缩小范围后搜索
          </span>
        </template>
        <IconButton
          size="small"
          :loading="building"
          :disabled="building"
          :icon="Refresh"
          :label="indexReady ? '重建索引' : '构建索引'"
          :inline-text="indexReady ? '重建索引' : '构建索引'"
          :desc="indexReady ? '重建本地书源索引' : '构建本地书源索引'"
          @click="onRebuildIndex"
        />
      </div>
    </el-card>

    <!-- 检索区 -->
    <el-card shadow="never" class="search-card">
      <el-form data-guide="ebooks-search" :inline="true" @submit.prevent>
        <el-form-item label="关键词">
          <el-input
            v-model="keyword"
            placeholder="书名或作者，如：余华 / 论语"
            clearable
            style="width: 240px"
            @keyup.enter="onSearch"
          />
        </el-form-item>
        <el-form-item label="分类">
          <el-select
            v-model="category"
            placeholder="全部分类（较慢）"
            clearable
            filterable
            :loading="categoryLoading"
            style="width: 200px"
          >
            <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="上限">
          <el-input-number v-model="limit" :min="1" :max="100" :step="10" controls-position="right" />
        </el-form-item>
        <el-form-item>
          <IconButton type="primary" :loading="searching" :icon="Search" label="检索" inline-text="检索" desc="按关键词与分类检索书目" @click="onSearch" />
          <!-- T00810：随机浏览入口，紧邻检索按钮右侧，布局与菜单整体一致 -->
          <IconButton :loading="searching" :icon="Sort" label="随机" inline-text="随机" desc="随机抽取书目浏览" @click="onRandom" />
          <IconButton :disabled="searching" :icon="Refresh" label="刷新分类" inline-text="刷新分类" desc="重新拉取书源分类列表" @click="onRefreshCategories" />
        </el-form-item>
      </el-form>
      <p v-if="categoryError" class="category-error" role="status">{{ categoryError }}</p>

      <!-- 结果元信息：把「扫描范围 / 失败分类」显式回传，避免被误读为「书源里没有」 -->
      <div v-if="searched" class="result-meta">
        <el-tag size="small" type="info">命中 {{ hits.length }} 条</el-tag>
        <el-tag size="small" type="info">{{ scanScopeLabel }}</el-tag>
        <el-tag v-if="failedCategories.length" size="small" type="warning">
          {{ failedCategories.length }} 个分类拉取失败：{{ failedCategories.join('、') }}
        </el-tag>
        <span v-if="indexStaleForQuery" class="meta-hint stale-hint">
          索引数据为 {{ indexAgeDays }} 天前，正在后台自动更新——本次结果可能不含最新书籍。
        </span>
        <span v-else-if="indexReadyForQuery" class="meta-hint">结果来自本地索引（毫秒级）。</span>
        <span v-else-if="!category" class="meta-hint">索引未就绪时，未限定分类的搜索需先构建索引；可先选分类。</span>
      </div>
    </el-card>

    <!-- 结果表 -->
    <el-card shadow="never" class="result-card">
      <!-- C103：加入待讲书单前先定归属频道。占位素材不带 channel_id 会落在所有频道视图之外，
           而按钮此前照样说「已加入」——链路断在无人可见的地方。 -->
      <div class="result-meta">
        <span>加入待讲书单时归属频道：</span>
        <el-select
          v-model="planChannelId"
          aria-label="选择待讲书单归属频道"
          placeholder="请选择听书频道（必选）"
          filterable
          style="width: 220px"
        >
          <el-option v-for="c in bookChannels" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <span v-if="channelsError" class="meta-hint channel-error">
          {{ channelsError }}
          <el-link type="primary" :underline="false" @click="loadChannels">重试</el-link>
        </span>
        <span v-else-if="!bookChannels.length" class="meta-hint channel-error">
          暂无听书频道，请先在「频道管理」创建听书频道后再加入书单。
        </span>
        <span v-else class="meta-hint">
          未选频道时「加入书单」不会提交；书稿仍需到「素材录入」上传后才会进入该频道的讲书稿书单。
        </span>
      </div>
      <!-- C106：加入书单后端已返回 material_id，此前只弹一句「已加入」，
           用户没有任何可点的地方去补齐书稿。这里落一条带链接的去向。 -->
      <el-alert
        v-if="lastAdded"
        class="last-added"
        :type="lastAdded.created ? 'success' : 'info'"
        show-icon
        @close="lastAdded = null"
      >
        <template #title>
          《{{ lastAdded.title }}》{{ lastAdded.created ? '已加入待讲书单' : '已在素材库中' }}<template v-if="lastAdded.channelName">（{{ lastAdded.channelName }}）</template><template v-if="lastAdded.materialId">（素材 #{{ lastAdded.materialId }}）</template>
          <router-link
            v-if="lastAdded.materialId"
            class="last-added-link"
            :to="{ path: '/channels/material-library', query: { materialId: lastAdded.materialId } }"
          >
            去素材库补齐书稿 →
          </router-link>
        </template>
      </el-alert>
      <!-- T02626：检索/随机失败上屏错误态 + 重试；已有旧结果时标注为上次成功的数据 -->
      <ListLoadError
        v-if="searchError"
        :message="searchError"
        :stale="hits.length > 0"
        :retrying="searching"
        @retry="retrySearch"
      />
      <el-table data-guide="ebooks-results" :data="hits" v-loading="searching" stripe style="width: 100%">
        <el-table-column type="index" width="56" label="#" />
        <el-table-column prop="title" label="书名" min-width="240" show-overflow-tooltip />
        <el-table-column prop="author" label="作者" width="180" show-overflow-tooltip />
        <el-table-column prop="category" label="分类" width="120" />
        <el-table-column label="下载" width="130" fixed="right">
          <template #default="{ row }">
            <!-- T05732：随机/检索结果统一在此列提供书源下载链接；无链接行不再渲染空跳转 -->
            <el-link v-if="row.url" type="primary" :href="row.url" target="_blank" rel="noopener">
              打开链接 ↗
            </el-link>
            <span v-else class="no-url">-</span>
          </template>
        </el-table-column>
        <!-- T00626：一键加入待讲书单（写素材占位，运营据此补齐书稿） -->
        <el-table-column label="待讲书单" width="130" fixed="right">
          <template #default="{ row }">
            <IconButton
              size="small"
              :loading="draftingUrls.has(row.url)"
              :disabled="!!searchError"
              :icon="Check"
              label="加入书单"
              inline-text="加入书单"
              :desc="planChannelId
                ? `把该书加入「${channelName(planChannelId)}」的待讲书单（素材库占位，书稿另需上传）`
                : '先在上方选择归属频道'"
              @click="onAddToBookList(row)"
            />
          </template>
        </el-table-column>
        <template #empty>
          <!-- T02626：失败态不出「点击检索开始浏览」——用户已经点过了 -->
          <el-empty
            v-if="!searchError"
            :description="emptyDescription"
            :image-size="90"
          />
        </template>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
/**
 * 找书工具（T00601 / T00603）：书源检索 → 人工取件 → 素材录入上传入库。
 *
 * 职责边界（与后端一致）：
 * - 本页只做「检索」；下载在城通网盘页面完成（无直链，程序化取件不可行）；
 * - 取件后走既有「素材录入」（支持 .epub/.docx/.html/.txt/.md）入库，再由频道工作流改写。
 */
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Refresh, Search, Sort, Check } from '@element-plus/icons-vue'
import { ElMessage } from '../../utils/message'
import { formatDuration, metricText } from '../../utils/format'
import {
  createDraftMaterial,
  getEbookCategories,
  getEbookIndexStatus,
  getRandomEbooks,
  rebuildEbookIndex,
  searchEbooks,
} from '../../api/ebooks'
import { listChannels } from '../../api/channels'
import ListLoadError from '../../components/ListLoadError.vue'

const keyword = ref('')
const category = ref('')
const limit = ref(20)

// C103：加入待讲书单前必须选归属频道。占位素材不带 channel_id 时落库为 NULL——
// 既不在该频道的讲书稿候选里（候选按频道过滤），也不在任何频道视图的素材库里，
// 而按钮却写着「已加入书单」，链路就断在这里。
const channels = ref([])
const planChannelId = ref(null)
const channelsError = ref('')
const bookChannels = computed(() => channels.value.filter((c) => c.channel_type === 'audiobook'))

const categories = ref([])
const categoryLoading = ref(false)
const categoryError = ref('')

const hits = ref([])
const scannedCategories = ref([])
// 索引检索/随机会回传合成标记 index(N 分类)，它表示「查了覆盖 N 个分类的全量索引」，
// 不是只扫描了 1 个分类；直接取数组长度会显示成「扫描 1 个分类」，属于事实错误。
const scanScopeLabel = computed(() => {
  const items = scannedCategories.value
  if (items.length === 1) {
    const scope = /^index\((\d+)\s*分类\)$/.exec(items[0])
    if (scope) return `索引全量 ${scope[1]} 个分类`
  }
  return `扫描 ${items.length} 个分类`
})
const failedCategories = ref([])
const searching = ref(false)
const searched = ref(false)
// T02626：检索/随机失败必须与「还没检索」分开。此前失败后 searched 仍为 false，
// 空态写着「点击检索开始浏览」——用户明明点了，界面却像什么都没发生。
const searchError = ref('')
// 重试要回到用户上一次按的那条路径（检索 / 随机），不能一律当成关键词检索
const lastMode = ref('search')
// 空态说明按当前查询范围给下一步：分类筛选下再说「先选分类」会自相矛盾
const emptyDescription = computed(() => {
  if (!searched.value) return '点击「检索」或「随机」开始浏览'
  if (lastMode.value === 'random') return '随机没有抽取到书目，可稍后重试'
  if (category.value) return `「${category.value}」分类下没有匹配的书目（可换关键词或清空分类）`
  return '没有匹配的书目（可尝试换关键词或先选分类）'
})

// 索引状态（T00612：全量检索走本地索引，避免全量抓取超时）
const indexInfo = ref({ book_count: 0, category_count: 0, built_at: null, build: {} })
const indexReady = ref(false)
const indexReadyForQuery = ref(false)
// T00619：本次检索所用索引是否已过期（后端随响应回传）
const indexStaleForQuery = ref(false)
// T00626：正在加入待讲书单的 url 集合（不同行可并发，loading 不互相覆盖）
const draftingUrls = ref(new Set())
// C106：最近一次加入书单的结果（含后端返回的 material_id），渲染成可点击的去向
const lastAdded = ref(null)
// 切换归属频道后，上一条「已加入」提示指向的频道已经不是当前选择，必须撤掉
watch(planChannelId, () => {
  lastAdded.value = null
})
const indexAgeDays = ref(null)
let pollTimer = null

const building = computed(() => !!(indexInfo.value.build && indexInfo.value.build.running))

// T05719：构建进度条所需的派生量（从后端 /ebooks/index/status 的 build 状态计算）
// 单位展示统一走 utils/format.js 的 metricText（T02709 / FR-UX-501），不要在插值后写死 '%'
const PROGRESS_PERCENT_META = { label: '', display: { unit: '%' } }
const buildTotal = computed(() => indexInfo.value.build?.total || 0)
const buildDone = computed(() => indexInfo.value.build?.done || 0)
const buildError = computed(() => indexInfo.value.build?.error || '')
// 百分比：总数未知时归 0（界面另给「初始化中」提示）；接近完成时封顶 99%，
// 避免「构建中」分支提前显示 100% 而实际 running 尚未翻转为 false
const buildPercent = computed(() => {
  const total = buildTotal.value
  if (!total) return 0
  return Math.min(99, Math.round((buildDone.value / total) * 100))
})
const buildPercentText = computed(() => metricText(buildPercent.value, PROGRESS_PERCENT_META))
// 预计剩余时间：用「已用时间 / 已完成数」估平均速度，再按剩余数折算（每次轮询刷新时重算）；
// 秒→分/时的换算统一交给 formatDuration（T02709），避免 PC/移动端口径分叉
const buildEtaText = computed(() => {
  const b = indexInfo.value.build || {}
  const total = b.total || 0
  const done = b.done || 0
  const started = b.started_at
  if (!total || !done || !started) return ''
  const startedMs = new Date(started).getTime()
  if (Number.isNaN(startedMs)) return ''
  const elapsedSec = (Date.now() - startedMs) / 1000
  if (elapsedSec <= 0 || done <= 0) return ''
  const rate = done / elapsedSec // 分类/秒
  if (rate <= 0) return ''
  const remainingSec = (total - done) / rate
  if (!isFinite(remainingSec) || remainingSec <= 0) return ''
  return formatDuration(Math.ceil(remainingSec))
})

// C103：按钮 tooltip 里点名要加入哪个频道，让「加入待讲书单」和落库位置对得上
const channelName = (id) => channels.value.find((c) => c.id === id)?.name || ''

async function loadCategories(force = false) {
  categoryLoading.value = true
  categoryError.value = ''
  try {
    const data = await getEbookCategories(force)
    categories.value = data?.categories || []
    if (!categories.value.length) {
      categoryError.value = '书源暂无可用分类，暂时无法按分类检索；可点「刷新分类」重试。'
    }
  } catch (e) {
    // 分类拉取失败不阻断「已构建索引」的关键词全量检索；但必须留下持久提示与重试入口
    categoryError.value = '书源分类加载失败，暂时无法按分类检索；可点「刷新分类」重试。'
    ElMessage.warning('书源分类拉取失败，请点「刷新分类」重试；索引就绪后也可直接用关键词全量检索')
    console.error('[book-finder] 书源分类拉取失败', {
      status: e?.response?.status,
      message: e?.message,
    })
  } finally {
    categoryLoading.value = false
  }
}

function onRefreshCategories() {
  loadCategories(true)
}

async function loadChannels() {
  channelsError.value = ''
  try {
    channels.value = (await listChannels()) || []
  } catch (e) {
    channels.value = []
    channelsError.value = '频道列表加载失败，暂时无法加入待讲书单。'
    ElMessage.warning('频道列表加载失败，请点结果表上方的「重试」后再加入书单')
  }
}

/**
 * T00626：把命中的书加入待讲书单（写一条"待上传书稿"的素材占位，url 去重幂等）。
 * 取件仍人工：下载 EPUB/DOCX 后到「素材录入」上传，素材占位随之被替换/补齐。
 */
async function onAddToBookList(row) {
  // C103：归属频道必选。没有频道，这条占位素材在任何频道视图里都不存在，
  // 点完按钮却收到「已加入待讲书单」，等于界面声称了一件没有发生的事。
  if (!planChannelId.value) {
    ElMessage.warning('请先在结果表上方选择听书频道，再加入待讲书单')
    return
  }
  if (!bookChannels.value.some((c) => c.id === planChannelId.value)) {
    ElMessage.warning('「找书工具」只能把书加入听书频道，请重新选择听书频道')
    return
  }
  if (draftingUrls.value.has(row.url)) return
  // 归属频道在发请求前冻结：请求在途时用户切频道，不能再改写这次提交的目标。
  const channelId = planChannelId.value
  const channelLabel = channelName(channelId)
  draftingUrls.value.add(row.url)
  try {
    const data = await createDraftMaterial({
      title: row.title,
      author: row.author,
      category: row.category,
      url: row.url,
      channel_id: channelId,
    })
    if (data?.created === false) {
      ElMessage.info(data?.message || '该书已在素材库中')
    } else {
      ElMessage.success(data?.message || '已加入待讲书单')
    }
    // C106：接口一直有 material_id，只弹 toast 等于把「去哪儿补齐书稿」这条线索丢了。
    // 但请求在途时已切到别的归属频道：不能再把旧频道的提示挂在当前选择下面。
    if (planChannelId.value === channelId) {
      lastAdded.value = {
        materialId: data?.material_id ?? null,
        title: row.title,
        channelId,
        channelName: channelLabel,
        created: data?.created !== false,
      }
    }
  } catch (e) {
    // 错误提示由拦截器统一处理
  } finally {
    draftingUrls.value.delete(row.url)
  }
}

/**
 * 统一结果落表：检索与随机共用同一套元信息赋值，避免两处漂移。
 * 后端在检索/随机时若发现索引过期/缺失会自动触发后台重建 → 起轮询让用户看到进度。
 */
function applyResult(data) {
  hits.value = data?.hits || []
  // C106：结果表换了，「上一本加入去向」指向的素材行可能已不在当前列表里，
  // 留着会让人以为它属于这次检索结果。
  lastAdded.value = null
  scannedCategories.value = data?.scanned_categories || []
  failedCategories.value = data?.failed_categories || []
  indexReadyForQuery.value = !!data?.index_ready
  indexStaleForQuery.value = !!data?.index_stale
  indexAgeDays.value = data?.index_age_days ?? null
  if (data?.auto_rebuild?.triggered) startPolling()
  searched.value = true
  searchError.value = ''
}

function friendlyLoadError(e, fallback) {
  const raw = e?.response?.data?.message || e?.message || fallback
  if (
    e?.code === 'ECONNABORTED'
    || /timeout of \d+ms exceeded|timed out|ERR_TIMED_OUT/i.test(raw)
  ) {
    return '书源响应超时：首次加载分类可能较慢，请稍后重试，或先选择具体分类'
  }
  if (/Network Error|ERR_NETWORK|ERR_CONNECTION/i.test(raw)) {
    return '网络异常：无法连接书源服务，请检查网络后重试'
  }
  return raw
}

/**
 * T00810：随机抽取——从书源索引无重复抽取 10 本（不足返回全部），渲染到同一结果表。
 * 随机是「浏览发现」路径：不依赖关键词/分类输入（后端从全索引抽样），点击只切换 loading。
 */
async function onRandom() {
  lastMode.value = 'random'
  searching.value = true
  try {
    const data = await getRandomEbooks(10)
    applyResult(data)
  } catch (e) {
    // 索引未就绪（428）等业务错误由页面持续错误态承载；刷新一次状态便于用户看到构建进度
    searchError.value = friendlyLoadError(e, '随机书目加载失败')
    console.error('[book-finder] 随机书目加载失败', { status: e?.response?.status, message: searchError.value })
    // 428 表示后端已自动开始构建索引；启动轮询，让状态条从「构建中」开始动，而不是停在一次错误态
    if (e?.code === 428) startPolling()
    // 不在失败路径上等状态接口：否则错误已上屏、按钮还保持 loading，用户无法立刻重试
    loadIndexStatus()
  } finally {
    searching.value = false
  }
}

async function onSearch() {
  const kw = keyword.value.trim()
  if (!kw) {
    ElMessage.warning('请输入关键词（书名或作者）')
    return
  }
  // 未选分类且索引未就绪：先说明机制并触发构建，避免请求挂到超时（T00612 根因）
  if (!category.value && !indexReady.value) {
    ElMessage.warning('全量搜索需要先构建书源索引，已开始构建；也可选择具体分类缩小范围后检索')
    await onRebuildIndex()
    return
  }
  lastMode.value = 'search'
  searching.value = true
  try {
    const data = await searchEbooks({ keyword: kw, category: category.value, limit: limit.value })
    applyResult(data)
  } catch (e) {
    // 索引缺失（428）等业务错误由页面持续错误态承载；刷新一次状态便于用户看到进度
    searchError.value = friendlyLoadError(e, '书目检索失败')
    console.error('[book-finder] 书目检索失败', {
      status: e?.response?.status,
      keyword: kw,
      category: category.value || null,
      message: searchError.value,
    })
    // 428 表示后端已开始构建索引；启动轮询，失败态之外还能看到真实进度
    if (e?.code === 428) startPolling()
    // 不在失败路径上等状态接口，避免错误已上屏、按钮还在 loading
    loadIndexStatus()
  } finally {
    searching.value = false
  }
}

/** T02626：错误态重试——沿用用户上一次选择的那条路径 */
function retrySearch() {
  if (lastMode.value === 'random') onRandom()
  else onSearch()
}

function formatTime(iso) {
  if (!iso) return '-'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString()
}

async function loadIndexStatus() {
  try {
    const data = await getEbookIndexStatus()
    indexInfo.value = data || {}
    indexReady.value = !!data?.ready
    // 构建结束（running=false 且有结果）后停止轮询
    if (!building.value && pollTimer) {
      clearInterval(pollTimer)
      pollTimer = null
    }
  } catch (e) {
    // 状态查询失败不阻断检索
  }
}

function startPolling() {
  if (pollTimer) return
  pollTimer = setInterval(loadIndexStatus, 3000)
}

async function onRebuildIndex() {
  try {
    await rebuildEbookIndex()
    ElMessage.success('索引构建已开始，完成后即可全量搜索（约 2-5 分钟）')
    await loadIndexStatus()
    startPolling()
  } catch (e) {
    // 错误提示由请求拦截器统一处理
  }
}

onMounted(async () => {
  loadCategories()
  loadIndexStatus()
  // C103：频道列表拉不到时下拉会是空的——必须可见，否则用户以为「没有频道可归属」
  await loadChannels()
})

onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.book-finder .search-card {
  margin-bottom: 12px;
}
.book-finder .index-card {
  margin-bottom: 12px;
}
.book-finder .index-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
/* T05719：构建进度条在状态行内占用一行弹性宽度，与标签/文本/重建按钮同行排列 */
.book-finder .index-progress {
  flex: 1 1 200px;
  max-width: 360px;
  margin: 0 2px;
}
.book-finder .stale-hint {
  color: var(--el-color-warning, #e6a23c);
}
.book-finder .category-error {
  margin: 8px 0 0;
  color: var(--el-color-warning, #e6a23c);
  font-size: 12px;
  line-height: 18px;
}
.book-finder .channel-error {
  color: var(--el-color-danger, #f56c6c);
}
.book-finder .index-text {
  color: var(--el-text-color-regular, #606266);
  font-size: 13px;
  margin-right: auto;
}
.book-finder .result-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.book-finder .meta-hint {
  color: var(--el-text-color-secondary, #909399);
  font-size: 12px;
}
/* C106：加入书单后的去向条，紧跟频道选择行，不挤占结果表 */
.book-finder .last-added {
  margin-bottom: 12px;
}
.book-finder .last-added-link {
  margin-left: 8px;
  color: var(--el-color-primary);
  text-decoration: none;
}
.book-finder .last-added-link:hover {
  text-decoration: underline;
}
</style>
