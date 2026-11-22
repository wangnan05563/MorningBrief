<template>
  <div data-guide="calculator-page" class="page-container param-calculator">
    <h1 class="sr-only">参数计算器</h1>
    <div class="top-bar">
      <span class="apply-note">带入时长与语速倍率；AI 配置页会按同一公式换算字数，超出其可设范围时会在目标页提示并调整。</span>
      <IconButton
        type="primary"
        label="应用到 AI 配置"
        inline-text="应用到 AI 配置"
        :desc="relationConsistent ? '将当前时长与语速倍率带入 AI 配置页' : '当前三参数不自洽，请先调整参数'"
        :icon="Promotion"
        :disabled="!relationConsistent"
        @click="goToAiConfig"
      />
    </div>

    <el-alert
      type="info"
      :closable="false"
      class="intro-alert"
      show-icon
    >
      <template #title>
        新闻语音三参数关系：时长（单位：秒） = 总字数 / (210 × 倍率) × 60。固定一项由其他两项计算得出，基础语速 210 字/分为项目常量。
      </template>
    </el-alert>

    <!-- 三个参数卡片：auto-fit 在桌面横向、移动端纵向 -->
    <div class="cards-grid">
      <!-- 时长卡片 -->
      <el-card
        shadow="never"
        class="param-card"
        :class="{ locked: lockedParam === 'duration' }"
        role="region"
        aria-labelledby="param-duration-title"
      >
        <template #header>
          <div class="card-header">
            <div class="card-title">
              <el-icon><Timer /></el-icon>
              <h2 id="param-duration-title" class="card-title-text">时长</h2>
            </div>
            <el-tag
              v-if="lockedParam === 'duration'"
              type="warning"
              size="small"
            >
              已锁定
            </el-tag>
            <IconButton
              v-else
              size="small"
              label="锁定时长"
              desc="锁定时长，由总字数和倍率推算"
              :icon="Lock"
              inline-text="锁定时长"
              @click="lockParam('duration')"
            />
          </div>
        </template>

        <div class="card-body">
          <el-input-number data-guide="calculator-inputs"
            v-model="durationSec"
            aria-label="时长，单位秒"
            :min="60"
            :max="1800"
            :step="15"
            :disabled="lockedParam === 'duration'"
            controls-position="right"
            style="width: 100%"
          />
          <div class="result-line">
            <span class="result-label">
              {{ lockedParam === 'duration' ? '由其他参数计算得出' : '当前值' }}
            </span>
            <span class="result-value">{{ formatDuration(durationSec) }}</span>
          </div>
        </div>
      </el-card>

      <!-- 总字数卡片 -->
      <el-card
        shadow="never"
        class="param-card"
        :class="{ locked: lockedParam === 'words' }"
        role="region"
        aria-labelledby="param-words-title"
      >
        <template #header>
          <div class="card-header">
            <div class="card-title">
              <el-icon><Document /></el-icon>
              <h2 id="param-words-title" class="card-title-text">总字数</h2>
            </div>
            <el-tag
              v-if="lockedParam === 'words'"
              type="warning"
              size="small"
            >
              已锁定
            </el-tag>
            <IconButton
              v-else
              size="small"
              label="锁定字数"
              desc="锁定总字数，由时长和倍率推算"
              :icon="Lock"
              inline-text="锁定字数"
              @click="lockParam('words')"
            />
          </div>
        </template>

        <div class="card-body">
          <el-input-number
            v-model="totalWords"
            aria-label="总字数"
            :min="200"
            :max="10000"
            :step="50"
            :disabled="lockedParam === 'words'"
            controls-position="right"
            style="width: 100%"
          />
          <div class="result-line">
            <span class="result-label">
              {{ lockedParam === 'words' ? '由其他参数计算得出' : '当前值' }}
            </span>
            <span class="result-value">{{ totalWords }} 字</span>
          </div>
        </div>
      </el-card>

      <!-- 语速倍率卡片 -->
      <el-card
        shadow="never"
        class="param-card"
        :class="{ locked: lockedParam === 'rate' }"
        role="region"
        aria-labelledby="param-rate-title"
      >
        <template #header>
          <div class="card-header">
            <div class="card-title">
              <el-icon><Odometer /></el-icon>
              <h2 id="param-rate-title" class="card-title-text">语速倍率</h2>
            </div>
            <el-tag
              v-if="lockedParam === 'rate'"
              type="warning"
              size="small"
            >
              已锁定
            </el-tag>
            <IconButton
              v-else
              size="small"
              label="锁定倍率"
              desc="锁定语速倍率，由时长和字数推算"
              :icon="Lock"
              inline-text="锁定倍率"
              @click="lockParam('rate')"
            />
          </div>
        </template>

        <div class="card-body">
          <!-- 滑杆与数值输入显式并列，保证内部输入框有独立的可访问名称 -->
          <div class="rate-control">
            <el-slider
              v-model="rateMultiplier"
              class="rate-slider"
              aria-label="语速倍率（滑杆）"
              :min="0.5"
              :max="2.5"
              :step="0.05"
              :disabled="lockedParam === 'rate'"
            />
            <el-input-number
              v-model="rateMultiplier"
              class="rate-input"
              aria-label="语速倍率"
              :min="0.5"
              :max="2.5"
              :step="0.05"
              :precision="2"
              :disabled="lockedParam === 'rate'"
              :controls="false"
            />
          </div>
          <div class="result-line">
            <span class="result-label">
              {{ lockedParam === 'rate' ? '由其他参数计算得出' : '当前值' }}
            </span>
            <span class="result-value">{{ formatRate(rateMultiplier) }}</span>
          </div>
        </div>
      </el-card>
    </div>

    <el-alert
      v-if="paramsValid && !relationConsistent"
      type="warning"
      :closable="false"
      class="consistency-alert"
      show-icon
      role="alert"
    >
      <template #title>
        当前三参数不自洽：锁定项超出可调范围后被夹取
      </template>
      <span>
        按当前 {{ formatDuration(durationSec) }}、{{ formatRate(rateMultiplier) }}，总字数应约
        {{ expectedWords }} 字，与当前 {{ totalWords }} 字相差 {{ Math.abs(relationGap) }} 字。
        请调整未锁定输入，或切换其他卡片的锁定项重新推算；恢复自洽前不能应用到 AI 配置。
      </span>
    </el-alert>

    <!-- 预设方案 -->
    <el-card shadow="never" class="preset-card">
      <template #header>
        <div class="card-header">
          <div class="card-title">
            <el-icon><MagicStick /></el-icon>
            <span>预设方案</span>
          </div>
        </div>
      </template>
      <div class="preset-buttons">
        <el-button
          v-for="p in presets"
          :key="p.key"
          class="preset-btn"
          :aria-label="`${p.label}：${formatDuration(p.duration)} · ${p.rate}x · ${p.expectedWords} 字`"
          @click="applyPreset(p)"
        >
          <el-icon><component :is="p.icon" /></el-icon>
          <span class="preset-copy">
            <span class="preset-label">{{ p.label }}</span>
            <span class="preset-hint">{{ formatDuration(p.duration) }} · {{ p.rate }}x · {{ p.expectedWords }} 字</span>
          </span>
        </el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { formatDuration } from '../../utils/format'
