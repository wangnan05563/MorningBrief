<template>
  <div data-guide="tunnel-page" class="page-container tunnel-page">
    <!-- 状态卡片 -->
    <div class="card-soft status-card" v-loading="loading">
      <div class="status-row">
        <div class="status-left">
          <div class="status-tags" role="status" aria-live="polite">
            <el-tag :type="statusError ? 'warning' : (isRunning ? 'success' : 'info')" effect="light">
              {{ statusError ? '? 状态未知' : (isRunning ? '● 运行中' : '○ 已停止') }}
            </el-tag>
            <el-tag v-if="status?.provider" type="warning" effect="plain">
              {{ providerLabel(status.provider) }}
            </el-tag>
            <el-tag v-if="isNamedTunnel" type="success" effect="dark">固定域名</el-tag>
          </div>
          <div
            class="status-url"
            v-if="!statusError && status?.public_url"
          >
            <el-tag
              type="success"
              effect="dark"
              class="url-tag"
              :title="status.public_url"
              :aria-label="`公网地址 ${status.public_url}`"
            >{{ status.public_url }}</el-tag>
            <IconButton
              link
              type="primary"
              label="复制"
              desc="复制公网地址到剪贴板"
              inline-text="复制"
              :icon="CopyDocument"
              :btn-style="linkActionStyle"
              @click="copyUrl(joinPublicUrl(status.public_url, status.path_prefix))"
            />
            <IconButton
              link
              type="primary"
              label="打开"
              desc="在新窗口打开公网地址"
              inline-text="打开"
              :icon="Link"
              :btn-style="linkActionStyle"
              @click="openUrl(joinPublicUrl(status.public_url, status.path_prefix))"
            />
          </div>
          <div class="status-url text-muted" v-else>
            {{ statusError ? '隧道状态未知，暂时无法获取公网地址' : '隧道未启动，暂无公网地址' }}
          </div>
        </div>
        <div class="status-right">
          <IconButton
            type="primary"
            :loading="starting"
            :disabled="isRunning || statusError || !configReady"
            label="启动隧道"
            desc="启动隧道并建立公网连接"
            inline-text="启动隧道"
            :icon="VideoPlay"
            :btn-style="isRunning || statusError || !configReady ? null : primaryActionStyle"
            @click="handleStart"
          />
          <IconButton
            type="danger"
            :loading="stopping"
            :disabled="!isRunning || statusError"
            label="停止"
            desc="停止当前隧道"
            inline-text="停止"
            :icon="VideoPause"
            :btn-style="!isRunning || statusError ? null : dangerActionStyle"
            @click="handleStop"
          />
        </div>
      </div>
    </div>

    <!-- 状态接口失败：不能把「未知」伪装成「已停止」，否则用户会误判可安全启动 -->
    <el-alert
      v-if="statusError"
      type="error"
      :closable="false"
      show-icon
      class="alert-block"
      data-testid="tunnel-status-error"
      role="alert"
    >
      <template #title>隧道状态获取失败</template>
      <div class="status-error">
        <p>当前无法确认隧道是否在运行，启动/停止操作可能失败。请检查后端服务后重试。</p>
        <IconButton
          type="primary"
          :loading="statusRetrying"
          label="重试状态"
          desc="重新拉取隧道运行状态"
          inline-text="重试状态"
          :icon="Refresh"
          :btn-style="primaryActionStyle"
          @click="retryStatus"
        />
      </div>
    </el-alert>

    <!-- 下载失败指引 -->
    <el-alert
      v-if="downloadError"
      type="error"
      :closable="false"
      show-icon
      class="alert-block"
      role="alert"
    >
      <template #title>二进制下载失败</template>
      <div class="download-error">
        <p>{{ downloadError.message }}</p>
        <p class="strong">请手动下载并放置到以下路径：</p>
        <div class="manual-path">
          <code>{{ downloadError.data.manual_path }}</code>
          <IconButton
            link
            type="primary"
            size="small"
            label="复制路径"
            desc="复制二进制放置路径"
            inline-text="复制路径"
            :icon="CopyDocument"
            :btn-style="linkActionStyle"
            @click="copyUrl(downloadError.data.manual_path)"
          />
        </div>
        <div class="download-links">
          <span class="text-muted">下载源：</span>
          <IconButton
            v-for="(url, index) in (downloadError.data.download_urls || [])"
            :key="url"
            link
            type="primary"
            size="small"
            :label="downloadSourceText(url, index)"
            desc="打开该下载源"
            :inline-text="downloadSourceText(url, index)"
            :icon="Link"
            :btn-style="linkActionStyle"
            @click="openUrl(url)"
          />
        </div>
        <p class="text-muted">放置后重新点击「启动隧道」即可</p>
      </div>
    </el-alert>

    <!-- Tailscale 授权向导 -->
    <el-alert
      v-if="tailscaleAuthError"
      type="warning"
      :closable="false"
      show-icon
      class="alert-block"
      role="alert"
    >
      <template #title>Tailscale Funnel 需要授权</template>
      <div class="tailscale-auth">
        <p>{{ tailscaleAuthError.message }}</p>
        <IconButton
          type="primary"
          label="前往授权"
          desc="在浏览器打开授权地址"
          inline-text="前往授权"
          :icon="ArrowRight"
          :btn-style="primaryActionStyle"
          @click="openUrl(tailscaleAuthError.data.auth_url)"
        />
        <p class="text-muted">授权完成后，重新点击「启动隧道」</p>
      </div>
    </el-alert>

    <!-- T02534 / F2：草稿恢复必须明示，并给出「丢弃并载入服务器值」的出口 -->
    <DraftRestoredBanner
      :visible="draftNotice > 0"
      :count="draftNotice"
      @keep="keepLocalDraft"
      @discard="discardLocalDraft"
    />

    <!-- T02487（FR-UX-104）：配置加载失败态 -->
    <ConfigLoadError
      :visible="configError"
      :message="configErrorMsg"
      :retrying="configRetrying"
      :draft-blocked="draftBlocked"
      @retry="retryLoad"
    />

    <!-- 配置卡片 -->
    <div class="card-soft config-card">
      <div class="card-header">
        <el-icon><Setting /></el-icon>
        <span>Provider 配置</span>
      </div>
      <el-form data-guide="tunnel-form" :model="form" label-width="140px" class="config-form">
        <el-form-item label="穿透服务">
          <el-select v-model="form.provider" style="width: 100%">
            <el-option label="Cloudflare Tunnel（免注册）" value="cloudflare" />
            <el-option label="cpolar（国内推荐）" value="cpolar" />
            <el-option label="Tailscale Funnel（固定域名）" value="tailscale" />
          </el-select>
          <div class="form-tip">{{ providerDesc(form.provider) }}</div>
        </el-form-item>

        <!-- Cloudflare 模式选择 -->
        <el-form-item v-if="form.provider === 'cloudflare'" label="隧道模式">
          <el-radio-group v-model="form.tunnel_mode">
            <el-radio value="quick">快速模式（临时域名）</el-radio>
            <el-radio value="named">固定域名模式（需配置）</el-radio>
          </el-radio-group>
          <div class="form-tip">
            <span v-if="form.tunnel_mode === 'quick'">无需账号，每次启动随机分配 trycloudflare 域名</span>
            <span v-else>需 Cloudflare 账号 + 托管域名，一次性配置后域名永久固定</span>
          </div>
        </el-form-item>

        <!-- Named Tunnel 向导 -->
        <div v-if="form.provider === 'cloudflare' && form.tunnel_mode === 'named'" class="named-tunnel-wizard">
          <div class="wizard-header">
            <el-icon><MagicStick /></el-icon>
            <span>固定域名配置向导</span>
          </div>
          <el-steps :active="wizardStep" finish-status="success" class="wizard-steps">
            <el-step title="授权登录" />
            <el-step title="创建隧道" />
            <el-step title="配置 DNS" />
          </el-steps>

          <!-- 步骤 1：授权登录 -->
          <div class="wizard-step-content">
            <template v-if="wizardStep === 0">
              <div class="step-desc">
                点击下方按钮启动 Cloudflare 授权，浏览器会自动打开授权页面。
                完成授权后系统会自动检测并进入下一步。
              </div>
              <IconButton
                type="primary"
                :loading="loginLoading"
                label="开始授权"
                desc="启动 Cloudflare 授权流程"
                inline-text="开始授权"
                :icon="Key"
                :btn-style="primaryActionStyle"
                @click="handleCloudflareLogin"
              />
              <div v-if="loginResult?.auth_url" class="auth-url-box">
                <span class="text-muted">如果浏览器未自动打开，请手动点击：</span>
                <IconButton
                  link
                  type="primary"
                  label="打开授权链接"
                  desc="手动打开授权页面"
                  inline-text="打开授权链接"
                  :icon="Link"
                  :btn-style="linkActionStyle"
                  @click="openUrl(loginResult.auth_url)"
                />
              </div>
              <div v-if="loginResult?.status === 'waiting'" class="login-status">
                <el-icon class="is-loading"><Loading /></el-icon>
                <span>等待授权完成...</span>
              </div>
            </template>

            <!-- 步骤 2：创建隧道 -->
            <template v-else-if="wizardStep === 1">
              <div class="step-desc">
                授权成功！cert.pem 已保存。现在创建一个命名隧道。
              </div>
              <label class="step-field">
                <span class="step-label">隧道名称</span>
                <el-input
                  v-model="createTunnelName"
                  aria-label="隧道名称"
                  placeholder="输入隧道名称（如 MorningBrief-tunnel）"
                />
              </label>
              <IconButton
                type="primary"
                :loading="createLoading"
                :disabled="!createTunnelName.trim()"
                label="创建隧道"
                desc="创建 Cloudflare 命名隧道"
                inline-text="创建隧道"
                :icon="Plus"
                :btn-style="!createTunnelName.trim() ? null : primaryActionStyle"
                @click="handleCloudflareCreate"
              />
              <div v-if="config?.tunnel_id" class="create-result">
                <el-tag type="success" effect="plain">已创建</el-tag>
                <span class="text-muted">ID: {{ config.tunnel_id }}</span>
              </div>
            </template>

            <!-- 步骤 3：配置 DNS -->
            <template v-else-if="wizardStep === 2">
              <div class="step-desc">
                隧道已创建！最后配置 DNS 路由，将你的域名指向此隧道。
              </div>
              <label class="step-field">
                <span class="step-label">域名</span>
                <el-input
                  v-model="routeHostname"
                  aria-label="域名"
                  placeholder="输入域名（如 news.example.com）"
                />
              </label>
              <IconButton
                type="primary"
                :loading="routeLoading"
                :disabled="!routeHostname.trim()"
                label="配置 DNS"
                desc="提交 DNS 路由配置"
                inline-text="配置 DNS"
                :icon="Check"
                :btn-style="!routeHostname.trim() ? null : primaryActionStyle"
                @click="handleCloudflareRouteDns"
              />
            </template>

            <!-- 完成 -->
            <template v-else>
              <el-alert type="success" :closable="false" show-icon>
                <template #title>固定域名配置完成！</template>
                <div>公网地址：https://{{ config?.hostname }}</div>
                <div class="text-muted">保存配置后，点击「启动隧道」即可使用固定域名</div>
              </el-alert>
            </template>
          </div>
        </div>

        <el-form-item v-if="form.provider === 'cpolar'" label="cpolar Authtoken">
          <div class="authtoken-wrap">
            <el-input
              v-model="form.cpolar_authtoken"
              type="password"
              show-password
              :placeholder="config?.cpolar_authtoken_configured
                ? `已配置（${config.cpolar_authtoken_masked}），留空表示不修改`
                : '请输入 cpolar authtoken'"
            />
            <el-tag v-if="config?.cpolar_authtoken_configured" type="success" size="small" effect="plain">
              已配置
            </el-tag>
            <div class="form-tip">
              访问
              <a href="https://dashboard.cpolar.com/signup" target="_blank" rel="noopener noreferrer">cpolar 控制台</a>
              注册并获取 Authtoken
            </div>
          </div>
        </el-form-item>

        <el-form-item label="本地端口">
          <el-input-number
            v-model="form.local_port"
            :min="0"
            :max="65535"
            style="width: 100%"
            placeholder="0 表示从应用端口继承"
          />
          <div class="form-tip">0 表示从应用端口（APP_PORT）继承，通常无需修改</div>
        </el-form-item>

        <el-form-item label="二进制路径">
          <el-input
            v-model="form.binary_path"
            placeholder="留空自动下载，或指定手动放置路径"
          />
          <div class="form-tip">
            <span v-if="form.provider === 'tailscale'">指定 tailscale.exe 路径，留空则自动检测系统安装</span>
            <span v-else>离线环境可预先放置 cloudflared.exe / cpolar.exe 到 data 目录</span>
          </div>
        </el-form-item>

        <el-form-item label="开机自启动">
          <div class="autostart-wrap">
            <el-switch v-model="form.auto_start" />
            <span class="form-tip inline-tip">
              开启后，后端服务启动时自动在后台线程启动隧道
            </span>
          </div>
        </el-form-item>

        <el-form-item>
          <IconButton
            type="primary"
            :loading="savingConfig"
            :disabled="!configReady"
            label="保存配置"
            desc="保存隧道配置，下次启动生效"
            inline-text="保存配置"
            :icon="Check"
            :btn-style="!configReady ? null : primaryActionStyle"
            @click="handleSaveConfig"
          />
        </el-form-item>
      </el-form>
    </div>

    <!-- 使用说明 -->
    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="alert-block"
    >
      <template #title>使用说明</template>
      <ol class="usage-list">
        <li>选择 Provider 并保存配置（cpolar 需填写 Authtoken）</li>
        <li v-if="form.provider === 'cloudflare' && form.tunnel_mode === 'named'">
          按向导完成 Cloudflare 授权、创建隧道、配置 DNS 三步
        </li>
        <li>点击「启动隧道」，系统自动下载二进制并建立公网连接</li>
        <li>复制公网地址，在手机或其他设备浏览器打开即可远程访问</li>
        <li>隧道运行期间请勿关闭本程序</li>
        <li v-if="form.provider === 'cloudflare' && form.tunnel_mode === 'quick'" class="text-muted">
          注意：快速模式域名随机且会变化，重启隧道后需更新访问地址
        </li>
        <li v-if="form.provider === 'tailscale'" class="text-muted">
          需先安装 Tailscale 并登录，首次启用 Funnel 需在浏览器完成授权
        </li>
      </ol>
    </el-alert>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, computed, watch } from 'vue'
