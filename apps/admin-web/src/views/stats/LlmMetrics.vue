<template>
  <div data-guide="llm-metrics-page" class="page-container llm-metrics-page">
    <!-- 顶部操作区：刷新按钮（T00811：移除与导航栏重复的页面标题） -->
    <div class="top-bar">
      <IconButton
        label="刷新"
        desc="重新拉取 LLM 指标数据"
        :icon="Refresh"
        :loading="loading"
        @click="loadData"
      />
    </div>

    <!-- 首屏取数期间用骨架占位：metrics 的默认 0 不是真实数据，不能先画成
         「0 次调用 / 0% 改善率」再让遮罩淡出，否则慢网络下会先被读成业务结论。 -->
    <div
      v-if="loading && !fetchedAt"
      data-guide="llm-metrics-skeleton"
      class="initial-skeleton"
    >
      <el-skeleton :rows="6" animated />
    </div>

    <div v-else class="llm-metrics-content">
      <!-- T02626（FR-UX-302）：取数失败不能落到「暂无 LLM 调用数据」——
           那是在断言「没有调用」，而实际只是没取到。 -->
      <ListLoadError
        v-if="llmLoadError"
        :message="llmLoadMessage"
        :stale="metrics.total_calls > 0"
        :retrying="llmLoadRetrying"
        @retry="llmLoadRetry"
      />

      <!-- T02508（FR-UX-503）：本页所有计数都是进程内累计，重启即清零。
           不写清起点，运维会把"攒了半个月的触发率"读成"今天的触发率"。
           放在空态之外：即使还没有调用，也要让人看到这批数字从什么时候开始算。
           首屏还没成功取过数时不显示，避免把"加载中"误写成"后端未返回起点"。 -->
      <div v-if="fetchedAt" data-guide="llm-metrics-scope" class="scope-note">
        <span class="scope-note__text">{{ scopeNote }}</span>
        <span v-if="uptimeNote" class="scope-note__uptime">本次取数时已运行 {{ uptimeNote }}</span>
      </div>

    <!-- 说明卡：解释指标含义，便于运维理解派生率意义 -->
    <el-alert
      v-if="!loading && !llmLoadError && metrics.total_calls > 0"
      class="info-alert"
      type="info"
      :closable="false"
      show-icon
    >
      <template #title>
        触发率 = 触发次数 / 总调用；改善率 = 改善次数 / 触发次数。
        触发率 &gt; 50% 说明 LLM 字数缩水严重需优化 prompt；改善率 &lt; 30% 说明硬约束后缀效果不佳需更换策略。
      </template>
    </el-alert>

    <div v-loading="loading">
      <!-- 空态：服务刚启动尚未产生调用（引导据此跳过「重试率概览」一步，T02656） -->
      <el-empty
        v-if="!loading && !llmLoadError && metrics.total_calls === 0"
        data-guide="llm-metrics-empty"
        description="暂无 LLM 调用数据，工作流执行后将自动累计"
      />

      <template v-else-if="!llmLoadError || metrics.total_calls > 0">
        <!-- 派生率卡片：trigger / improve / not_improve -->
        <el-row data-guide="llm-metrics-rates" :gutter="16" class="rate-row">
          <el-col v-for="r in rateCards" :key="r.key" :xs="24" :sm="8">
            <el-card shadow="hover">
              <div class="rate-card" :class="r.cls">
                <div class="rate-label">{{ r.label }}</div>
                <!-- INT-UX-03 / T02526：单位随数据下发，页面不再写死 "%" -->
                <div class="rate-value">{{ r.value }}</div>
                <div class="rate-sub">{{ r.sub }}</div>
              </div>
            </el-card>
          </el-col>
        </el-row>

        <!-- 原始计数卡：4 项基础指标 -->
        <el-row :gutter="16" class="count-row">
          <el-col v-for="c in countCards" :key="c.key" :xs="12" :sm="6">
            <el-card shadow="hover">
              <div class="count-card">
                <div class="count-label">{{ c.label }}</div>
                <div class="count-value">{{ c.value }}</div>
              </div>
            </el-card>
          </el-col>
        </el-row>

        <!-- 漏斗可视化：total → triggered → improved -->
        <el-card shadow="hover" class="funnel-card">
          <template #header>
            <span class="card-title">重试漏斗</span>
          </template>
          <div class="funnel">
            <div
              v-for="stage in funnelStages"
              :key="stage.key"
              class="funnel-stage"
              :class="{ 'is-zero': stage.zero }"
              :style="stage.zero ? null : { width: stage.width + '%' }"
            >
              <!-- 零值不能套用最小 20% 宽度：那会把「0 次」画成一条有宽度的
                   色带，窄到 0 时文字还会竖排溢出。零值改用独立的虚线说明条。 -->
              <div v-if="stage.zero" class="stage-zero">
                <span class="stage-zero__label">{{ stage.label }}</span>
                <span class="stage-zero__value">{{ stage.value }}</span>
                <span class="stage-zero__hint">{{ stage.zeroText }}</span>
              </div>
              <div v-else class="stage-bar" :class="stage.cls">
                <span class="stage-label">{{ stage.label }}</span>
                <span class="stage-value">{{ stage.value }}</span>
              </div>
            </div>
          </div>
          <p v-if="funnelHasClampedStage" class="funnel-scale-note">
            条形最小宽度为 20%，仅用于保证数值可读；精确比例以各段数值和上方计数卡为准。
          </p>
        </el-card>
      </template>
    </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import dayjs from 'dayjs'
