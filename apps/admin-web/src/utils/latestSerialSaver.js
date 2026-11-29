/**
 * 最新选择优先的串行保存队列（M8）。
 *
 * 只做请求序号还不够：A 先发、B 后发，网络中仍可能 B 先到后端、A 后到，
 * 最终后端记住的是 A。这里让写请求串行，并在每次真正发送前检查是否已有更新选择：
 * - 旧请求在途时，新选择排队等待，不并发争最后写入；
 * - 中间选择在发送前已被更新值取代，直接跳过；
 * - 成功/失败回调只在「仍是当前最新选择」时触发，旧响应不覆盖新提示。
 */
export function createLatestSerialSaver(save) {
  let version = 0
  let tail = Promise.resolve()

  function enqueue(value, handlers = {}) {
    const mine = ++version
    const task = tail.then(async () => {
      if (mine !== version) return { status: 'skipped', value }
      try {
        const result = await save(value)
        if (mine !== version) return { status: 'superseded', value, result }
        handlers.onSuccess?.(result)
        return { status: 'success', value, result }
      } catch (error) {
        if (mine !== version) return { status: 'superseded', value, error }
        handlers.onError?.(error)
        return { status: 'error', value, error }
      }
    })
    tail = task.then(
      () => undefined,
      () => undefined,
    )
    return task
  }

  return { enqueue }
}