import { useDraft } from '../../composables/useDraft'
import DraftRestoredBanner from '../../components/DraftRestoredBanner.vue'
import { useConfigLoad } from '../../composables/useConfigLoad'
import { ElMessage, notifyErrorOnce } from '../../utils/message'
import { joinPublicUrl } from '../../utils/publicUrl'
import {
  CopyDocument, Link, VideoPlay, VideoPause, Setting, Check,
  MagicStick, Key, Loading, Plus, ArrowRight, Refresh,
} from '@element-plus/icons-vue'
import api from '../../api'
import { readBizError } from '../../api/bizError'

// 隧道状态
const status = ref(null)
// 隧道配置（后端返回，含脱敏 authtoken + Named Tunnel 字段）
const config = ref(null)

// 加载状态
const loading = ref(true)
const starting = ref(false)
const stopping = ref(false)
const savingConfig = ref(false)
// 状态接口失败与重试：失败时不能继续展示「已停止」，否则会把未知状态当成安全可启动
const statusError = ref(false)
const statusRetrying = ref(false)

// 动作按钮配色：走主题语义 token，避免 Element 默认粉彩主色/主色在白底上低于 4.5:1。
// 仅用于非禁用态；disabled 时传 null 保留 Element 的禁用灰态。
const primaryActionStyle = {
  background: 'var(--solid-primary)',
  borderColor: 'var(--solid-primary)',
  color: 'var(--on-solid)',
}
const dangerActionStyle = {
  background: 'var(--tag-danger-bg)',
  borderColor: 'var(--tag-danger-border)',
  color: 'var(--tag-danger-fg)',
}
const linkActionStyle = {
  color: 'var(--text-success-strong)',
}