import {
  Timer,
  Document,
  Odometer,
  MagicStick,
  Lock,
  Promotion,
  Lightning,
  Star,
  Files,
  TrendCharts,
} from '@element-plus/icons-vue'

// 项目常量：与 AIConfig 中 calculatedWords 公式保持一致
const BASE_WORDS_PER_MIN = 210

const router = useRouter()

// 三个核心参数（初始值对应"完整节目"预设，方便用户首次进入即可看到自洽状态）
const durationSec = ref(600)
const totalWords = ref(2100)
const rateMultiplier = ref(1.0)

// 锁定项：'duration' | 'words' | 'rate'，默认锁定倍率（用户通常先确定时长和字数）
const lockedParam = ref('rate')

const hasValidParams = () => {
  const d = Number(durationSec.value)
  const w = Number(totalWords.value)
  const r = Number(rateMultiplier.value)
  return [d, w, r].every((v) => Number.isFinite(v) && v > 0)
}

const paramsValid = computed(() => hasValidParams())

// 一致的三种参数必须满足：总字数 ≈ 时长 × 210 × 倍率 / 60。
// 锁定项被边界夹取后仍可能保留输入值，必须显式暴露不自洽，不能只显示“计算中”。
const expectedWords = computed(() => {
  if (!hasValidParams()) return 0
  const raw = Number(durationSec.value) * BASE_WORDS_PER_MIN * Number(rateMultiplier.value) / 60
  return Math.round(raw)
})

const relationGap = computed(() => {
  if (!hasValidParams()) return 0
  return Number(totalWords.value) - expectedWords.value
})

const relationConsistent = computed(() => {
  if (!hasValidParams()) return false
  // 计算会取整到整字/两位倍率，留 1% 或 2 字的取整容差
  const tolerance = Math.max(2, Math.round(Number(totalWords.value) * 0.01))
  return Math.abs(relationGap.value) <= tolerance
})

const presets = [
  { key: 'express', label: '新闻速递', icon: Lightning, duration: 300, rate: 1.0, expectedWords: 1050 },
  { key: 'standard', label: '标准节目', icon: Star, duration: 480, rate: 1.0, expectedWords: 1680 },
  { key: 'full', label: '完整节目', icon: Files, duration: 600, rate: 1.0, expectedWords: 2100 },
  { key: 'fast', label: '快节奏精华', icon: TrendCharts, duration: 600, rate: 1.5, expectedWords: 3150 },
]

