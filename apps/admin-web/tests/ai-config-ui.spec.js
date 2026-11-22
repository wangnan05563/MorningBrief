import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * AI 服务页 UI 质量回归（2026-11-21）
 *
 * 覆盖本轮真实巡检暴露的 P1/P2：
 * 1. 保存/重置/测试/拉取/清除等动作按钮不能只剩图标；
 * 2. 1024 下「获取 API Key」与重置入口不能贴在一起；
 * 3. 今日费用高亮卡、活泼播报预设、密钥眼睛按钮的对比度 ≥ 4.5:1；
 * 4. 交叉音色告警不能把 {{ ttsForm.provider }} 原样渲染；
 * 5. 用量统计请求失败后不能无限 loading，要给出可重试错误态；
 * 6. 保存按钮真实提交当前表单，带四个页签的真实数据。
 *
 * 全部走 mock，断言的是页面组件与样式行为，不写线上配置。
 * 运行：cd apps/admin-web && PW_CHANNEL=chrome npx playwright test tests/ai-config-ui.spec.js --workers=1
 */

const NAV_TIMEOUT = 30000

const ok = (data) => ({ status: 200, json: { code: 0, message: 'ok', data } })

const CONFIG = {
  loaded: true,
  load_error: null,
  updated_at: '2026-11-19T02:25:22',
  fallback_fields: [
    'tts.api_key',
    'tts.appkey',
    'tts.tencent_secret_id',
    'tts.tencent_secret_key',
    'image.api_key',
  ],
  llm: {
    api_key: '****abcd',
    base_url: 'https://apihub.agnes-ai.com/v1',
    model: 'agnes-3.0-flash',
    selected_preset: 'agnes',
    preset_configs: {},
    target_duration_sec: 600,
    segment_gap_sec: 2,
    llm_max_script_segments: 10,
    timeout_sec: 60,
    chat_timeout_sec: 120,
    retry_attempts: 3,
  },
  tts: {
    provider: 'edge',
    api_key: '****tts',
    appkey: '****app',
    tencent_secret_id: '****txid',
    tencent_secret_key: '****txkey',
    voice: 'zh-CN-YunyangNeural',
    edge_voice: 'zh-CN-YunyangNeural',
    edge_rate: '',
    edge_volume: '',
    edge_pitch: '',
    cross_voice: { enabled: false, strategy: 'round_robin', interval: 2, voices: {} },
  },
  image: {
    api_key: '****img',
    base_url: 'https://apihub.agnes-ai.com/v1',
    model: 'agnes-image-2.5-flash',
  },
}

const PRESETS = [
  {
    key: 'agnes',
    label: 'Agnes AI',
    base_url: 'https://apihub.agnes-ai.com/v1',
    model: 'agnes-3.0-flash',
    api_key_url: 'https://apihub.agnes-ai.com/',
  },
]

const VOICES = [
  { key: 'zh-CN-YunyangNeural', label: '云扬（新闻男声）' },
  { key: 'zh-CN-XiaoxiaoNeural', label: '晓晓（温暖女声）' },
]

const USAGE = {
  today: { llm_calls: 76, llm_tokens: 162500, tts_calls: 39, tts_chars: 9956, cost_usd: 0.3119 },
  trend: [
    { date: '2026-11-19', llm_calls: 105, llm_tokens: 206001, tts_calls: 123, tts_chars: 33594, cost_usd: 0.9853 },
    { date: '2026-11-20', llm_calls: 104, llm_tokens: 285164, tts_calls: 71, tts_chars: 24688, cost_usd: 0.7482 },
    { date: '2026-11-21', llm_calls: 76, llm_tokens: 162500, tts_calls: 39, tts_chars: 9956, cost_usd: 0.3119 },
  ],
}

async function mockAi(page, options = {}) {
  let usageFail = Boolean(options.usageFail)
  const saves = []

  await page.route('**/api/health/ready', (route) => route.fulfill(ok({ status: 'ok' })))
  // 宽口径兜底：未被下面具体路由命中的管理端请求一律成功，避免 mock token 401 清登录态
  await page.route('**/admin/api/v1/**', (route) =>
    route.fulfill({ status: 200, json: { code: 0, message: 'ok', data: null } }),
  )
  await page.route('**/admin/api/v1/ai/config', (route) => {
    if (route.request().method() === 'PUT') {
      saves.push(route.request().postDataJSON())
      return route.fulfill(ok(CONFIG))
    }
    return route.fulfill(ok(CONFIG))
  })
  await page.route('**/admin/api/v1/ai/presets', (route) => route.fulfill(ok(PRESETS)))
  await page.route('**/admin/api/v1/ai/audio-profile', (route) => route.fulfill(ok(null)))
  await page.route('**/admin/api/v1/ai/voices/meta**', (route) =>
    route.fulfill(ok({ is_custom: false, synced_at: '', count: VOICES.length, source: '' })),
  )
  await page.route('**/admin/api/v1/ai/voices**', (route) => route.fulfill(ok(VOICES)))
  await page.route('**/admin/api/v1/ai/usage', (route) => {
    if (usageFail) {
      return route.fulfill({ status: 500, json: { code: 500, message: '用量服务不可用（测试注入）', data: null } })
    }
    return route.fulfill(ok(USAGE))
  })

  return { saves, setUsageFail: (v) => { usageFail = Boolean(v) } }
}