// 配置表单（本地编辑态，保存后才生效）
const form = ref({
  provider: 'cloudflare',
  local_port: 0,
  cpolar_authtoken: '',
  binary_path: '',
  auto_start: false,
  tunnel_mode: 'quick',
  tunnel_name: '',
  tunnel_id: '',
  credentials_file: '',
  hostname: '',
  cert_file: '',
})
// T00828：断点续录（cpolar_authtoken 为令牌，不落盘）
const {
  apply: applyDraft,
  peek: peekDraft,
  track: trackDraft,
  commit: commitDraft,
  discard: discardDraft,
} = useDraft('tunnel-config')
const enableDraft = trackDraft(form, { excludePaths: ['cpolar_authtoken'] })

// T02487（FR-UX-104）：加载失败 → 页内错误态 + 重试 + 禁用保存，草稿默认不恢复
const configLoad = useConfigLoad(loadConfig)
const configReady = configLoad.isReady
const configError = configLoad.isError
const configErrorMsg = configLoad.errorMessage
const configRetrying = configLoad.retrying
const draftBlocked = ref(false)
const draftNotice = ref(0)

function restoreDraft() {
  const restored = applyDraft(form)
  enableDraft()
  draftNotice.value = restored?.changed ?? 0
}

function keepLocalDraft() {
  draftNotice.value = 0
}

