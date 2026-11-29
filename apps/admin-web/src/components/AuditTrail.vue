<template>
  <section class="audit-trail" role="region" :data-guide="guide" :aria-label="title">
    <div class="audit-trail__head">
      <component :is="`h${level}`" class="audit-trail__title">{{ title }}</component>
      <button
        type="button"
        class="audit-trail__refresh"
        :disabled="loading"
        @click="load"
      >
        刷新
      </button>
    </div>

    <!-- T02496 口径：读取失败不能说成「暂无记录」 -->
    <ListLoadError
      v-if="error"
      :message="error"
      :retrying="loading"
      :stale="items.length > 0"
      @retry="load"
    />
    <p v-else-if="loading && !items.length" class="audit-trail__hint">加载中…</p>
    <p v-else-if="!items.length" class="audit-trail__hint">该模块暂无审计记录</p>
    <ul v-else class="audit-trail__list">
      <li v-for="row in items" :key="row.id" class="audit-trail__item">
        <span class="audit-trail__time">{{ formatTime(row.created_at) }}</span>
        <span class="audit-trail__who">{{ row.operator || '系统' }}</span>
        <span class="audit-trail__what">{{ row.action }}{{ row.target ? ` · ${row.target}` : '' }}</span>
        <span class="audit-trail__why">{{ summarizeRow(row) }}</span>
      </li>
    </ul>
  </section>
</template>

<script setup>
/**
 * 模块内「最近 N 条审计」（T02909）
 *
 * 存在的理由：这些动作一直有写审计，但读口只覆盖 db_admin 与移动端停服两类，
 * 出事以后查「谁做的」得手工捞表。这里按 category 取最近几条挂在动作发生的页面旁，
 * 让值班不用离开当前页面就能回答「刚才那次是谁做的」。
 *
 * 只做只读展示：详情里的密钥形状字段由后端读侧脱敏（`***`），前端不再猜哪些算敏感。
 *
 * 摘要拍平逻辑住在 `utils/format.js` 的 `summarizeAuditDetail`（T03670）：
 * 原先这里是本地函数，用模板串直取 detail 的属性值，结构化值一律变 `[object Object]`；
 * 抽成公共函数既让「嵌套/数组/深层/大对象」四类输入可单测，也让移动端复用同一口径。
 */
import { onMounted, ref } from 'vue'
import dayjs from 'dayjs'
import { listAuditLogs } from '../api/audit'
import ListLoadError from './ListLoadError.vue'
import { summarizeAuditDetail } from '../utils/format'
import { errorText } from '../utils/errorText'

const props = defineProps({
  category: { type: String, required: true },
  limit: { type: Number, default: 5 },
  title: { type: String, default: '最近操作审计' },
  guide: { type: String, default: 'module-audit' },
  // 默认 h3 保持既有页面层级；整页一级区块的场景传 2，避免 h1 → h3 跳级
  level: {
    type: Number,
    default: 3,
    validator: (v) => [2, 3, 4].includes(v),
  },
  // 模块可传自己的摘要口径；未传时保持通用字段拍平
  summarize: {
    type: Function,
    default: null,
  },
})

const items = ref([])
const loading = ref(false)
const error = ref('')
// 首屏 load 与父页面操作后的 reload 可能并发：只允许最新一次请求写列表/错误态。
let loadSeq = 0

function formatTime(value) {
  if (value === null || value === undefined || value === '') return '-'
  const text = String(value)
  // 后端正常返回 ISO 字符串；兼容 epoch 秒/毫秒数字，不再假设一定有 replace。
  if (/^\d{10,13}$/.test(text)) {
    const numeric = Number(text)
    const parsed = dayjs(text.length === 10 ? numeric * 1000 : numeric)
    return parsed.isValid() ? parsed.format('YYYY-MM-DD HH:mm:ss') : text
  }
  return text.replace('T', ' ').slice(0, 19)
}

function summarizeRow(row) {
  return props.summarize ? props.summarize(row) : summarizeAuditDetail(row.detail)
}

async function load() {
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  try {
    const data = await listAuditLogs({ category: props.category, page: 1, page_size: props.limit })
    if (seq !== loadSeq) return
    items.value = data?.items ?? []
  } catch (e) {
    if (seq !== loadSeq) return
    error.value = errorText(e, '审计读取失败')
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

onMounted(load)

defineExpose({ reload: load })
</script>

<style scoped lang="scss">
.audit-trail {
  margin-top: 16px;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 8px;
  }

  &__title {
    margin: 0;
    font-size: 14px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__refresh {
    padding: 4px 10px;
    min-height: 28px;
    font-size: 12px;
    /* EP 的 --el-color-primary 在本主题里被调成浅青（rgb(126,206,193)），
       白底上只有 1.83:1；--m-primary-strong 是同一品牌的深档，过 AA */
    color: var(--m-primary-strong);
    background: none;
    border: 1px solid var(--el-border-color);
    border-radius: 4px;
    cursor: pointer;

    &:disabled {
      cursor: default;
      opacity: 0.6;
    }
  }

  &__hint {
    margin: 4px 0;
    font-size: 12px;
    /* 次级文字统一走 --m-text-sub：EP 默认 #909399 在浅色底只有 3.08:1 */
    color: var(--m-text-sub);
  }

  &__list {
    margin: 0;
    padding: 0;
    list-style: none;
  }

  &__item {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
    padding: 4px 0;
    font-size: 12px;
    color: var(--el-text-color-regular);
    border-bottom: 1px dashed var(--el-border-color-lighter);

    &:last-child {
      border-bottom: none;
    }
  }

  &__time,
  &__who {
    color: var(--m-text-sub);
    font-variant-numeric: tabular-nums;
  }

  &__what {
    font-weight: 600;
  }

  &__why {
    flex: 1;
    min-width: 120px;
    /* T03670：摘要本身有字符上限，这里再兜一层——无空格长串（URL/ID 连排）也不许撑破行。
       T03702 收敛为一条声明：原先这里 `break-all` 与 `anywhere` 并存，量测
       （`_validate/news2/t03702/wrap_matrix_desktop.json`）显示两件事——
       ① 二者行为重复：只留 break-all（组合 B）四类样本的行数/溢出与现状（组合 A）完全一致，
          所以拆掉 `anywhere` 没有任何断言会红，等于这条声明长期无人守；
       ② 代价是真的：break-all 会在中英混排里把英文词从中间硬拆，实测拆点
          「人工 c|onfirm 再回滚」（组合 A/B），去掉它后同一行不再硬拆（组合 C），
          而无断行机会的长串仍靠 `anywhere` 断开（组合 C 与 E「两条都删」的
          自身溢出 778px 差出结果，说明收敛后 `anywhere` 是有牙的那一条）。
       留 `anywhere` 而不是 `break-word`：本轮两种写法量测一致（组合 C/D，行宽 605~645px
       下都不溢出），但 `anywhere` 参与 min-content 计算，将来 `min-width: 120px` 这类
       显式下限一旦改动，flex 收缩仍然兜得住；`break-word` 不参与，兜不住。 */
    max-width: 100%;
    overflow-wrap: anywhere;
    color: var(--m-text-sub);
  }
}
</style>
