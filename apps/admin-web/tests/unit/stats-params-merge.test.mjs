/**
 * M10：getChannelHealth 的 range_days 不能被调用方 config.params 整体覆盖。
 * 运行：cd apps/admin-web && node --test tests/unit/stats-params-merge.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

const STATS = readFileSync(
  new URL('../../src/api/stats.js', import.meta.url),
  'utf8',
)

describe('M10 频道健康参数合并', () => {
  it('保留调用方其他 params，同时 range_days 以专用参数为准', () => {
    assert.match(STATS, /const \{ params: extraParams, \.\.\.requestConfig \} = config/)
    assert.match(
      STATS,
      /params: \{ \.\.\.extraParams, range_days: rangeDays \}/,
      'range_days 必须放在展开之后，避免被 config.params 覆盖',
    )
    assert.match(STATS, /\.\.\.requestConfig/)
  })
})