async function discardLocalDraft() {
  await discardDraft(form)
  draftNotice.value = 0
  ElMessage.info('已丢弃本地草稿，表单已恢复为服务器值')
}

async function retryLoad() {
  const ok = await configLoad.retry()
  if (ok) {
    draftBlocked.value = false
    restoreDraft()
  } else {
    draftBlocked.value = peekDraft()
  }
}

// 下载失败指引
const downloadError = ref(null)
// Tailscale 授权错误
const tailscaleAuthError = ref(null)

// Cloudflare Named Tunnel 向导状态
const wizardStep = ref(0)
const loginLoading = ref(false)
const loginResult = ref(null)
let loginPollTimer = null
const createTunnelName = ref('')
const createLoading = ref(false)
const routeHostname = ref('')
const routeLoading = ref(false)

// 轮询定时器
let pollTimer = null
// 状态请求序号：3s 轮询与手动重试并发时，只允许最新响应决定“运行中/未知”。
let statusSeq = 0

const isRunning = computed(() => !statusError.value && status.value?.status === 'running')
const isNamedTunnel = computed(() =>
  config.value?.tunnel_mode === 'named' && config.value?.hostname
)

// 加载状态
// silent: true — 轮询请求不触发全局 ElMessage，避免浏览器最小化时积压错误提示弹出
async function loadStatus() {
  const seq = ++statusSeq
  try {
    const data = await api.get('/tunnel/status', { silent: true })
    if (seq !== statusSeq) return false
    status.value = data
    statusError.value = false
    return true
  } catch (error) {
    if (seq !== statusSeq) return false
    // 状态失败必须显式暴露：页内提示 + 状态标签改为「状态未知」，不再伪装成已停止。
    // 同时撤下旧 status：否则绿色公网地址和可点的「停止」会让用户以为隧道仍确定运行。
    status.value = null
    statusError.value = true
    console.error('加载隧道状态失败', error)
    return false
  }
}