import { Refresh } from '@element-plus/icons-vue'
import { getLlmMetrics } from '../../api/stats'
import { cumulativeScopeText, uptimeText as formatUptime } from '../../utils/scope'
import { metricLabel, metricText, metricValue } from '../../utils/format'
import ListLoadError from '../../components/ListLoadError.vue'
import { useLoadState } from '../../composables/useLoadState'

// 默认全 0，避免空态时 computed 除零报错
// started_at / pid：后端 T02508 新增的累计口径字段，null 表示后端未升级（不能拿当前时间冒充起点）
const metrics = ref({
  total_calls: 0,
  triggered: 0,
  improved: 0,
  not_improved: 0,
  trigger_rate: 0.0,
  improve_rate: 0.0,
  not_improve_rate: 0.0,
  started_at: null,
  pid: null,
  // INT-UX-03 / T02526：单位与换算随数据下发；后端未升级时为空对象，页面显示 '-'
  meta: {},
})
// 本次拉取时刻：用于算「已运行多久」，取到数就冻结，不做定时器（页面不需要秒级跳动）
const fetchedAt = ref(null)

// T02626：三态加载。失败时 metrics 保留上一次成功的值（stale），页面据此区分
// 「服务刚起来还没有调用」和「这次没取到」——两者的零值卡片长得一模一样。
const llmLoad = useLoadState(
  async () => {
    const data = await getLlmMetrics()
    // 合并而非整体替换：避免后端缺字段时丢失前端默认值（如 not_improve_rate）
    if (data && typeof data === 'object') {
      metrics.value = { ...metrics.value, ...data }
    }
    // 仅在取数成功时冻结时刻：失败时保留上一次的值，口径不能变成"刚刚"
    fetchedAt.value = dayjs()
    return data
  },
  { failMessage: 'LLM 指标加载失败' },
)
// ⚠ useLoadState 返回的是普通对象，属性本身是 ref。模板里直接写 `llmLoad.isError`
// 拿到的是那个 ref 对象（恒真 → 错误横幅常驻、指标卡与空态都出不来）；必须解构到顶层再给模板用。
const {
  isError: llmLoadError,
  errorMessage: llmLoadMessage,
  retrying: llmLoadRetrying,
  retry: llmLoadRetry,
} = llmLoad
const loading = llmLoad.isLoading

// 累计口径文案：PRD ACC-UX-501 要求「明确显示累计自 x 时间，重启清零」
// subject 说明这句口径覆盖的对象——本页所有数字（含三个派生率）都是进程内累计
const scopeNote = computed(() =>
  cumulativeScopeText({
    startedAt: metrics.value.started_at,
    pid: metrics.value.pid,
    subject: '本页全部计数与派生率',
  })
)

// 运行时长：让运维判断"这批累计值攒了多久"，样本只有 20 次调用时不必然是问题
const uptimeNote = computed(() =>
  formatUptime({ startedAt: metrics.value.started_at, now: fetchedAt.value })
)

