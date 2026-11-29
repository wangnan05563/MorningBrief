/**
 * 低优先级第 18-23 条的装配守卫。
 *
 * 能走真实页面行为的已在 book-finder-ux.spec.js / queue.spec.js / ads.spec.js 覆盖；
 * 这里锁住组件内部不易从 DOM 观察的并发/防御细节，防止后续回退。
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, it } from 'node:test'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..')
const read = (rel) => readFileSync(path.join(ROOT, rel), 'utf8').replace(/\r\n/g, '\n')

function slice(source, start, end) {
  const at = source.indexOf(start)
  assert.notEqual(at, -1, `源码里找不到 ${start}`)
  const rest = source.slice(at)
  if (!end) return rest
  const stop = rest.indexOf(end)
  return stop > 0 ? rest.slice(0, stop) : rest
}

describe('BookFinder 行级 pending 与频道提示', () => {
  const source = read('src/views/ebooks/BookFinder.vue')

  it('pending 是 Set 而不是单值', () => {
    assert.match(source, /const draftingUrls = ref\(new Set\(\)\)/)
    assert.match(source, /:loading="draftingUrls\.has\(row\.url\)"/)
    assert.match(source, /draftingUrls\.value\.add\(row\.url\)/)
    assert.match(source, /draftingUrls\.value\.delete\(row\.url\)/)
    assert.doesNotMatch(source, /draftingUrl\.value = row\.url/)
  })

  it('归属频道发请求前冻结，切频道清掉旧提示，旧请求晚到也不再挂提示', () => {
    const handler = slice(source, 'async function onAddToBookList(row) {', '\n}\n\n/**\n * 统一结果落表')
    assert.match(handler, /const channelId = planChannelId\.value/)
    assert.match(handler, /channel_id: channelId/)
    assert.match(handler, /if \(planChannelId\.value === channelId\) \{/)
    assert.match(source, /watch\(planChannelId, \(\) => \{[\s\S]*?lastAdded\.value = null/)
  })
})

describe('AuditTrail 并发与时间格式', () => {
  const source = read('src/components/AuditTrail.vue')

  it('load 有请求序号，旧响应不覆盖新列表/错误态', () => {
    assert.match(source, /let loadSeq = 0/)
    assert.match(source, /const seq = \+\+loadSeq/)
    assert.match(source, /if \(seq !== loadSeq\) return/)
    assert.match(source, /if \(seq === loadSeq\) loading\.value = false/)
  })

  it('formatTime 先转字符串并兼容 epoch 秒/毫秒', () => {
    assert.match(source, /const text = String\(value\)/)
    assert.match(source, /\/\^\\d\{10,13\}\$\/\.test\(text\)/)
    assert.match(source, /dayjs\(text\.length === 10 \? numeric \* 1000 : numeric\)/)
    assert.doesNotMatch(source, /iso\.replace\(/)
  })
})

describe('StatsOverview 趋势失败态口径', () => {
  const source = read('src/views/stats/StatsOverview.vue')

  it('失败时明确替换图表，不再写“保留旧曲线”', () => {
    assert.match(source, /失败时不保留旧曲线/)
    assert.doesNotMatch(source, /失败时保留上一份数据/)
    assert.match(source, /v-if="trendError"[\s\S]*?<template v-else>/)
  })

  it('空响应先归一为空趋势，meta/values 不裸取 null', () => {
    assert.match(source, /trend\.value = data \|\| \{ dates: \[\], values: \[\], meta: \{\}, metric: metric\.value \}/)
  })
})

describe('QueueManagement 优先级空值', () => {
  const source = read('src/views/queue/QueueManagement.vue')
  const handler = slice(source, 'async function handlePriority(row) {', '\n}\n\nasync function handleRetry')

  it('null/空串/NaN 在发请求前拦截', () => {
    assert.match(handler, /editingPriority\.value === null/)
    assert.match(handler, /editingPriority\.value === ''/)
    assert.match(handler, /Number\.isInteger\(next\)/)
    assert.match(handler, /await updatePriority\(row\.id, editingPriority\.value\)/)
    assert.match(handler, /row\.priority = next/)
  })
})

describe('E2E 静态服务接线', () => {
  const source = read('scripts/e2e-static-server.mjs')

  it('静态请求走方法白名单，流错误被接住', () => {
    assert.match(source, /isStaticMethodAllowed\(req\.method\)/)
    assert.match(source, /writeHead\(405, \{ allow: 'GET, HEAD'/)
    assert.match(source, /stream\.on\('error', \(error\) => \{/)
  })
})