async function retryStatus() {
  statusRetrying.value = true
  try {
    const ok = await loadStatus()
    if (ok) ElMessage.success('隧道状态已刷新')
    else ElMessage.error('仍无法获取隧道状态，请检查后端服务')
  } finally {
    statusRetrying.value = false
  }
}

function downloadHost(url) {
  try {
    return new URL(url).host
  } catch {
    return '下载链接'
  }
}

function downloadSourceText(url, index) {
  return `下载源 ${index + 1}（${downloadHost(url)}）`
}

// 加载配置
// T02487（FR-UX-104）：不再吞异常——加载失败必须让页面进入错误态并禁保存，
// 否则表单停留在代码默认值上，保存等于用默认值覆盖线上隧道配置。
async function loadConfig() {
  const data = await api.get('/tunnel/config')
  config.value = data
  form.value.provider = data.provider
  form.value.local_port = data.local_port
  form.value.binary_path = data.binary_path
  form.value.auto_start = data.auto_start
  form.value.tunnel_mode = data.tunnel_mode || 'quick'
  form.value.tunnel_name = data.tunnel_name || ''
  form.value.tunnel_id = data.tunnel_id || ''
  form.value.credentials_file = data.credentials_file || ''
  form.value.hostname = data.hostname || ''
  form.value.cert_file = data.cert_file || ''
  // authtoken 不回显明文，已配置时显示占位
  form.value.cpolar_authtoken = ''
  // 根据 Named Tunnel 配置状态同步向导步骤
  updateWizardStep()
  return data ?? null
}

