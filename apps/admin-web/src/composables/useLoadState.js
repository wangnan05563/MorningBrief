/**
 * 列表/详情「加载—就绪—失败」三态封装（T02496：FR-UX-302 错误态与重试）
 *
 * 为什么自建：这些页面在请求失败时把数据置空，界面于是显示「暂无数据」——
 * 用户无法区分「库里真的没有」和「接口挂了没取到」。三态把这两种情况分开：
 * error 态显示页内错误 + 重试按钮，只有 ready 且结果为空才叫「暂无数据」。
 *
 * 用法：
 *   const list = useLoadState(fetchRows, { failMessage: '频道列表加载失败' })
 *   await list.load()          // onMounted / 筛选变化
 *   await list.retry()         // 错误态里的「重试」按钮
 *   <ListLoadError v-if="list.isError" :message="list.errorMessage"
 *                  :retrying="list.retrying" @retry="list.retry()" />
 *
 * 约定：fetchRows 失败时必须抛出（不吞异常），否则无法进入 error 态。
 * retry() 不复位成 loading 态——错误提示连同重试按钮会在重试期间消失，
 * 用户看不到「正在重试」而以为按钮没生效。
 */
import { computed, ref } from 'vue'
import { errorText } from '../utils/errorText.js'

export function useLoadState(loader, options = {}) {
  const { failMessage = '加载失败', emptyMessage = '接口未返回数据' } = options
  const state = ref('loading')
  const errorMessage = ref('')
  const retrying = ref(false)
  // 并发请求序号：筛选条件快速切换时，旧请求晚到不能覆盖新结果，
  // 也不能把已经进入 ready 的新请求重新写回 error。
  let attemptSeq = 0

  const isLoading = computed(() => state.value === 'loading')
  const isError = computed(() => state.value === 'error')
  const isReady = computed(() => state.value === 'ready')

  async function attempt(seq) {
    try {
      const data = await loader()
      // 旧请求已作废：不写状态、不写错误，由最新一次 attempt 收口。
      if (seq !== attemptSeq) return false
      if (data === null || data === undefined) {
        state.value = 'error'
        errorMessage.value = emptyMessage
        return false
      }
      state.value = 'ready'
      errorMessage.value = ''
      return true
    } catch (e) {
      if (seq !== attemptSeq) return false
      state.value = 'error'
      // 后端可读原因 > 真实异常文案 > 页面场景兜底；传输层噪声不会上屏。
      errorMessage.value = errorText(e, failMessage)
      return false
    }
  }

  async function load() {
    const seq = ++attemptSeq
    // load 一旦启动就接管状态：此前 retry 的 loading 标记必须让位，
    // 否则 retry 的旧 finally 不满足 seq 条件，按钮会永久停在“重试中”。
    retrying.value = false
    state.value = 'loading'
    errorMessage.value = ''
    return attempt(seq)
  }

  async function retry() {
    // 同一时刻只允许一个重试；重复点击不应制造两个共享状态的请求。
    if (retrying.value) return false
    retrying.value = true
    // 关键：retry 也必须推进序号。否则连续重试共享同一个 seq，
    // 旧失败响应晚到时仍会被接受，把已经成功的新状态重新写回 error。
    const seq = ++attemptSeq
    try {
      return await attempt(seq)
    } finally {
      if (seq === attemptSeq) retrying.value = false
    }
  }

  return { state, errorMessage, isLoading, isError, isReady, retrying, load, retry }
}