const parseRgb = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
const alpha = (s) => {
  const m = /rgba?\(([^)]+)\)/.exec(s)
  if (!m) return 1
  const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
  return p.length > 3 ? p[3] : 1
}
const luminance = (rgb) => {
  const a = rgb.map((v) => {
    v /= 255
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
  })
  return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
}
const contrast = (fg, bg) => {
  const [hi, lo] = [luminance(parseRgb(fg)), luminance(parseRgb(bg))].sort((a, b) => b - a)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}
const composite = (fg, bg) => {
  const f = parseRgb(fg); const b = parseRgb(bg); const a = alpha(fg)
  const mix = (x, y) => Math.round(x * a + y * (1 - a))
  return `rgb(${mix(f[0], b[0])}, ${mix(f[1], b[1])}, ${mix(f[2], b[2])})`
}

async function measureButton(page, name) {
  return page.getByRole('button', { name, exact: true }).evaluate((el) => {
    const cs = getComputedStyle(el)
    let bg = cs.backgroundColor
    if (bg === 'rgba(0, 0, 0, 0)') {
      let p = el.parentElement
      while (p && getComputedStyle(p).backgroundColor === 'rgba(0, 0, 0, 0)') p = p.parentElement
      bg = p ? getComputedStyle(p).backgroundColor : 'rgb(255,255,255)'
    }
    const r = el.getBoundingClientRect()
    return { fg: cs.color, bg, text: el.innerText.trim(), w: Math.round(r.width), h: Math.round(r.height) }
  })
}