// 根据配置状态更新向导步骤
function updateWizardStep() {
  if (form.value.tunnel_mode !== 'named') {
    wizardStep.value = 0
    return
  }
  // 已有 hostname 表示向导已完成
  if (form.value.hostname) {
    wizardStep.value = 3
    return
  }
  // 已有 tunnel_id 表示步骤 2 已完成
  if (form.value.tunnel_id) {
    wizardStep.value = 2
    return
  }
  // 已有 cert_file 表示步骤 1 已完成
  if (form.value.cert_file) {
    wizardStep.value = 1
    return
  }
  wizardStep.value = 0
}

// 启动隧道
async function handleStart() {
  starting.value = true
  downloadError.value = null
  tailscaleAuthError.value = null
  try {
    // silent：5001/5003 由页内引导块承载（手动放置路径、授权链接），
    // 拦截器再弹一句泛化 toast 只会把关键指引淹没掉（G1 / FR-UX-303 同一口径）
    const data = await api.post('/tunnel/start', {}, { timeout: 120000, silent: true })
    status.value = data
    ElMessage.success('隧道已启动')
  } catch (error) {
    // 后端下载失败返回 code=5001 + data.error_type=binary_download_failed
    // Tailscale 授权返回 code=5003 + data.error_type=tailscale_funnel_auth
    // G1：业务错误（HTTP 200 + code!==0）经拦截器 reject 出来是纯 Error，
    // error.response.data 恒为 undefined；必须按拦截器契约读 code/payload，
    // 否则下面两块引导（手动放置 / 授权链接）永不渲染。
    const resp = readBizError(error)
    if (resp?.code === 5001 && resp?.data?.error_type === 'binary_download_failed') {
      downloadError.value = resp
      ElMessage.error('二进制下载失败，请按提示手动放置')
    } else if (resp?.code === 5003 && resp?.data?.error_type === 'tailscale_funnel_auth') {
      tailscaleAuthError.value = resp
      ElMessage.warning('需要完成 Tailscale 授权')
    } else {
      ElMessage.error(resp?.message || '隧道启动失败')
    }
  } finally {
    starting.value = false
  }
}

// 停止隧道
async function handleStop() {
  if (!isRunning.value || statusError.value) return
  stopping.value = true
  try {
    const data = await api.post('/tunnel/stop')
    status.value = data
    ElMessage.success('隧道已关闭')
  } catch (error) {
    const resp = readBizError(error)
    notifyErrorOnce(error, resp?.message || '停止失败')
  } finally {
    stopping.value = false
  }
}

// 保存配置
async function handleSaveConfig() {
  if (!configReady.value) {
    ElMessage.error('隧道配置未加载成功，已禁止保存（会用默认值覆盖线上配置）')
    return
  }
  savingConfig.value = true
  try {
    await api.post('/tunnel/config', {
      provider: form.value.provider,
      local_port: form.value.local_port,
      // 空串表示不修改已有 authtoken
      cpolar_authtoken: form.value.cpolar_authtoken,
      binary_path: form.value.binary_path,
      auto_start: form.value.auto_start,
      tunnel_mode: form.value.tunnel_mode,
      tunnel_name: form.value.tunnel_name,
      tunnel_id: form.value.tunnel_id,
      credentials_file: form.value.credentials_file,
      hostname: form.value.hostname,
      cert_file: form.value.cert_file,
    })
    ElMessage.success('配置已保存，下次启动隧道时生效')
    commitDraft()
    draftNotice.value = 0
    await configLoad.load()
  } catch (error) {
    const resp = readBizError(error)
    notifyErrorOnce(error, resp?.message || '配置保存失败')
  } finally {
    savingConfig.value = false
  }
}

// ---------- Cloudflare Named Tunnel 向导 ----------

// 步骤 1：启动授权
async function handleCloudflareLogin() {
  loginLoading.value = true
  loginResult.value = null
  try {
    const data = await api.post('/tunnel/cloudflare/login')
    loginResult.value = data
    if (data.status === 'waiting') {
      // 开始轮询授权状态
      startLoginPolling()
    } else if (data.status === 'failed') {
      ElMessage.error(data.message || '授权启动失败')
    }
  } catch (error) {
    const resp = readBizError(error)
    notifyErrorOnce(error, resp?.message || '授权启动失败')
  } finally {
    loginLoading.value = false
  }
}

