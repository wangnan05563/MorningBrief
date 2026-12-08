import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 参数计算器页（维护工具 → 参数计算器）专项回归。
 *
 * 覆盖真实 UI 行为：
 * 1. 标题 / region / 三个输入的可访问名称；
 * 2. 主操作有可见文字，参数自洽时可点；
 * 3. 锁定项切换与由其他两项重算；
 * 4. 预设可见明细与锁定字数；
 * 5. 锁定项被范围夹取后出现不自洽告警，并禁止应用；
 * 6. 应用到 AI 配置的真实跳转、query 与目标页换算；
 * 7. 1024 宽度下 2+1 布局且第三卡跨列、无横向溢出。
 */

const API = '**/admin/api/v1'
const ok = (data) => ({ code: 0, message: 'success', data })

async function openCalculator(page) {
  await page.goto('/news/tools/calculator', { waitUntil: 'commit' })
  await expect(page.locator('.param-calculator')).toBeVisible({ timeout: 90000 })
}

async function setNumber(page, cardIndex, value) {
  const input = page.locator('.param-card').nth(cardIndex).locator('.el-input-number input').first()
  await input.fill(String(value))
  await input.press('Enter')
  await expect(input).toHaveValue(String(value))
}

function card(page, name) {
  return page.getByRole('region', { name })
}

/** 取按钮当前文字色与最近一层实底背景的对比度。 */
async function contrastRatio(locator) {
  const { color, background } = await locator.evaluate((el) => {
    let bgEl = el
    let bg = 'rgba(0, 0, 0, 0)'
    while (bgEl) {
      const current = getComputedStyle(bgEl).backgroundColor
      if (current && current !== 'rgba(0, 0, 0, 0)' && current !== 'transparent') {
        bg = current
        break
      }
      bgEl = bgEl.parentElement
    }
    return { color: getComputedStyle(el).color, background: bg }
  })
  const parse = (v) => v.match(/\d+/g).slice(0, 3).map(Number)
  const lum = (rgb) => {
    const [r, g, b] = rgb.map((n) => {
      const c = n / 255
      return c <= 0.03928 ? c / 12.92 : ((c + 0.05) / 1.05) ** 2.4
    })
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }
  const a = lum(parse(color))
  const b = lum(parse(background))
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}

test.beforeEach(async ({ page }) => {
  await setLoginState(page, 'admin')
  await page.route(`${API}/**`, (route) => route.fulfill({ json: ok({}) }))
})

test('结构与可访问性：标题、region、输入名称与范围完整', async ({ page }) => {
  await openCalculator(page)

  await expect(page.getByRole('heading', { name: '参数计算器', level: 1 })).toBeAttached()
  await expect(page.getByRole('heading', { name: '时长', level: 2 })).toBeVisible()
  await expect(page.getByRole('heading', { name: '总字数', level: 2 })).toBeVisible()
  await expect(page.getByRole('heading', { name: '语速倍率', level: 2 })).toBeVisible()

  const duration = card(page, '时长').getByRole('spinbutton', { name: '时长，单位秒' })
  const words = card(page, '总字数').getByRole('spinbutton', { name: '总字数' })
  const rate = card(page, '语速倍率').getByRole('spinbutton', { name: '语速倍率' })

  await expect(duration).toHaveValue('600')
  await expect(words).toHaveValue('2100')
  await expect(rate).toHaveValue('1.00')
  await expect(duration).toHaveAttribute('min', '60')
  await expect(duration).toHaveAttribute('max', '1800')
  await expect(words).toHaveAttribute('min', '200')
  await expect(words).toHaveAttribute('max', '10000')
  await expect(rate).toHaveAttribute('min', '0.5')
  await expect(rate).toHaveAttribute('max', '2.5')

  // 滑杆本身也要有独立名称，不能只靠旁边的数值输入。
  await expect(card(page, '语速倍率').getByRole('slider', { name: '语速倍率（滑杆）' })).toBeAttached()
})

