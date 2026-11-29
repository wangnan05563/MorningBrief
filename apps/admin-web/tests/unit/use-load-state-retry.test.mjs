/**
 * H3：retry 必须推进请求序号，旧响应不能覆盖新状态。
 *
 * 缺陷复现：
 * - load() 用 ++attemptSeq，retry() 却复用当前 seq；
 * - 连续重试共享同一个 seq 后，两个响应都会被接受；
 * - 旧的失败响应晚到会把刚成功的新状态重新写回 error。
 *
 * 运行：cd apps/admin-web && node --test tests/unit/use-load-state-retry.test.mjs
 */
import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { useLoadState } from '../../src/composables/useLoadState.js'

function deferred() {
  let resolve
  let reject
  const promise = new Promise((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function controlledLoader() {
  const pending = []
  const loader = () => {
    const d = deferred()
    pending.push(d)
    return d.promise
  }
  return { loader, pending }
}

describe('useLoadState retry 并发保护', () => {
  it('retry 推进序号：旧 load 的失败晚到不能覆盖 retry 的成功', async () => {
    const { loader, pending } = controlledLoader()
    const loadState = useLoadState(loader, { failMessage: '加载失败' })

    const firstLoad = loadState.load()
    assert.equal(pending.length, 1)

    const retryPromise = loadState.retry()
    assert.equal(pending.length, 2, 'retry 必须发起新的请求，不能复用旧请求')

    pending[1].resolve({ rows: [1] })
    assert.equal(await retryPromise, true)
    assert.equal(loadState.state.value, 'ready')
    assert.equal(loadState.errorMessage.value, '')

    pending[0].reject(new Error('旧请求失败'))
    assert.equal(await firstLoad, false, '旧请求已被序号淘汰，不应再写状态')
    assert.equal(loadState.state.value, 'ready', '旧失败不能把已成功的状态改回 error')
    assert.equal(loadState.errorMessage.value, '')
  })

  it('重试进行中重复点击不会并发第二个重试', async () => {
    const { loader, pending } = controlledLoader()
    const loadState = useLoadState(loader)
    const first = loadState.load()
    pending[0].reject(new Error('首次失败'))
    await first

    const retryPromise = loadState.retry()
    assert.equal(loadState.retrying.value, true)
    assert.equal(pending.length, 2)

    assert.equal(await loadState.retry(), false, '第二次点击应被 retrying 锁挡下')
    assert.equal(pending.length, 2, '被挡下的点击不能发请求')

    pending[1].resolve({ ok: true })
    await retryPromise
    assert.equal(loadState.state.value, 'ready')
    assert.equal(loadState.retrying.value, false)
  })

  it('load 接管 retry 后：retry 的迟到响应被忽略，retrying 不会永久为 true', async () => {
    const { loader, pending } = controlledLoader()
    const loadState = useLoadState(loader)

    // 先制造 error 态，确保 retry 路径可进入。
    const first = loadState.load()
    pending[0].reject(new Error('首次失败'))
    await first
    assert.equal(loadState.state.value, 'error')

    const retryPromise = loadState.retry()
    assert.equal(loadState.retrying.value, true)
    const reloadPromise = loadState.load()
    assert.equal(loadState.retrying.value, false, 'load 接管后必须清掉重试中的按钮态')

    pending[2].resolve({ rows: [2] })
    await reloadPromise
    assert.equal(loadState.state.value, 'ready')

    pending[1].reject(new Error('retry 旧响应失败'))
    await retryPromise
    assert.equal(loadState.state.value, 'ready', 'retry 旧响应不能覆盖 load 的新结果')
    assert.equal(loadState.retrying.value, false)
  })
})
