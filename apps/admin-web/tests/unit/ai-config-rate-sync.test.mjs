/**
 * M7：参数计算器语速只同步 Edge-TTS，配置加载失败不假装同步。
 * 运行：cd apps/admin-web && node --test tests/unit/ai-config-rate-sync.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import {
  describeRateFactor,
  estimateRateFactor,
  supportsRateSync,
} from '../../src/utils/calculatorSync.js'

const VIEW = readFileSync(
  new URL('../../src/views/ai/AIConfig.vue', import.meta.url),
  'utf8',
)

describe('M7 语速映射', () => {
  it('只有 Edge 支持从参数计算器同步语速', () => {
    assert.equal(supportsRateSync('edge'), true)
    for (const provider of ['aliyun', 'tencent', 'kokoro', 'piper']) {
      assert.equal(supportsRateSync(provider), false, provider)
    }
  })

  it('Edge 按百分比换算倍率并夹在 0.5x–2.0x', () => {
    assert.equal(estimateRateFactor('edge', { edgeRatePercent: 0 }), 1)
    assert.equal(estimateRateFactor('edge', { edgeRatePercent: 100 }), 2)
    assert.equal(estimateRateFactor('edge', { edgeRatePercent: -50 }), 0.5)
    assert.equal(estimateRateFactor('edge', { edgeRatePercent: 150 }), 2)
  })

  it('Kokoro 直接使用 speed 倍率，未知服务商回退 1.0', () => {
    assert.equal(estimateRateFactor('kokoro', { kokoroSpeed: 1.25 }), 1.25)
    assert.equal(estimateRateFactor('kokoro', { kokoroSpeed: 0 }), 1)
    assert.equal(estimateRateFactor('aliyun', {}), 1)
    assert.match(describeRateFactor('aliyun'), /当前 TTS 服务商语速未参与/)
  })
})

describe('M7 页面接线', () => {
  it('配置加载失败时不应用计算器参数，重试成功后才应用', () => {
    assert.match(VIEW, /if \(ok\) \{\s*restoreDrafts\(\)\s*applyCalculatorParams\(\)/)
    assert.match(VIEW, /配置加载失败，参数计算器同步值尚未应用/)
    assert.match(
      VIEW,
      /const ok = await cfgLoad\.retry\(\)[\s\S]*?applyCalculatorParams\(\)/,
      '重试成功后必须补应用被保留的 query',
    )
  })

  it('非 Edge 不写 edge_rate，并明确提示未同步', () => {
    assert.match(VIEW, /const rateSupported = supportsRateSync\(ttsForm\.value\.provider\)/)
    assert.match(
      VIEW,
      /if \(r && rateSupported\) \{\s*ttsForm\.value\.edge_rate = r\.edge_rate/,
    )
    assert.match(VIEW, /语速倍率未同步：参数计算器只支持 Edge-TTS/)
    assert.match(VIEW, /buildSyncNotices\(d, r && rateSupported \? r : null\)/)
  })

  it('预期字数用当前服务商口径，不再固定 edgeRatePercent', () => {
    assert.match(VIEW, /const estimatedRateFactor = computed/)
    assert.match(VIEW, /const rate = estimatedRateFactor\.value/)
    assert.doesNotMatch(
      VIEW,
      /const rate = edgeRatePercent\.value \/ 100 \+ 1/,
      '旧的 Edge 固定口径回来了',
    )
  })
})
