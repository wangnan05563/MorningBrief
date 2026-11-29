<template>
  <div data-guide="about-page" class="page-container about-page">
    <!-- 页面标题只对读屏可见：视觉上的标题由顶部导航面包屑承担，
         但不能让读屏用户在没有 h1 的页面上失去标题起点。 -->
    <h1 class="sr-only">关于</h1>

    <!-- 元信息加载失败需要页内持久说明与重试；全局 toast 会消失，不能作为唯一提示 -->
    <div v-if="aboutError" class="about-error" role="alert" data-testid="about-error">
      <span>{{ aboutError }}</span>
      <el-button link type="danger" size="small" @click="loadAbout">重试</el-button>
    </div>

    <!-- 品牌卡：版本号 + 检查更新 -->
    <section data-guide="about-brand" class="card-soft brand-card" aria-labelledby="about-brand-heading">
      <h2 id="about-brand-heading" class="sr-only">版本与更新</h2>
      <div class="brand-row">
        <!-- Logo：薄荷青渐变 + 首字母 M -->
        <div class="brand-logo" aria-hidden="true">M</div>
        <!-- 元信息是异步取的真实值：先用骨架占位，避免先闪「版本：--」再跳成真实版本 -->
        <div v-if="aboutLoading" class="brand-info" data-testid="about-brand-skeleton">
          <el-skeleton :rows="2" animated />
        </div>
        <div v-else class="brand-info">
          <div class="version-row">
            <span class="version-label">版本：{{ info.version }}</span>
            <IconButton :icon="CopyDocument" label="复制版本号" desc="复制完整版本号到剪贴板" inline-text="复制" @click="copyVersion" />
          </div>
          <div class="meta-row">
            <span>发布于 {{ info.build_date }}</span>
            <span v-if="showSha" class="git-sha">@{{ info.git_sha }}</span>
          </div>
        </div>
        <div class="update-btn-wrap">
          <!-- 检查结果只画在图标颜色上时，读屏用户听不到任何变化；用 live region 补播报 -->
          <span class="sr-only" role="status" aria-live="polite" data-testid="update-announcement">{{ updateAnnouncement }}</span>
          <!-- 一键升级进度（T00879）：下载中展示进度条，终态提示重启/错误重试 -->
          <div v-if="upgradeState.active" class="upgrade-panel">
            <div v-if="upgradeState.state === 'error'" class="upgrade-error-row">
              <IconButton type="danger" plain :icon="Refresh" label="升级失败，重试" desc="重新执行一键升级" inline-text="重试升级" :btn-style="{ color: '#a33a35', borderColor: '#e9b3af', backgroundColor: '#fff1f0' }" @click="runUpgrade" />
              <span class="upgrade-msg">{{ upgradeState.error }}</span>
            </div>
            <template v-else>
              <div v-if="upgradeState.warning" class="upgrade-error-row">
                <span class="upgrade-msg">{{ upgradeState.warning }}</span>
                <IconButton
                  plain
                  :icon="Refresh"
                  label="刷新升级状态"
                  desc="立即重新查询一次升级进度"
                  inline-text="刷新状态"
                  @click="retryUpgradeStatus"
                />
              </div>
              <div class="upgrade-line" role="status" aria-live="polite">
                <el-icon class="is-loading upgrade-spin"><Loading /></el-icon>
                <span class="upgrade-msg">{{ upgradeState.message }}</span>
              </div>
              <el-progress
                v-if="upgradeState.state === 'downloading' && upgradeState.percent >= 0"
                :percentage="upgradeState.percent"
                :stroke-width="6"
                class="upgrade-progress"
              />
            </template>
          </div>

          <!-- 六态按钮：idle / loading / latest / newer / unavailable / error -->
          <template v-else>
            <IconButton
              v-if="updateState.kind === 'idle'"
              type="primary"
              :icon="Refresh"
              label="检查更新"
              desc="检查 GitHub 是否有新版本"
              inline-text="检查更新"
              @click="runCheckUpdate"
            />
            <IconButton
              v-else-if="updateState.kind === 'loading'"
              loading
              :icon="Refresh"
              label="检查中…"
              desc="正在检查 GitHub 新版本"
              inline-text="检查中…"
            />
            <IconButton
              v-else-if="updateState.kind === 'latest'"
              type="success"
              :icon="CircleCheckFilled"
              plain
              label="已是最新"
              desc="当前已是最新版本"
              inline-text="已是最新"
              :btn-style="{ color: '#2e7d4f', borderColor: '#9fd4b1', backgroundColor: '#eef8f1' }"
            />
            <div v-else-if="updateState.kind === 'newer'" class="newer-btns">
              <IconButton type="primary" :icon="Download" :label="`立即更新 (${updateState.latest})`" desc="下载并安装新版本" inline-text="立即更新" @click="runUpgrade" />
              <IconButton plain :icon="Top" label="查看详情" desc="打开版本发布页" inline-text="查看详情" @click="openRelease" />
            </div>
            <!-- 检查未完成：显示原因并提供重试，不得伪装成「已是最新」（M94） -->
            <div v-else-if="updateState.kind === 'unavailable'" class="unavailable-row">
              <IconButton
                type="warning"
                plain
                :icon="Refresh"
                label="无法确认，点击重试"
                desc="更新检查未完成，点击重新检查"
                inline-text="重试检查"
                :btn-style="{ color: '#8a5a12', borderColor: '#e4c184', backgroundColor: '#fff8ea' }"
                @click="runCheckUpdate"
              />
              <span class="update-hint">{{ updateState.error }}</span>
            </div>
            <IconButton
              v-else
              type="danger"
              plain
              :icon="Refresh"
              :label="updateState.reason === 'network' ? '网络异常，点击重试' : '服务异常，点击重试'"
              desc="重新检查更新"
              inline-text="重试检查"
              :btn-style="{ color: '#a33a35', borderColor: '#e9b3af', backgroundColor: '#fff1f0' }"
              @click="runCheckUpdate"
            />
          </template>
        </div>
      </div>
    </section>

    <!-- 系统元信息卡：Python 版本 + 平台 + 产品名 -->
    <section class="card-soft meta-card" aria-labelledby="about-meta-heading">
      <h2 id="about-meta-heading" class="sr-only">系统信息</h2>
      <el-skeleton v-if="aboutLoading" :rows="2" animated data-testid="about-meta-skeleton" />
      <div v-else class="meta-grid">
        <div class="meta-item">
          <span class="meta-label">产品</span>
          <span class="meta-value">{{ info.product }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">Python</span>
          <span class="meta-value">{{ info.python }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">平台</span>
          <span class="meta-value">{{ info.platform }}</span>
        </div>
        <div class="meta-item">
          <span class="meta-label">Git SHA</span>
          <span class="meta-value mono">{{ info.git_sha }}</span>
        </div>
      </div>
    </section>

    <!-- 资源入口：站内用路由链接、弹窗用按钮、外链用真实链接；
         原先整行是 div，键盘用户无法进入任何一个入口。 -->
    <section class="card-soft menu-card" aria-labelledby="about-links-heading">
      <h2 id="about-links-heading" class="sr-only">资源入口</h2>
      <component
        :is="item.key === 'licenses' ? 'button' : 'a'"
        v-for="(item, idx) in menuItems"
        :key="item.key"
        class="menu-item"
        :class="{ 'no-border': idx === menuItems.length - 1 }"
        :type="item.key === 'licenses' ? 'button' : undefined"
        :href="menuHref(item)"
        :target="item.external ? '_blank' : undefined"
        :rel="item.external ? 'noopener noreferrer' : undefined"
        :aria-haspopup="item.key === 'licenses' ? 'dialog' : undefined"
        @click.prevent="handleMenuClick(item)"
      >
        <span class="menu-label">{{ item.label }}</span>
        <el-icon class="menu-arrow"><TopRight /></el-icon>
      </component>
    </section>

    <!-- 页脚 -->
    <div class="footer">
      <div class="footer-text">© {{ year }} MorningBrief · 语音新闻播报平台</div>
      <!-- 免责声明不能只藏在 hover tooltip 里：键盘、触屏和读屏都拿不到 -->
      <div class="footer-disclaimer">本工具仅供个人研究学习，详见 README 中的「风险免责」</div>
    </div>

    <!-- 开源软件声明 Modal -->
    <el-dialog
      v-model="licensesOpen"
      title="开源软件声明"
      width="720px"
      destroy-on-close
    >
      <el-input
        v-model="licenseSearch"
        placeholder="搜索依赖名 / 许可证…"
        aria-label="搜索依赖名或许可证"
        :prefix-icon="Search"
        clearable
        style="margin-bottom: 16px"
      />
      <div class="license-list">
        <div v-if="filteredLicenses.length === 0" class="license-empty" role="status" aria-live="polite">
          <span>未找到匹配的依赖</span>
          <el-button
            v-if="licenseSearch.trim()"
            link
            type="primary"
            size="small"
            data-testid="license-empty-clear"
            @click="licenseSearch = ''"
          >清空搜索</el-button>
        </div>
        <div v-for="dep in filteredLicenses" :key="dep.name" class="license-item">
          <a :href="dep.repo" target="_blank" rel="noopener noreferrer" class="license-name">
            {{ dep.name }}
            <span class="license-version">@{{ dep.version }}</span>
          </a>
          <el-tag size="small" type="info">{{ dep.license }}</el-tag>
        </div>
      </div>
      <template #footer>
        <span class="dialog-footer-tip">以运行时实际安装为准</span>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from '../../utils/message'
import { dangerConfirm } from '../../utils/dangerConfirm'
import {
  Refresh, CopyDocument, CircleCheckFilled, Top, TopRight, Search, Download, Loading,
} from '@element-plus/icons-vue'
import { getAbout, checkUpdate, startUpgrade, getUpgradeStatus } from '../../api/about'
import { buildRepoLinks } from '../../utils/links'
import { API_DOCS_PATH } from '../../utils/appPath'

const router = useRouter()

// API 失败时的兜底值，确保 UI 不白屏
// repo_url 为空意味着「后端未配置代码仓库」，此时项目类外链入口整体隐藏
const FALLBACK_INFO = {
  product: 'MorningBrief',
  version: '--',
  build_date: '--',
  git_sha: 'unknown',
  python: '--',
  platform: '--',
  repo_url: '',
  docs_enabled: false,
}

const info = ref({ ...FALLBACK_INFO })
const aboutError = ref('')
const aboutLoading = ref(true)

// 检查更新状态机：idle → loading → (latest | newer | unavailable | error)
// latest 3s 后自动回 idle；newer/unavailable/error 为终态（unavailable=没能确认，不是没更新）
const updateState = ref({ kind: 'idle' })

// 检查更新结果只体现在图标和颜色上，补一份读屏可播报的状态文本。
// 文本为空时不要写入「无更新」等猜测性结论——idle 就是尚未检查。
const updateAnnouncement = computed(() => {
  const st = updateState.value
  switch (st.kind) {
    case 'loading':
      return '正在检查更新'
    case 'latest':
      return '已是最新版本'
    case 'newer':
      return `发现新版本 ${st.latest}`
    case 'unavailable':
      return `无法确认是否有新版本：${st.error || '请稍后重试'}`
    case 'error':
      return st.reason === 'network' ? '网络异常，更新检查失败' : '服务异常，更新检查失败'
    default:
      return ''
  }
})
let latestTimer = null
let autoCheckTimer = null
let mountDelayTimer = null
let isChecking = false

// 一键升级状态（T00879）：active 时进入升级进度面板；终态含 restarting/dev_staged/error
const upgradeState = ref({ active: false, state: 'idle', percent: -1, message: '', error: '', warning: '' })
let pollTimer = null
// 轮询退避：连续失败按 2s→4s→…→30s 退避，达到上限后停自动轮询，
// 因为升级可能已在后台继续，不能把“查不到状态”伪装成“升级失败”并诱导重复下载。
const UPGRADE_POLL_BASE_MS = 2000
const UPGRADE_POLL_MAX_MS = 30000
const UPGRADE_POLL_MAX_FAILURES = 8
let pollFailures = 0

// 开源声明 Modal
const licensesOpen = ref(false)
const licenseSearch = ref('')

const year = new Date().getFullYear()

// git_sha 为 unknown 时不显示，避免误导用户
const showSha = computed(
  () => info.value.git_sha && info.value.git_sha !== 'unknown'
)

// 链接清单：2 个站内入口（开源声明 Modal、帮助文档 SPA 路由）+ 后端下发的仓库派生外链
// + 仅在开放了交互式文档时才出现的 API 文档。
// 曾经这里有 5 条 example.com 占位外链（用户协议/隐私条款/官方社区/报告问题/联系我们），
// 它们不是「以后会填」而是没人填过——占位地址会原样出厂并被当成官方入口，
// 故直接移除而非改名（FR-UX-404 / M101）。真实协议文本若需要，属产品决策，另单跟踪。
const menuItems = computed(() => {
  const items = [
    { key: 'help', label: '帮助文档', href: '/help', external: false },
    { key: 'licenses', label: '开源软件声明', href: '#licenses', external: false },
    ...buildRepoLinks(info.value.repo_url),
  ]
  if (info.value.docs_enabled) {
    items.push({ key: 'api', label: 'API 文档', href: API_DOCS_PATH, external: true })
  }
  return items
})

// 开源依赖清单由 scripts/gen-licenses.mjs 生成：版本取自 admin-web/package.json 与
// backend/requirements.txt，许可与仓库取自已安装包的元数据。不要手改本块；改依赖后运行
// `npm run gen:licenses`，再跑 `npm run validate:nav && npm run test:nav`。
// 构建期由 scripts/validate-nav.mjs 逐条对账兜底（缺失/多余/版本不符都让构建失败）。
// <licenses>
const licenses = [
  { name: '@element-plus/icons-vue', version: '^2.3.0', license: 'MIT', repo: 'https://github.com/element-plus/element-plus-icons' },
  { name: '@playwright/test', version: '^1.61.1', license: 'Apache-2.0', repo: 'https://github.com/microsoft/playwright' },
  { name: '@vitejs/plugin-vue', version: '^5.0.0', license: 'MIT', repo: 'https://github.com/vitejs/vite-plugin-vue' },
  { name: 'aiosqlite', version: '0.19.0', license: 'MIT', repo: 'https://github.com/omnilib/aiosqlite' },
  { name: 'apscheduler', version: '3.10.4', license: 'MIT', repo: 'https://github.com/agronholm/apscheduler' },
  { name: 'axios', version: '^1.6.0', license: 'MIT', repo: 'https://github.com/axios/axios' },
  { name: 'bcrypt', version: '4.1.2', license: 'Apache-2.0', repo: 'https://github.com/pyca/bcrypt' },
  { name: 'cachetools', version: '5.3.3', license: 'MIT', repo: 'https://github.com/tkem/cachetools' },
  { name: 'chart.js', version: '^4.4.0', license: 'MIT', repo: 'https://github.com/chartjs/Chart.js' },
  { name: 'colorama', version: '0.4.6', license: 'BSD-3-Clause', repo: 'https://github.com/tartley/colorama' },
  { name: 'cos-python-sdk-v5', version: '1.9.30', license: 'MIT', repo: 'https://www.qcloud.com' },
  { name: 'dayjs', version: '^1.11.0', license: 'MIT', repo: 'https://github.com/iamkun/dayjs' },
  { name: 'edge-tts', version: '7.3.1', license: 'LGPL-3.0', repo: 'https://github.com/rany2/edge-tts' },
  { name: 'element-plus', version: '^2.14.2', license: 'MIT', repo: 'https://github.com/element-plus/element-plus' },
  { name: 'eslint', version: '^9.39.4', license: 'MIT', repo: 'https://github.com/eslint/eslint' },
  { name: 'eslint-plugin-import', version: '^2.32.0', license: 'MIT', repo: 'https://github.com/import-js/eslint-plugin-import' },
  { name: 'eslint-plugin-vue', version: '^10.11.1', license: 'MIT', repo: 'https://github.com/vuejs/eslint-plugin-vue' },
  { name: 'fastapi', version: '0.110.0', license: 'MIT', repo: 'https://github.com/tiangolo/fastapi' },
  { name: 'feedparser', version: '6.0.11', license: 'BSD-2-Clause', repo: 'https://github.com/kurtmckee/feedparser' },
  { name: 'globals', version: '^17.13.0', license: 'MIT', repo: 'https://github.com/sindresorhus/globals' },
  { name: 'httpx', version: '0.27.0', license: 'BSD-3-Clause', repo: 'https://github.com/encode/httpx' },
  { name: 'jieba', version: '0.42.1', license: 'MIT', repo: 'https://github.com/fxsjy/jieba' },
  { name: 'loguru', version: '0.7.2', license: 'MIT', repo: 'https://github.com/Delgan/loguru' },
  { name: 'openai', version: '1.12.0', license: 'Apache-2.0', repo: 'https://github.com/openai/openai-python' },
  { name: 'pinia', version: '^2.1.0', license: 'MIT', repo: 'https://github.com/vuejs/pinia' },
  { name: 'pyahocorasick', version: '2.3.1', license: 'BSD-3-Clause AND Public-Domain', repo: 'https://github.com/WojciechMula/pyahocorasick' },
  { name: 'pydantic-settings', version: '2.1.0', license: 'MIT', repo: 'https://github.com/pydantic/pydantic-settings' },
  { name: 'pyjwt', version: '2.8.0', license: 'MIT', repo: 'https://github.com/jpadilla/pyjwt' },
  { name: 'PyMuPDF', version: '1.28.2', license: 'AGPL-3.0', repo: 'https://github.com/pymupdf/pymupdf' },
  { name: 'pytest', version: '8.4.2', license: 'MIT', repo: 'https://github.com/pytest-dev/pytest' },
  { name: 'pytest-asyncio', version: '0.24.0', license: 'Apache-2.0', repo: 'https://github.com/pytest-dev/pytest-asyncio' },
  { name: 'python-dotenv', version: '1.0.1', license: 'BSD-3-Clause', repo: 'https://github.com/theskumar/python-dotenv' },
  { name: 'python-multipart', version: '0.0.9', license: 'Apache-2.0', repo: 'https://github.com/andrew-d/python-multipart' },
  { name: 'pyyaml', version: '6.0.1', license: 'MIT', repo: 'https://github.com/yaml/pyyaml' },
  { name: 'sass', version: '^1.72.0', license: 'MIT', repo: 'https://github.com/sass/dart-sass' },
  { name: 'selectolax', version: '0.4.10', license: 'MIT', repo: 'https://github.com/rushter/selectolax' },
  { name: 'slowapi', version: '0.1.9', license: 'MIT', repo: 'https://github.com/laurents/slowapi' },
  { name: 'sqlalchemy', version: '2.0.25', license: 'MIT', repo: 'https://www.sqlalchemy.org' },
  { name: 'tenacity', version: '8.2.3', license: 'Apache-2.0', repo: 'https://github.com/jd/tenacity' },
  { name: 'unplugin-auto-import', version: '^0.17.0', license: 'MIT', repo: 'https://github.com/unplugin/unplugin-auto-import' },
  { name: 'unplugin-vue-components', version: '^0.26.0', license: 'MIT', repo: 'https://github.com/unplugin/unplugin-vue-components' },
  { name: 'uvicorn', version: '0.27.0', license: 'BSD-3-Clause', repo: 'https://github.com/encode/uvicorn' },
  { name: 'vite', version: '^5.2.0', license: 'MIT', repo: 'https://github.com/vitejs/vite' },
  { name: 'vue', version: '^3.4.0', license: 'MIT', repo: 'https://github.com/vuejs/core' },
  { name: 'vue-chartjs', version: '^5.3.0', license: 'MIT', repo: 'https://github.com/apertureless/vue-chartjs' },
  { name: 'vue-eslint-parser', version: '^10.4.1', license: 'MIT', repo: 'https://github.com/vuejs/vue-eslint-parser' },
  { name: 'vue-router', version: '^4.3.0', license: 'MIT', repo: 'https://github.com/vuejs/router' },
].sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
// </licenses>

// 按搜索关键词过滤依赖
const filteredLicenses = computed(() => {
  const kw = licenseSearch.value.trim().toLowerCase()
  if (!kw) return licenses
  return licenses.filter(
    (d) => d.name.toLowerCase().includes(kw) || d.license.toLowerCase().includes(kw)
  )
})

// 加载系统元信息；失败时 FALLBACK 兜底，不阻塞 UI
async function loadAbout() {
  aboutError.value = ''
  aboutLoading.value = true
  try {
    // silent：页内已有持久错误说明与重试，避免再叠一条转瞬即逝的全局 toast
    const data = await getAbout({ silent: true })
    info.value = data
  } catch (e) {
    // 失败用 FALLBACK，不阻塞列表渲染；错误说明留在页内，不在 toast 消失后失忆
    aboutError.value = '系统元信息加载失败，当前显示为兜底值。请检查后端服务后重试。'
    console.error('加载系统元信息失败', e)
  } finally {
    aboutLoading.value = false
  }
}

// 将 GitHub 的 ISO 时间（如 2026-07-20T00:00:00Z）转为 YYYY-MM-DD（UTC+8）
// 检查更新拿到真实发布时间时，用于把「发布于」显示为 release 实际发布日，
// 而非过期的打包 build_date 硬编码值。
function _formatPublishedAt(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return ''
  // 转 UTC+8 后取日期部分，与后端 _CST 时区保持一致
  const cst = new Date(d.getTime() + 8 * 60 * 60 * 1000)
  const y = cst.getUTCFullYear()
  const m = String(cst.getUTCMonth() + 1).padStart(2, '0')
  const day = String(cst.getUTCDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

// 内部检查实现：自动/手动共用，避免重复代码
async function performCheck() {
  if (isChecking) return // 已有检查在进行中，跳过
  isChecking = true
  updateState.value = { kind: 'loading' }
  try {
    // silent：自动检查每 60 分钟一次，失败由按钮态承接；全局 toast 会在后台反复打扰
    const res = await checkUpdate({ silent: true })
    if (res.source !== 'remote') {
      // 后端没能确认远端版本（未配置仓库 / 仓库无 release / GitHub 限速 / 网络失败）。
      // 「没能确认」不等于「已是最新」——原先一律显示绿色「已是最新」，
      // 用户据此以为版本没问题（M94 的谎报形态）。改为独立终态 + 后端给的原文案。
      updateState.value = {
        kind: 'unavailable',
        error: res.error || '暂时无法确认是否有新版本',
        url: res.release_url,
      }
      return
    }
    if (res.has_update) {
      updateState.value = {
        kind: 'newer',
        url: res.release_url,
        latest: res.latest,
        publishedAt: res.published_at,
      }
      return
    }
    if (res.published_at) {
      // 已是最新但拿到了远端发布时间：把「发布于」替换为本次 release 的真实发布时间，
      // 而非过期的打包 build_date 硬编码值
      info.value = { ...info.value, build_date: _formatPublishedAt(res.published_at) }
    }
    _showLatest()
  } catch (e) {
    // axios 错误简易判定：网络中断通常无 response
    const isNetwork = !e?.response
    updateState.value = {
      kind: 'error',
      reason: isNetwork ? 'network' : 'server',
    }
  } finally {
    isChecking = false
  }
}

// 「已是最新」是 3 秒的瞬时反馈，随后自动回 idle 让按钮恢复可点击初始态。
// 定时器先清后设：反复检查会堆叠多个 timer，后到的定时器会把新状态又打回 idle。
function _showLatest() {
  updateState.value = { kind: 'latest' }
  if (latestTimer) {
    clearTimeout(latestTimer)
    latestTimer = null
  }
  latestTimer = setTimeout(() => {
    latestTimer = null
    if (updateState.value.kind === 'latest') {
      updateState.value = { kind: 'idle' }
    }
  }, 3000)
}

function runCheckUpdate() {
  performCheck()
}

function openRelease() {
  if (updateState.value.kind === 'newer') {
    window.open(updateState.value.url, '_blank', 'noopener,noreferrer')
  }
}

// 触发一键升级：先调起后端下载，再轮询进度直至进入终态
// 为什么轮询：后端下载整包耗时可达分钟级，POST 同步等待会占用 axios 连接，
// 改为立即返回 + 轮询 /about/upgrade/status，前端持续刷新进度条
async function runUpgrade() {
  // 一键升级会替换程序并重启服务，进行中的工作流/审核会中断（M95）
  const st = updateState.value
  const ok = await dangerConfirm({
    action: '立即更新',
    target: `当前版本 ${info.value?.version || '未知'} → ${st.latest || '最新版本'}`,
    scope: st.publishedAt ? `发布时间 ${st.publishedAt}` : '发布时间未知',
    lines: [
      '桌面端将在下载完成后自动替换文件并重启服务；',
      '重启会中断进行中的工作流与审核任务，请先确认队列为空；',
    ],
    links: st.url
      ? [{ label: '更新包来源：', text: 'Release 页面', url: st.url }]
      : [],
    irreversible: '升级后不支持在管理端内回滚，如需回退要手动重装旧版本。',
    confirmWord: 'UPDATE',
    confirmLabel: '开始更新',
  })
  if (!ok) return
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  upgradeState.value = {
    active: true,
    state: 'downloading',
    percent: -1,
    message: '正在准备更新包…',
    error: '',
    warning: '',
  }
  pollFailures = 0
  try {
    await startUpgrade()
  } catch (e) {
    // 启动失败（如未配置仓库/无更新包）给出可读提示与重试入口
    upgradeState.value = {
      active: true,
      state: 'error',
      percent: -1,
      message: '启动升级失败',
      error: e?.message || '请稍后重试',
      warning: '',
    }
    return
  }
  pollUpgradeStatus()
}

function stopUpgradePolling() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
}

async function pollUpgradeStatus() {
  stopUpgradePolling()
  try {
    const s = await getUpgradeStatus()
    // 一次成功即清零失败计数，避免偶发抖动累积到暂停阈值。
    pollFailures = 0
    upgradeState.value = {
      active: true,
      state: s.state,
      percent: s.percent,
      message: s.message || '',
      error: s.error || '',
      warning: '',
    }
    // restarting/dev_staged/error 为终态，无需继续轮询
    const terminal = ['restarting', 'dev_staged', 'error']
    if (!terminal.includes(s.state)) {
      pollTimer = setTimeout(pollUpgradeStatus, UPGRADE_POLL_BASE_MS)
    }
  } catch (e) {
    pollFailures += 1
    if (pollFailures >= UPGRADE_POLL_MAX_FAILURES) {
      upgradeState.value = {
        ...upgradeState.value,
        state: 'downloading',
        warning: `升级状态连续查询失败 ${pollFailures} 次，已暂停自动刷新；升级可能在后台继续，请点「刷新状态」重试`,
      }
      return
    }
    const delay = Math.min(
      UPGRADE_POLL_BASE_MS * 2 ** (pollFailures - 1),
      UPGRADE_POLL_MAX_MS,
    )
    upgradeState.value = {
      ...upgradeState.value,
      state: 'downloading',
      warning: `升级状态查询失败（${pollFailures}/${UPGRADE_POLL_MAX_FAILURES}），${Math.round(delay / 1000)} 秒后重试`,
    }
    pollTimer = setTimeout(pollUpgradeStatus, delay)
  }
}

function retryUpgradeStatus() {
  pollFailures = 0
  stopUpgradePolling()
  pollUpgradeStatus()
}

async function copyVersion() {
  try {
    await navigator.clipboard.writeText(info.value.version)
    ElMessage.success('已复制')
  } catch {
    // 剪贴板权限被拒时降级：仅 toast 提示
    ElMessage.warning('复制失败，请手动选择')
  }
}

function menuHref(item) {
  if (item.key === 'licenses') return undefined
  if (item.external) return item.href
  // 站内路由要带 base（/news），否则新标签页/右键复制出来是 404 地址
  return router.resolve(item.href).href
}

function handleMenuClick(item) {
  if (item.key === 'licenses') {
    licensesOpen.value = true
    return
  }
  if (item.key === 'help') {
    // 帮助文档走 SPA 内链，避免整页刷新
    router.push('/help')
    return
  }
  // 外部链接新窗口打开；rel=noopener 防止 window.opener 劫持
  if (item.external) {
    window.open(item.href, '_blank', 'noopener,noreferrer')
  } else {
    router.push(item.href)
  }
}

onMounted(() => {
  loadAbout()
  // 5s 后发起首次自动检查，避免阻塞首屏渲染
  mountDelayTimer = setTimeout(() => {
    performCheck()
  }, 5000)
  // 启动 60 分钟定期检查：GitHub 未认证 API 限速 60/小时/IP，
  // 后端 5 分钟缓存兜底，60 分钟轮询刚好用满配额
  autoCheckTimer = setInterval(() => {
    performCheck()
  }, 60 * 60 * 1000)
})

onUnmounted(() => {
  // 卸载时清理所有 timer，避免内存泄漏与对已卸载组件调用 setState
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  if (mountDelayTimer) {
    clearTimeout(mountDelayTimer)
    mountDelayTimer = null
  }
  if (autoCheckTimer) {
    clearInterval(autoCheckTimer)
    autoCheckTimer = null
  }
  if (latestTimer) {
    clearTimeout(latestTimer)
    latestTimer = null
  }
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.about-page {
  max-width: 800px;
  margin: 0 auto;
}

/* 只给读屏的页面/分区标题：视觉层级沿用既有版式，不额外加可见标题打破留白 */
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

.about-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 16px;
  margin-bottom: 16px;
  border: 1px solid #f0c7c3;
  border-radius: $radius-md;
  background: #fff5f3;
  color: #b4423c;
  font-size: 13px;
  line-height: 1.5;
}

.brand-card {
  padding: 24px;
  margin-bottom: 16px;
}

.brand-row {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.brand-logo {
  width: 56px;
  height: 56px;
  border-radius: $radius-md;
  background: linear-gradient(135deg, $color-primary, $color-primary-dark);
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-size: 26px;
  font-weight: 700;
  box-shadow: $shadow-sm;
  flex-shrink: 0;
}

.brand-info {
  flex: 1;
  min-width: 200px;
}

.version-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;

  .version-label {
    font-size: 18px;
    font-weight: 600;
    color: $color-text-primary;
  }

  .copy-btn {
    font-size: 14px;
    color: $color-text-secondary;
    cursor: pointer;
    transition: color 0.2s;

    &:hover {
      color: $color-primary-dark;
    }
  }
}

.meta-row {
  font-size: 13px;
  color: $color-text-secondary;

  .git-sha {
    margin-left: 8px;
    font-family: 'Consolas', 'Monaco', monospace;
  }
}

.update-btn-wrap {
  flex-shrink: 0;

  .update-sub {
    margin-left: 6px;
    font-size: 12px;
    opacity: 0.85;
    font-weight: 400;
  }

  .newer-btns {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  // 未能确认远端版本：按钮 + 一行原因文案（原因来自后端，前端不再自行猜测错误类型）
  .unavailable-row {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 6px;
    min-width: 200px;
  }

  .update-hint {
    font-size: 12px;
    line-height: 1.5;
    color: $color-text-secondary;
  }

  .upgrade-panel {
    min-width: 240px;
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .upgrade-line {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 13px;
    color: $color-text-primary;
  }

  .upgrade-spin {
    color: $color-primary;
    font-size: 15px;
  }

  .upgrade-msg {
    font-size: 13px;
    color: $color-text-primary;
  }

  .upgrade-progress {
    width: 240px;
  }

  .upgrade-error-row {
    display: flex;
    align-items: center;
    gap: 12px;
  }
}

.meta-card {
  padding: 16px 24px;
  margin-bottom: 16px;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 16px;
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 4px;

  .meta-label {
    font-size: 12px;
    color: $color-text-secondary;
  }

  .meta-value {
    font-size: 14px;
    color: $color-text-primary;
    font-weight: 500;

    &.mono {
      font-family: 'Consolas', 'Monaco', monospace;
    }
  }
}

.menu-card {
  padding: 0;
  overflow: hidden;
  margin-bottom: 32px;
}

.menu-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding: 14px 24px;
  border: 0;
  border-bottom: 1px solid $color-border;
  background: transparent;
  color: $color-text-primary;
  font: inherit;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 120ms cubic-bezier(0.2, 0, 0, 1);

  &:hover {
    background: var(--color-primary-light);
  }

  &:focus-visible {
    outline: 2px solid $color-primary;
    outline-offset: -3px;
  }

  &.no-border {
    border-bottom: none;
  }

  .menu-label {
    font-size: 14px;
    color: $color-text-primary;
  }

  .menu-arrow {
    font-size: 14px;
    color: $color-text-secondary;
  }
}

.footer {
  text-align: center;
  padding: 16px 0 32px;

  .footer-text {
    font-size: 12px;
    color: $color-text-secondary;
  }

  .footer-disclaimer {
    margin-top: 4px;
    font-size: 12px;
    line-height: 1.5;
    color: $color-text-secondary;
  }
}

.license-list {
  max-height: 60vh;
  overflow-y: auto;
}

.license-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  text-align: center;
  padding: 32px;
  color: $color-text-secondary;

  .el-button {
    margin-left: 0;
  }
}

.license-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 0;
  border-bottom: 1px solid $color-border;

  &:last-child {
    border-bottom: none;
  }

  .license-name {
    color: $color-text-primary;
    text-decoration: none;
    font-size: 13px;

    &:hover {
      color: $color-primary-dark;
    }

    .license-version {
      color: $color-text-secondary;
      margin-left: 4px;
    }
  }
}

.dialog-footer-tip {
  font-size: 12px;
  color: $color-text-secondary;
}

@media (max-width: 768px) {
  .about-page {
    padding: 16px;
  }

  .brand-card {
    padding: 16px;
  }

  .brand-row {
    flex-direction: column;
    align-items: flex-start;
    gap: 12px;
  }

  .update-btn-wrap {
    width: 100%;

    :deep(.el-button) {
      width: 100%;
    }
  }

  .menu-item {
    padding: 16px;
  }
}
</style>