async function gotoReady(page) {
  await page.goto('/ai-config', { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="ai-config-page"]', { timeout: NAV_TIMEOUT })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: NAV_TIMEOUT })
  await page.waitForTimeout(500)
}

async function tab(page, name) {
  await page.getByRole('tab', { name }).click()
  await page.waitForTimeout(400)
}

test.describe('AI 服务页 UI 质量', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(document, 'hidden', { get: () => false, configurable: true })
      Object.defineProperty(document, 'visibilityState', { get: () => 'visible', configurable: true })
    })
    await setLoginState(page, 'admin')
  })

  test('四个页签的关键动作都有可见文字，数据真实渲染', async ({ page }) => {
    await mockAi(page)
    await gotoReady(page)

    const save = page.getByRole('button', { name: '保存配置' })
    await expect(save).toBeVisible()
    await expect(save).toContainText('保存配置')

    const reset = page.getByRole('button', { name: '恢复初始配置' })
    await expect(reset).toBeVisible()
    await expect(reset).toContainText('恢复初始配置')

    await expect(page.getByRole('button', { name: '拉取可用模型' })).toContainText('拉取模型')
    const eye = page.getByRole('button', { name: '显示' })
    await expect(eye).toBeVisible()
    const apiKey = page.locator('input[placeholder^="输入 LLM API Key"]')
    await expect(apiKey).toHaveAttribute('type', 'password')
    await eye.click()
    await expect(apiKey).toHaveAttribute('type', 'text')
    await expect(page.getByRole('button', { name: '隐藏' })).toBeVisible()

    await tab(page, 'TTS 语音合成')
    await expect(page.getByRole('button', { name: '试音' })).toContainText('试音')
    await expect(page.getByRole('button', { name: '测试连接' })).toContainText('测试连接')
    await expect(page.locator('.field-tip:visible').filter({ hasText: '当前引擎' })).toContainText('Edge-TTS')

    // 交叉音色不足：文案必须真插值，不能露模板占位符
    await page.locator('.el-form-item').filter({ hasText: '启用交叉音色' }).locator('.el-switch').click()
    const warning = page.locator('[data-guide="ai-cross-voice-warning"]')
    await expect(warning).toBeVisible()
    await expect(warning).toContainText('当前引擎「Edge-TTS」')
    await expect(warning).not.toContainText('{{')

    await tab(page, '图片模型')
    await expect(page.getByRole('button', { name: '测试连接', exact: true })).toContainText('测试连接')
    await expect(page.getByRole('button', { name: '清除图片 Key' })).toContainText('清除图片 Key')

    await tab(page, '用量统计')
    await expect(page.locator('.usage-value').nth(0)).toHaveText('76')
    await expect(page.locator('.usage-value').nth(1)).toHaveText('162500')
    await expect(page.locator('.usage-value').nth(4)).toHaveText('$0.3119')
    await expect(page.locator('.el-tab-pane:not([style*="display: none"]) .el-table').getByText('2026-11-19')).toBeVisible()
  })

  test('保存配置真实提交当前表单并提示成功', async ({ page }) => {
    const mock = await mockAi(page)
    await gotoReady(page)

    const saveReq = page.waitForRequest(
      (req) => req.method() === 'PUT' && req.url().includes('/admin/api/v1/ai/config'),
      { timeout: NAV_TIMEOUT },
    )
    await page.getByRole('button', { name: '保存配置' }).click()
    const req = await saveReq
    const body = req.postDataJSON()
    expect(body.llm.base_url).toBe('https://apihub.agnes-ai.com/v1')
    expect(body.llm.target_duration_sec).toBe(600)
    expect(body.tts.provider).toBe('edge')
    expect(body.image.model).toBe('agnes-image-2.5-flash')
    await expect(page.locator('.el-message').getByText('配置已保存并热更新').first()).toBeVisible()
    expect(mock.saves).toHaveLength(1)
  })

  test('1024/1440 无横向滚动，重置入口与 API Key 链接不贴边，关键对比度 ≥ 4.5', async ({ page }) => {
    await mockAi(page)

    for (const width of [1440, 1024]) {
      await page.setViewportSize({ width, height: width === 1440 ? 900 : 768 })
      await gotoReady(page)

      const layout = await page.evaluate(() => {
        const link = [...document.querySelectorAll('.preset-section a')].find((a) => a.innerText.includes('获取 API Key'))
        const reset = document.querySelector('.ai-config button[aria-label="恢复初始配置"]')
        const lr = link?.getBoundingClientRect(); const rr = reset?.getBoundingClientRect()
        return {
          scrollWidth: document.documentElement.scrollWidth,
          innerWidth,
          gap: lr && rr ? Math.round(rr.x - lr.right) : null,
        }
      })
      expect(layout.scrollWidth, `${width} 出现页面横向滚动`).toBeLessThanOrEqual(layout.innerWidth)
      expect(layout.gap, `${width} 重置按钮仍贴住 API Key 链接`).toBeGreaterThanOrEqual(16)

      const save = await measureButton(page, '保存配置')
      const reset = await measureButton(page, '恢复初始配置')
      expect(save.text).toContain('保存配置')
      expect(save.w).toBeGreaterThan(80)
      expect(contrast(save.fg, save.bg), `${width} 保存按钮`).toBeGreaterThanOrEqual(4.5)
      expect(reset.text).toContain('恢复初始配置')
      expect(contrast(reset.fg, reset.bg), `${width} 恢复初始配置`).toBeGreaterThanOrEqual(4.5)

      const eye = await measureButton(page, '显示')
      expect(contrast(eye.fg, eye.bg), `${width} 密钥眼睛`).toBeGreaterThanOrEqual(4.5)

      await tab(page, 'TTS 语音合成')
      for (const name of ['标准', '沉稳新闻', '活泼播报', '柔和轻语']) {
        const b = await measureButton(page, name)
        expect(contrast(b.fg, b.bg), `${width} 预设 ${name}`).toBeGreaterThanOrEqual(4.5)
      }

      await tab(page, '用量统计')
      const highlight = await page.locator('.usage-card.highlight').evaluate((el) => {
        const value = el.querySelector('.usage-value'); const label = el.querySelector('.usage-label')
        return {
          bgImage: getComputedStyle(el).backgroundImage,
          valueFg: getComputedStyle(value).color,
          labelFg: getComputedStyle(label).color,
        }
      })
      const stops = highlight.bgImage.match(/rgba?\([^)]+\)/g) || []
      expect(stops.length, `${width} 今日费用卡不是渐变`).toBeGreaterThanOrEqual(2)
      for (const bg of stops) {
        expect(contrast(highlight.valueFg, bg), `${width} 今日费用数值`).toBeGreaterThanOrEqual(4.5)
        expect(contrast(composite(highlight.labelFg, bg), bg), `${width} 今日费用标签`).toBeGreaterThanOrEqual(4.5)
      }
    }
  })

  test('用量统计失败显示错误态并可重试，不无限 loading', async ({ page }) => {
    const mock = await mockAi(page, { usageFail: true })
    await gotoReady(page)

    await tab(page, '用量统计')
    const error = page.locator('[data-guide="ai-usage-error"]')
    await expect(error).toBeVisible({ timeout: NAV_TIMEOUT })
    await expect(error).toContainText('用量服务不可用')
    await expect(page.locator('.el-loading-mask')).toHaveCount(0)

    mock.setUsageFail(false)
    await error.getByRole('button', { name: '重试' }).click()
    await expect(page.locator('.usage-value').nth(4)).toHaveText('$0.3119')
    await expect(page.locator('[data-guide="ai-usage-error"]')).toBeHidden()
  })
})