// 派生率卡片：trigger_rate 高表示 LLM 字数缩水严重，improve_rate 高表示硬约束有效
// 颜色映射：触发率用 warning（黄），改善率用 success（绿），未改善率用 danger（红）
// 数值与单位一律走 meta（INT-UX-03 / T02526）：这三条率后端已是 0~100 的百分数
// （unit=percent、factor=1），与 overview 的 completion_rate（ratio、要 ×100）同名不同量级，
// 页面自己写死 "%" 时看不出风险；缺 meta 时显示 '-'，不猜单位。
// 阈值判定仍用原始值：rateClass 的 50/30 分界是按百分数写的业务口径，与展示换算无关。
const rateCards = computed(() => {
  const meta = metrics.value.meta || {}
  const countUnit = meta.total_calls?.display?.unit || '次'
  const rate = (key, label, subKey) => ({
    key,
    label,
    value: metricText(metrics.value[key], meta[key]),
    // 触发数为 0 时改善率/未改善率的分母不存在（0/0）。后端按 0.0 下发，
    // 但页面不能把「无从计算」写成「改善了 0%」，更不能染成失败红。
    sub:
      key === 'trigger_rate'
        ? `${metrics.value.triggered} / ${metrics.value.total_calls} ${countUnit}调用`
        : metrics.value.triggered === 0
          ? '暂无触发，暂不计算改善率'
          : `${metrics.value[subKey]} / ${metrics.value.triggered} ${countUnit}触发`,
    cls: rateClass(
      key.replace('_rate', ''),
      metrics.value[key],
      metrics.value.total_calls,
      metrics.value.triggered,
    ),
  })
  return [
    rate('trigger_rate', '触发率', 'triggered'),
    rate('improve_rate', '改善率', 'improved'),
    rate('not_improve_rate', '未改善率', 'not_improved'),
  ]
})

// 原始计数卡：4 项基础指标（标签与单位取自 meta，数值走千分位分组）
const countCards = computed(() => {
  const meta = metrics.value.meta || {}
  // 缺 meta 时退回旧文案/裸数值：计数本身不含换算，不至于因为没单位就空着
  const legacy = {
    total_calls: '总调用次数',
    triggered: '触发重试次数',
    improved: '改善次数',
    not_improved: '未改善次数',
  }
  return Object.entries(legacy).map(([key, label]) => ({
    key,
    label: meta[key] ? metricLabel(meta[key]) : label,
    value: meta[key] ? metricValue(metrics.value[key], meta[key]) : metrics.value[key],
  }))
})

// 漏斗可视化：按比例递减展示 total → triggered → improved
// width 按相对 total 的占比计算；仅在「值 > 0」时套用 20% 最小宽度保证文字可读。
// 0 值不能套最小宽度，否则 0 次会被画成 20% 的色带；模板改渲染零值说明条。
const funnelStages = computed(() => {
  const total = metrics.value.total_calls
  const triggered = metrics.value.triggered
  const improved = metrics.value.improved
  const denominator = total || 1
  const triggeredPct = (triggered / denominator) * 100
  const improvedPct = (improved / denominator) * 100
  return [
    {
      key: 'total',
      label: '总调用',
      value: total,
      width: 100,
      cls: 'stage-total',
      zero: false,
      clamped: false,
    },
    {
      key: 'triggered',
      label: '触发重试',
      value: triggered,
      width: triggered > 0 ? Math.max(20, triggeredPct) : 0,
      cls: 'stage-triggered',
      zero: triggered === 0,
      zeroText: '未触发重试',
      clamped: triggered > 0 && triggeredPct < 20,
    },
    {
      key: 'improved',
      label: '重试改善',
      value: improved,
      width: improved > 0 ? Math.max(20, improvedPct) : 0,
      cls: 'stage-improved',
      zero: improved === 0,
      zeroText: triggered === 0 ? '未触发重试，无需改善' : '重试未带来改善',
      clamped: improved > 0 && improvedPct < 20,
    },
  ]
})

// 只要有一段被 20% 最小宽度托底，就在图下说明「条形并非精确比例」，
// 避免 10% 触发率被画成 20% 宽却没有任何提示。
const funnelHasClampedStage = computed(() => funnelStages.value.some((stage) => stage.clamped))