// 轮询授权状态
function startLoginPolling() {
  stopLoginPolling()
  loginPollTimer = setInterval(async () => {
    try {
      const data = await api.get('/tunnel/cloudflare/login/status')
      if (data.status === 'success') {
        stopLoginPolling()
        ElMessage.success('授权成功！cert.pem 已保存')
        await configLoad.load()
        wizardStep.value = 1
      } else if (data.status === 'failed') {
        stopLoginPolling()
        ElMessage.error(data.message || '授权失败')
        loginResult.value = data
      }
    } catch (error) {
      console.error('轮询授权状态失败', error)
    }
  }, 2500)
}

function stopLoginPolling() {
  if (loginPollTimer) {
    clearInterval(loginPollTimer)
    loginPollTimer = null
  }
}

// 步骤 2：创建隧道
async function handleCloudflareCreate() {
  createLoading.value = true
  try {
    const data = await api.post(
      '/tunnel/cloudflare/create',
      { tunnel_name: createTunnelName.value.trim() },
      { timeout: 120000 }
    )
    ElMessage.success('隧道创建成功')
    await configLoad.load()
    wizardStep.value = 2
  } catch (error) {
    const resp = readBizError(error)
    notifyErrorOnce(error, resp?.message || '创建隧道失败')
  } finally {
    createLoading.value = false
  }
}

// 步骤 3：配置 DNS
async function handleCloudflareRouteDns() {
  routeLoading.value = true
  try {
    const data = await api.post(
      '/tunnel/cloudflare/route-dns',
      {
        tunnel_name_or_id: config.value?.tunnel_name || config.value?.tunnel_id,
        hostname: routeHostname.value.trim(),
      },
      { timeout: 120000 }
    )
    ElMessage.success('DNS 路由配置成功')
    await configLoad.load()
    wizardStep.value = 3
  } catch (error) {
    const resp = readBizError(error)
    notifyErrorOnce(error, resp?.message || 'DNS 配置失败')
  } finally {
    routeLoading.value = false
  }
}

// 复制到剪贴板
async function copyUrl(text) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}

// 新窗口打开
function openUrl(url) {
  if (!url) {
    ElMessage.warning('公网地址无效，请先复制后检查配置')
    return
  }
  window.open(url, '_blank', 'noopener,noreferrer')
}

// provider 显示名
function providerLabel(name) {
  const map = {
    cloudflare: 'Cloudflare Tunnel',
    cpolar: 'cpolar（国内推荐）',
    tailscale: 'Tailscale Funnel',
  }
  return map[name] || name
}

// provider 描述
function providerDesc(name) {
  const map = {
    cloudflare: '免注册，自动分配 trycloudflare 域名。大陆访问可能不稳定。',
    cpolar: '国内服务器稳定，需注册账号获取 authtoken。',
    tailscale: '免费固定 ts.net 地址；需预装并登录 Tailscale。',
  }
  return map[name] || ''
}

