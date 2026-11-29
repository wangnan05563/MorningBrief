/**
 * 队列列表并发与优先级 0 的源码契约（H5 / M1 / M12）。
 *
 * 这些约束跨多个 await 与轮询入口，页面内没有可单独挂载的纯函数；
 * 按仓库既有做法守源码接线，另配 queue.spec.js 的优先级 0 浏览器用例。
 * 运行：cd apps/admin-web && node --test tests/unit/queue-list-guards.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

const VIEW = readFileSync(
  new URL('../../src/views/queue/QueueManagement.vue', import.meta.url),
  'utf8',
)

function slice(src, startMarker, endMarker) {
  const at = src.indexOf(startMarker)
  assert.notEqual(at, -1, `源码里找不到 ${startMarker}`)
  const rest = src.slice(at)
  const end = endMarker ? rest.indexOf(endMarker) : -1
  return end > 0 ? rest.slice(0, end) : rest
}

describe('H5 优先级 0', () => {
  const loadTasks = slice(VIEW, 'async function loadTasks', '\n// 错误态里的「重试」')

  it('0 作为合法优先级必须进入请求参数', () => {
    assert.match(loadTasks, /snapshot\.priority !== '' && snapshot\.priority != null/)
    assert.match(loadTasks, /params\.priority = snapshot\.priority/)
    assert.doesNotMatch(loadTasks, /if \(filter\.priority\)/)
    assert.doesNotMatch(loadTasks, /if \(snapshot\.priority\)/)
  })

  it('频道 0 与空串也要区分，空串才表示全部', () => {
    assert.match(loadTasks, /snapshot\.channelId !== '' && snapshot\.channelId != null/)
  })
})

describe('M1 队列列表请求序号', () => {
  const loadTasks = slice(VIEW, 'async function loadTasks', '\n// 错误态里的「重试」')
  const schedule = slice(VIEW, 'function scheduleNextPoll()', '\n// SSE 订阅')

  it('每次请求先递增序号并快照参数', () => {
    assert.match(VIEW, /let taskListSeq = 0/)
    assert.match(loadTasks, /const seq = \+\+taskListSeq/)
    assert.match(loadTasks, /const snapshot = \{/)
    for (const key of ['page', 'size', 'status', 'channelId', 'priority', 'sort']) {
      assert.match(loadTasks, new RegExp(`${key}:`), `快照缺少 ${key}`)
    }
  })

  it('旧响应不能写 tasks/total/error/loading', () => {
    const seqChecks = loadTasks.match(/if \(seq !== taskListSeq\) return false/g) || []
    assert.ok(seqChecks.length >= 3, '数据写入、url 回写、异常分支都必须校验序号')
    assert.match(loadTasks, /if \(!background && seq === taskListSeq\) loading\.value = false/)
  })

  it('用户请求在途时后台轮询直接让路', () => {
    assert.match(loadTasks, /if \(background && loading\.value\) return false/)
  })

  it('耗时由 nowTick 驱动，不再依赖任务数组变化', () => {
    assert.match(VIEW, /const nowTick = ref\(Date\.now\(\)\)/)
    assert.match(VIEW, /const end = task\.finished_at \? new Date\(task\.finished_at\)\.getTime\(\) : nowTick\.value/)
    assert.match(VIEW, /setInterval\(\(\) => \{ nowTick\.value = Date\.now\(\) \}, 5000\)/)
    assert.match(VIEW, /if \(clockTimer\) clearInterval\(clockTimer\)/)
  })

  it('轮询函数仍走 background 且受序号保护', () => {
    assert.match(schedule, /loadTasks\(\{ background: true \}\)/)
  })
})

describe('M12 轮询后失效勾选', () => {
  it('每次列表落定后按当前状态清理选中行', () => {
    assert.match(VIEW, /function pruneInvalidSelection\(items\)/)
    assert.match(VIEW, /pruneInvalidSelection\(nextItems\)/)
    assert.match(VIEW, /!canSelectRow\(latest\)/)
    assert.match(VIEW, /selectedRows\.value = selectedRows\.value\.filter/)
    assert.match(VIEW, /已自动取消 .* 个排队\/运行中任务的勾选/)
  })
})