test('主操作：可见文字、对比度与初始可用状态', async ({ page }) => {
  await openCalculator(page)
  const apply = page.getByRole('button', { name: '应用到 AI 配置' })

  await expect(apply).toBeVisible()
  await expect(apply).toBeEnabled()
  await expect(apply).toContainText('应用到 AI 配置')

  const box = await apply.boundingBox()
  expect(box.width).toBeGreaterThanOrEqual(120)
  expect(box.height).toBeGreaterThanOrEqual(32)

  expect(await contrastRatio(apply)).toBeGreaterThanOrEqual(4.5)
})

test('锁定时长：输入禁用、状态可见，改倍率后由另外两项重算', async ({ page }) => {
  await openCalculator(page)
  await card(page, '时长').getByRole('button', { name: '锁定时长' }).click()

  const duration = card(page, '时长').getByRole('spinbutton', { name: '时长，单位秒' })
  await expect(duration).toBeDisabled()
  await expect(card(page, '时长').getByText('已锁定', { exact: true })).toBeVisible()
  await expect(card(page, '时长').getByText('由其他参数计算得出')).toBeVisible()

  // 默认 2100 字、倍率 1.00 → 600 秒；把倍率改成 2.00 后应变为 300 秒。
  const rate = card(page, '语速倍率').getByRole('spinbutton', { name: '语速倍率' })
  await rate.fill('2')
  await rate.press('Enter')
  await expect(rate).toHaveValue('2.00')
  await expect(duration).toHaveValue('300')
  await expect(card(page, '时长').getByText('5 分 0 秒')).toBeVisible()
  await expect(page.getByRole('button', { name: '应用到 AI 配置' })).toBeEnabled()
})

test('预设方案：四项明细可见，点击后锁定字数并重算', async ({ page }) => {
  await openCalculator(page)
  const buttons = page.locator('.preset-card button')
  await expect(buttons).toHaveCount(4)

  for (const [name, detail] of [
    ['新闻速递', '5 分 0 秒 · 1x · 1050 字'],
    ['标准节目', '8 分 0 秒 · 1x · 1680 字'],
    ['完整节目', '10 分 0 秒 · 1x · 2100 字'],
    ['快节奏精华', '10 分 0 秒 · 1.5x · 3150 字'],
  ]) {
    const btn = buttons.filter({ hasText: name })
    await expect(btn).toBeVisible()
    await expect(btn).toContainText(detail)
  }

  const express = buttons.filter({ hasText: '新闻速递' })
  await express.hover()
  await page.waitForTimeout(120)
  expect(await contrastRatio(express)).toBeGreaterThanOrEqual(4.5)

  await express.click()
  await expect(card(page, '时长').getByRole('spinbutton', { name: '时长，单位秒' })).toHaveValue('300')
  await expect(card(page, '总字数').getByRole('spinbutton', { name: '总字数' })).toHaveValue('1050')
  await expect(card(page, '总字数').getByRole('spinbutton', { name: '总字数' })).toBeDisabled()
  await expect(card(page, '总字数').getByText('已锁定', { exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: '应用到 AI 配置' })).toBeEnabled()
})

test('范围夹取：出现不自洽告警、禁止应用，恢复后自动解除', async ({ page }) => {
  await openCalculator(page)
  await setNumber(page, 0, 60)
  await setNumber(page, 1, 10000)

  const rate = card(page, '语速倍率').getByRole('spinbutton', { name: '语速倍率' })
  await expect(rate).toHaveValue('2.50')
  await expect(rate).toBeDisabled()

  const alert = page.locator('.consistency-alert')
  await expect(alert).toBeVisible()
  await expect(alert).toHaveAttribute('role', 'alert')
  await expect(alert).toContainText('当前三参数不自洽')
  await expect(alert).toContainText('总字数应约 525 字')
  await expect(alert).toContainText('与当前 10000 字相差 9475 字')

  const apply = page.getByRole('button', { name: '应用到 AI 配置' })
  await expect(apply).toBeDisabled()

  // 把字数改回自洽值（60 秒 × 210 × 2.50 / 60 = 525）后，告警消失、主操作恢复。
  await setNumber(page, 1, 525)
  await expect(alert).toBeHidden()
  await expect(apply).toBeEnabled()
})