// 运行中轮询状态（检测进程退出、URL 变化）
// 页面不可见时暂停轮询，避免浏览器最小化时积压请求和错误提示
function startPolling() {
  stopPolling()
  if (isRunning.value && !document.hidden) {
    pollTimer = setInterval(loadStatus, 3000)
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

// 监听页面可见性变化：最小化/切换标签页时暂停轮询，恢复时重启
function handleVisibilityChange() {
  if (document.hidden) {
    stopPolling()
  } else if (isRunning.value) {
    loadStatus()
    startPolling()
  }
}

// 监听状态变化启停轮询
watch(isRunning, (running) => {
  if (running) {
    startPolling()
  } else {
    stopPolling()
  }
})

onMounted(async () => {
  loading.value = true
  const [, ok] = await Promise.all([loadStatus(), configLoad.load()])
  // T00828：仅在配置加载成功后恢复草稿并启用持久化（T02487：失败时默认不恢复）
  if (ok) {
    restoreDraft()
  } else {
    draftBlocked.value = peekDraft()
  }
  loading.value = false
  startPolling()
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  stopPolling()
  stopLoginPolling()
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.tunnel-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.status-card {
  padding: 20px 24px;

  .status-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 16px;
    flex-wrap: wrap;
  }

  .status-left {
    display: flex;
    flex-direction: column;
    gap: 12px;
    flex: 1;
    min-width: 300px;
  }

  .status-tags {
    display: flex;
    gap: 8px;
    align-items: center;
  }

  .status-url {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;

    /* 长域名在 1024 下曾被 max-width+ellipsis+居中裁掉首尾，只剩 URL 中段；
       改为左对齐、按任意字符换行，完整地址可读，同时保留 title 作为悬浮兜底 */
    .url-tag {
      font-size: 14px;
      font-weight: 600;
      max-width: 100%;
      height: auto;
      padding: 4px 10px;
      line-height: 1.45;
      white-space: normal;
      word-break: break-all;
      overflow-wrap: anywhere;
      text-align: left;
      justify-content: flex-start;
    }
  }

  .status-right {
    display: flex;
    gap: 8px;
    flex-shrink: 0;
  }
}

.status-error {
  display: flex;
  flex-direction: column;
  gap: 12px;
  align-items: flex-start;
}

.alert-block {
  border-radius: $radius-lg;

  .download-error {
    display: flex;
    flex-direction: column;
    gap: 8px;

    .strong {
      font-weight: 600;
    }

    .manual-path {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;

      code {
        max-width: 100%;
        overflow-wrap: anywhere;
        background: rgba(255, 154, 162, 0.15);
        padding: 4px 8px;
        border-radius: $radius-sm;
        font-family: 'Consolas', 'Monaco', monospace;
        font-size: 13px;
      }
    }

    .download-links {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      align-items: center;
    }
  }

  .tailscale-auth {
    display: flex;
    flex-direction: column;
    gap: 12px;
    align-items: flex-start;
  }

  .usage-list {
    padding-left: 20px;
    display: flex;
    flex-direction: column;
    gap: 6px;
    color: $color-text-primary;

    li {
      line-height: 1.6;
    }
  }
}

.config-card {
  padding: 20px 24px;

  .card-header {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 16px;
    font-weight: 600;
    color: $color-text-primary;
    margin-bottom: 20px;
    padding-bottom: 12px;
    border-bottom: 1px solid $color-border;
  }

  .config-form {
    max-width: 640px;
  }

  .form-tip {
    font-size: 12px;
    color: $color-text-secondary;
    margin-top: 4px;
    line-height: 1.5;

    &.inline-tip {
      margin-top: 0;
    }

    a {
      color: $color-primary-dark;
      text-decoration: none;

      &:hover {
        text-decoration: underline;
      }
    }
  }

  .authtoken-wrap {
    display: flex;
    flex-direction: column;
    gap: 8px;
    width: 100%;

    .el-tag {
      align-self: flex-start;
    }
  }

  .autostart-wrap {
    display: flex;
    align-items: center;
    gap: 12px;
  }
}

.named-tunnel-wizard {
  margin: 12px 0 20px 140px;
  padding: 20px;
  /* 原硬编码 rgba(255,255,255,.6) 在 showcase 暗黑主题下浮层刺眼：改用主题玻璃/卡片底色变量 */
  background: var(--glass-bg);
  border: 1px solid $color-border;
  border-radius: $radius-lg;

  .wizard-header {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 15px;
    font-weight: 600;
    color: $color-text-primary;
    margin-bottom: 16px;
  }

  .wizard-steps {
    margin-bottom: 24px;
  }

  .wizard-step-content {
    display: flex;
    flex-direction: column;
    gap: 12px;
    align-items: flex-start;

    .step-desc {
      color: $color-text-secondary;
      font-size: 13px;
      line-height: 1.6;
    }

    .step-field {
      display: flex;
      flex-direction: column;
      gap: 6px;
      width: 100%;
      max-width: 320px;

      .step-label {
        font-size: 13px;
        font-weight: 600;
        color: $color-text-primary;
      }
    }

    .auth-url-box {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }

    .login-status {
      display: flex;
      align-items: center;
      gap: 6px;
      color: $color-text-secondary;
      font-size: 13px;
    }

    .create-result {
      display: flex;
      align-items: center;
      gap: 8px;
    }
  }
}

.text-muted {
  color: $color-text-secondary;
}
</style>
