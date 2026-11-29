/**
 * M8：知识库问答默认模型保存必须“最后选择赢”，失败不能报成功。
 * 运行：cd apps/admin-web && node --test tests/unit/latest-serial-saver.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import { createLatestSerialSaver } from '../../src/utils/latestSerialSaver.js'

const VIEW = readFileSync(
  new URL('../../src/views/ai/KnowledgeQA.vue', import.meta.url),
  'utf8',
)

const tick = () => new Promise((resolve) => setTimeout(resolve, 0))

async function waitFor(predicate) {
  for (let i = 0; i < 50; i += 1) {
    if (predicate()) return
    await tick()
  }
  throw new Error('等待条件超时')
}

describe('M8 最新选择串行保存', () => {
  it('A 在途时切 B：B 等 A 完成后再写，最终落库是 B，只提示 B 成功', async () => {
    const calls = []
    const success = []
    const saver = createLatestSerialSaver(async (value) => {
      calls.push(value)
      await tick()
      return { value }
    })

    const first = saver.enqueue('A', { onSuccess: (r) => success.push(r.value) })
    await waitFor(() => calls.length === 1)
    const second = saver.enqueue('B', { onSuccess: (r) => success.push(r.value) })
    await Promise.all([first, second])

    assert.deepEqual(calls, ['A', 'B'])
    assert.deepEqual(success, ['B'])
  })

  it('A 在途时快速 A→B→C：中间 B 在发送前被取代时直接跳过', async () => {
    const calls = []
    const saver = createLatestSerialSaver(async (value) => {
      calls.push(value)
      await tick()
      return value
    })

    const a = saver.enqueue('A')
    await waitFor(() => calls.length === 1)
    const b = saver.enqueue('B')
    const c = saver.enqueue('C')
    await Promise.all([a, b, c])

    assert.deepEqual(calls, ['A', 'C'])
  })

  it('旧请求失败不回滚新选择；最新请求失败才触发失败回调', async () => {
    const errors = []
    const saver = createLatestSerialSaver(async (value) => {
      await tick()
      if (value === 'A') throw new Error('A failed')
      if (value === 'B') throw new Error('B failed')
      return value
    })

    const a = saver.enqueue('A', { onError: (e) => errors.push(e.message) })
    const b = saver.enqueue('B', { onError: (e) => errors.push(e.message) })
    await Promise.all([a, b])

    // A 的失败已被 B 取代，不应弹“保存失败”；B 是最新选择，失败必须暴露。
    assert.deepEqual(errors, ['B failed'])
  })
})

describe('M8 页面接线', () => {
  it('KnowledgeQA 用串行保存器，成功/失败提示只在最新选择触发', () => {
    assert.match(VIEW, /createLatestSerialSaver/)
    assert.match(VIEW, /onSuccess: \(\) => ElMessage\.success/)
    assert.match(VIEW, /模型已切换，但默认模型保存失败；刷新后可能恢复原选择/)
    assert.doesNotMatch(
      VIEW,
      /await api\.post\('\/ai\/selected-model'[\s\S]{0,80}ElMessage\.success/,
      '旧的“保存失败仍报成功”路径回来了',
    )
  })
})