// 根据当前锁定项，由另外两个参数推算锁定项的值
function recalculate() {
  if (!hasValidParams()) return
  if (lockedParam.value === 'duration') {
    const v = Math.round(
      totalWords.value / (BASE_WORDS_PER_MIN * rateMultiplier.value) * 60
    )
    durationSec.value = Math.max(60, Math.min(1800, v))
  } else if (lockedParam.value === 'words') {
    const v = Math.round(
      durationSec.value * BASE_WORDS_PER_MIN * rateMultiplier.value / 60
    )
    totalWords.value = Math.max(200, Math.min(10000, v))
  } else if (lockedParam.value === 'rate') {
    const v = Math.round(
      totalWords.value * 60 / (durationSec.value * BASE_WORDS_PER_MIN) * 100
    ) / 100
    rateMultiplier.value = Math.max(0.5, Math.min(2.5, v))
  }
}

// 每个 watch 仅在对应锁定态下触发，避免重算引发链式死循环
watch(
  [totalWords, rateMultiplier],
  () => {
    if (lockedParam.value === 'duration') recalculate()
  }
)
watch(
  [durationSec, rateMultiplier],
  () => {
    if (lockedParam.value === 'words') recalculate()
  }
)
watch(
  [durationSec, totalWords],
  () => {
    if (lockedParam.value === 'rate') recalculate()
  }
)

function lockParam(name) {
  lockedParam.value = name
  // 切换后立即重算，使新锁定项的值与另外两项自洽
  recalculate()
}

function applyPreset(preset) {
  durationSec.value = preset.duration
  rateMultiplier.value = preset.rate
  // 按任务要求：设置时长和倍率后锁定字数进行计算展示
  lockedParam.value = 'words'
  recalculate()
}

function formatRate(rate) {
  if (rate === null || rate === undefined || rate === '') return '—'
  const value = Number(rate)
  if (!Number.isFinite(value)) return '—'
  const wordsPerMin = Math.round(BASE_WORDS_PER_MIN * value)
  return `${value.toFixed(2)}x (≈${wordsPerMin}字/分)`
}

// 应用到 AI 配置：通过 query 传参，AIConfig 页面接收后同步到表单
function goToAiConfig() {
  if (!relationConsistent.value) return
  router.push({
    path: '/ai-config',
    query: {
      duration: durationSec.value,
      rate: rateMultiplier.value,
    },
  })
}
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.param-calculator {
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

  .top-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    margin-bottom: 16px;

    .apply-note {
      font-size: 12px;
      line-height: 1.5;
      color: $color-text-secondary;
    }
  }

  .intro-alert {
    margin-bottom: 20px;
  }

  .cards-grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
    gap: 16px;
    margin-bottom: 20px;
  }

  .param-card {
    transition: all 0.3s ease;

    &.locked {
      border-color: $color-primary;
      box-shadow: 0 0 0 2px rgba(126, 206, 193, 0.2), $shadow-md;
    }

    .card-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
    }

    .card-title {
      display: flex;
      align-items: center;
      gap: 6px;
      font-size: 15px;
      font-weight: 600;
      color: $color-text-primary;
    }

    .card-title-text {
      margin: 0;
      font-size: 15px;
      font-weight: 600;
      line-height: 1.4;
      color: inherit;
    }

    .card-header :deep(.el-button) {
      min-height: 28px;
    }

    .card-body {
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .result-line {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 8px 12px;
      background: $color-bg;
      border-radius: $radius-sm;
      font-size: 13px;

      .result-label {
        color: $color-text-secondary;
      }

      .result-value {
        color: $color-primary-dark;
        font-weight: 600;
      }
    }

    .rate-control {
      display: flex;
      align-items: center;
      gap: 12px;

      .rate-slider {
        flex: 1;
        min-width: 0;
      }

      .rate-input {
        flex: 0 0 100px;
        width: 100px;
      }
    }
  }

  .consistency-alert {
    margin-bottom: 20px;
  }

  .preset-card {
    .preset-buttons {
      display: flex;
      flex-wrap: wrap;
      gap: 12px;

      .preset-btn {
        display: inline-flex;
        align-items: center;
        gap: 10px;
        height: auto;
        min-height: 52px;
        padding: 8px 16px;
        line-height: 1.35;
        text-align: left;
        color: $color-text-primary;

        // Element Plus 默认 hover 会把文字切成浅色主色，压在浅色底上只有 1.37:1。
        &:hover,
        &:focus-visible,
        &:active {
          color: $color-text-primary;
          border-color: $color-primary;
          background: $color-primary-light;
        }
      }

      .preset-copy {
        display: inline-flex;
        flex-direction: column;
        align-items: flex-start;
        gap: 2px;
      }

      .preset-label {
        font-size: 14px;
        font-weight: 600;
      }

      .preset-hint {
        font-size: 12px;
        color: $color-text-secondary;
        font-weight: normal;
      }
    }
  }

  @media (max-width: 1100px) {
    .cards-grid {
      grid-template-columns: repeat(2, minmax(0, 1fr));
    }

    .param-card:nth-child(3) {
      grid-column: 1 / -1;
    }
  }
}
</style>