test('应用到 AI 配置：query 传参、目标页换算并提示', async ({ page }) => {
  await page.addInitScript(() => {
    window.__navLog = []
    for (const method of ['pushState', 'replaceState']) {
      const original = history[method]
      history[method] = function (...args) {
        window.__navLog.push({ method, url: String(args[2] || '') })
        return original.apply(this, args)
      }
    }
  })
  await openCalculator(page)

  await page.getByRole('button', { name: '应用到 AI 配置' }).click()
  await expect(page).toHaveURL(/\/news\/ai-config$/, { timeout: 30000 })
  await expect(page.getByText(/已从参数计算器同步/).first()).toBeVisible({ timeout: 15000 })

  const navLog = await page.evaluate(() => window.__navLog)
  expect(navLog.some((x) => x.url.includes('/news/ai-config?duration=600&rate=1'))).toBe(true)

  // 目标页用时长和倍率反算字数，600 秒 / 1.00x 应回到 2100 字。
  await expect(page.getByText(/当前配置下需约 2100 字/).first()).toBeVisible()
  await expect(page.getByText(/目标时长/).first()).toBeVisible()
})

test('越界参数应用到 AI 配置：目标页明示两项被夹取', async ({ page }) => {
  await openCalculator(page)

  // 60 秒 / 525 字 / 2.50x 在计算器内自洽，但两项都超出 AI 配置页的可设范围。
  await setNumber(page, 0, 60)
  await setNumber(page, 1, 525)
  await expect(card(page, '语速倍率').getByRole('spinbutton', { name: '语速倍率' })).toHaveValue('2.50')
  await expect(page.locator('.consistency-alert')).toBeHidden()

  // AI 配置页要按 Edge-TTS 才支持语速倍率映射；默认 mock 只有空对象，provider 会停在 aliyun
  await page.route(`${API}/ai/config`, (route) =>
    route.fulfill({ json: ok({ tts: { provider: 'edge' } }) }))
  await page.getByRole('button', { name: '应用到 AI 配置' }).click()
  await expect(page).toHaveURL(/\/news\/ai-config$/, { timeout: 30000 })
  await expect(
    page.getByText(/有 2 项落在本页面可设范围之外/).first(),
  ).toBeVisible({ timeout: 15000 })
  await expect(page.getByText(/目标时长 60s 超出本页可设范围/).first()).toBeVisible()
  await expect(page.getByText(/语速倍率 2.5x 换算为 \+150%/).first()).toBeVisible()
})

test('1024 响应式：两列 + 第三卡跨列，无横向溢出', async ({ page }) => {
  await page.setViewportSize({ width: 1024, height: 900 })
  await openCalculator(page)

  const cards = page.locator('.param-card')
  const first = await cards.nth(0).boundingBox()
  const second = await cards.nth(1).boundingBox()
  const third = await cards.nth(2).boundingBox()

  expect(Math.abs(first.y - second.y)).toBeLessThanOrEqual(1)
  expect(third.y).toBeGreaterThan(first.y + first.height)
  expect(third.width).toBeGreaterThan(first.width * 1.8)
  expect(Math.abs(third.x - first.x)).toBeLessThanOrEqual(2)

  const overflow = await page.evaluate(() => ({
    scroll: document.documentElement.scrollWidth,
    client: document.documentElement.clientWidth,
  }))
  expect(overflow.scroll).toBeLessThanOrEqual(overflow.client)

  const note = await page.locator('.apply-note').boundingBox()
  const apply = await page.getByRole('button', { name: '应用到 AI 配置' }).boundingBox()
  expect(note.x + note.width).toBeLessThanOrEqual(apply.x)
})