// 派生率颜色阈值映射
// trigger_rate：>50% danger（红，需警惕 LLM 缩水）；30-50% warning；<30% success
// improve_rate：>50% success（绿，硬约束有效）；30-50% warning；<30% danger
// not_improve_rate：>50% danger（红，硬约束基本无效）；30-50% warning；<30% success
// 分母为 0（触发数 0）时不构成成功/失败结论，统一用中性灰，不染 danger/success。
function rateClass(kind, rate, total, triggered) {
  if (kind === 'trigger') {
    if (total === 0) return 'is-neutral'
    if (rate > 50) return 'is-danger'
    if (rate >= 30) return 'is-warning'
    return 'is-success'
  }
  if (triggered === 0) return 'is-neutral'
  if (kind === 'improve') {
    if (rate >= 50) return 'is-success'
    if (rate >= 30) return 'is-warning'
    return 'is-danger'
  }
  // not_improve 与 improve 颜色相反
  if (rate > 50) return 'is-danger'
  if (rate >= 30) return 'is-warning'
  return 'is-success'
}

const loadData = llmLoad.load

onMounted(llmLoad.load)
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.llm-metrics-page {
  .top-bar {
    display: flex;
    align-items: center;
    /* 页面无左侧标题/筛选时刷新按钮靠右，与 RSS 源状态等统计页的操作位一致 */
    justify-content: flex-end;
    margin-bottom: 16px;
  }

  .initial-skeleton {
    padding: 24px;
    border: 1px solid $color-border;
    border-radius: $radius-md;
    background: $color-bg-card;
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

  .info-alert {
    margin-bottom: 16px;
  }

  .rate-row,
  .count-row {
    margin-bottom: 16px;

    .el-col {
      margin-bottom: 12px;
    }
  }

  .rate-card {
    text-align: center;
    padding: 20px 12px;
    border-radius: $radius-md;

    .rate-label {
      font-size: 13px;
      color: $color-text-secondary;
      margin-bottom: 8px;
    }

    .rate-value {
      font-size: 32px;
      font-weight: 700;
      margin-bottom: 6px;
    }

    .rate-sub {
      font-size: 12px;
      color: $color-text-secondary;
    }

    &.is-success .rate-value { color: $color-primary-dark; }
    &.is-warning .rate-value { color: $text-warning-strong; }
    &.is-danger .rate-value { color: $text-danger-strong; }
    /* 0/0 等不可计算场景：中性灰，避免把「无触发」读成「改善失败」 */
    &.is-neutral .rate-value { color: $color-text-secondary; }
  }

  .count-card {
    text-align: center;
    padding: 16px 12px;
    border-radius: $radius-md;
    background: $color-bg;

    .count-label {
      font-size: 12px;
      color: $color-text-secondary;
      margin-bottom: 6px;
    }

    .count-value {
      font-size: 22px;
      font-weight: 600;
      color: $color-text-primary;
    }
  }

  .funnel-card {
    .card-title {
      font-size: 15px;
      font-weight: 600;
      color: $color-text-primary;
    }

    .funnel {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 8px;
      padding: 12px 0;
    }

    .funnel-scale-note {
      margin: 0;
      padding: 0 4px 6px;
      color: $color-text-secondary;
      font-size: 12px;
      line-height: 1.6;
      text-align: center;
    }

    .funnel-stage {
      transition: width 0.3s ease;

      /* 零值不参与宽度动画：改用 content-fit 的虚线说明条，避免 0 宽色带把文字挤成竖排 */
      &.is-zero {
        width: auto;
        max-width: 100%;
        transition: none;
      }

      .stage-zero {
        display: inline-flex;
        flex-wrap: wrap;
        align-items: baseline;
        gap: 4px 10px;
        padding: 8px 16px;
        border: 1px dashed $color-border;
        border-radius: $radius-sm;
        background: $color-bg;
        color: $color-text-secondary;
        font-size: 13px;
        line-height: 1.5;

        .stage-zero__label {
          color: $color-text-primary;
          font-weight: 600;
        }

        .stage-zero__value {
          color: $color-text-primary;
          font-weight: 700;
        }

        .stage-zero__hint {
          font-size: 12px;
        }
      }

      .stage-bar {
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 12px 16px;
        border-radius: $radius-sm;
        /* 三段条底色固定深浅、不随主题走（见 variables.scss --solid-*）：
           主题主色当底色会与 --on-primary 撞色，马卡龙末段曾 1.0:1 完全不可读 */
        color: $on-solid;
        font-weight: 600;
        min-height: 44px;

        .stage-label {
          font-size: 14px;
        }

        .stage-value {
          font-size: 16px;
        }
      }

      .stage-total {
        background: $solid-primary;
      }

      .stage-triggered {
        background: $solid-warning;
      }

      .stage-improved {
        background: $solid-success;
      }
    }
  }
}
</style>
