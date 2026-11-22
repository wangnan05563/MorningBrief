import { chromium } from 'playwright'
import fs from 'node:fs'
import path from 'node:path'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-llm-metrics'
fs.mkdirSync(OUT, { recursive: true })
const BASE = 'http://localhost:5181/news'
const META = {
  total_calls: { label: '改写调用总数', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
  triggered: { label: '触发重试', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
  improved: { label: '重试有改善', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
  not_improved: { label: '重试未改善', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
  trigger_rate: { label: '触发率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
  improve_rate: { label: '改善率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
  not_improve_rate: { label: '未改善率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
}
function populated(over = {}) {
  const d = {
    total_calls: 100, triggered: 30, improved: 20, not_improved: 10,
    trigger_rate: 30, improve_rate: 66.67, not_improve_rate: 33.33,
    started_at: '2026-11-21T07:52:04', pid: 17180, meta: META, ...over,
  }
  return { code: 0, message: 'success', data: d }
}
const URLPAT = '**/admin/api/v1/stats/llm-metrics'

async function login(page) {
  await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
  await page.getByPlaceholder('请输入用户名').fill('admin')
  await page.getByPlaceholder('请输入密码').fill('admin123')
  await page.getByRole('button', { name: '登录' }).click()
  await page.waitForURL(/\/review$/, { timeout: 30000 })
}

async function gotoPage(page) {
  await page.goto(BASE + '/stats/llm-metrics', { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="llm-metrics-page"]', { timeout: 30000 })
}

async function measure(page, label) {
  return page.evaluate((label) => {
    const r = (sel) => {
      const el = document.querySelector(sel)
      if (!el) return null
      const b = el.getBoundingClientRect()
      const cs = getComputedStyle(el)
      return { x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height), display: cs.display, justify: cs.justifyContent }
    }
    const stages = [...document.querySelectorAll('.funnel-stage')].map((el) => {
      const b = el.getBoundingClientRect()
      const parent = el.parentElement.getBoundingClientRect()
      return { text: el.innerText.replace(/\s+/g, ' ').trim(), width: Math.round(b.width), pct: Math.round((b.width / parent.width) * 1000) / 10 }
    })
    const body = document.body
    return {
      label,
      title: document.title,
      topBar: r('.top-bar'),
      refresh: r('.top-bar .icon-btn'),
      scope: r('.scope-note'),
      scopeText: document.querySelector('.scope-note')?.innerText.replace(/\s+/g, ' ').trim() || null,
      empty: !!document.querySelector('[data-guide="llm-metrics-empty"]'),
      emptyText: document.querySelector('[data-guide="llm-metrics-empty"]')?.innerText.replace(/\s+/g, ' ').trim() || null,
      rates: r('[data-guide="llm-metrics-rates"]'),
      firstRate: document.querySelector('.rate-card')?.innerText.replace(/\s+/g, ' ').trim() || null,
      counts: document.querySelectorAll('.count-card').length,
      countTexts: [...document.querySelectorAll('.count-card')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
      rateTexts: [...document.querySelectorAll('.rate-card')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
      rateClasses: [...document.querySelectorAll('.rate-card')].map((el) => el.className),
      funnel: r('.funnel-card'),
      stages,
      loadingMask: !!document.querySelector('.el-loading-mask') && getComputedStyle(document.querySelector('.el-loading-mask')).display !== 'none',
      bodyScrollW: body.scrollWidth,
      viewportW: window.innerWidth,
      overflowX: body.scrollWidth > window.innerWidth + 1,
      text: body.innerText.replace(/\s+/g, ' ').trim().slice(0, 1000),
    }
  }, label)
}

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
const consoleErrors = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('pageerror', (err) => consoleErrors.push('PAGEERROR: ' + err.message))
const report = { consoleErrors, scenarios: [] }

await login(page)
await page.setViewportSize({ width: 1440, height: 900 })

// Real empty state (real backend, counters are 0 since this process just started)
await gotoPage(page)
await page.waitForSelector('[data-guide="llm-metrics-empty"]', { timeout: 30000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.screenshot({ path: path.join(OUT, '01-real-empty-1440.png'), fullPage: true })
report.scenarios.push(await measure(page, 'real-empty-1440'))

await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '02-real-empty-1024.png'), fullPage: true })
report.scenarios.push(await measure(page, 'real-empty-1024'))

// Populated state via route mock; real login/cookie remains.
await page.setViewportSize({ width: 1440, height: 900 })
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) }))
await gotoPage(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.screenshot({ path: path.join(OUT, '03-populated-1440.png'), fullPage: true })
report.scenarios.push(await measure(page, 'populated-1440'))

await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '04-populated-1024.png'), fullPage: true })
report.scenarios.push(await measure(page, 'populated-1024'))

// Initial loading with delayed response
await page.unroute(URLPAT)
await page.setViewportSize({ width: 1440, height: 900 })
await page.route(URLPAT, async (route) => { await new Promise((r) => setTimeout(r, 1600)); await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) }) })
await gotoPage(page)
await page.waitForTimeout(350)
await page.screenshot({ path: path.join(OUT, '05-initial-loading.png'), fullPage: true })
report.scenarios.push(await measure(page, 'initial-loading'))
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })

// Refresh with existing data, delayed response
await page.unroute(URLPAT)
let n = 0
await page.route(URLPAT, async (route) => {
  n += 1
  if (n === 1) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) })
  await new Promise((r) => setTimeout(r, 1600))
  return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 120, triggered: 40, improved: 26, not_improved: 14, trigger_rate: 33.33, improve_rate: 65, not_improve_rate: 35 })) })
})
await gotoPage(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.getByRole('button', { name: '刷新' }).click()
await page.waitForTimeout(350)
await page.screenshot({ path: path.join(OUT, '06-refreshing-with-data.png'), fullPage: true })
report.scenarios.push(await measure(page, 'refreshing-with-data'))
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })

// Refresh failure while stale data exists
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 5000, message: '模拟刷新失败' }) }))
await page.getByRole('button', { name: '刷新' }).click()
await page.waitForTimeout(500)
await page.screenshot({ path: path.join(OUT, '07-refresh-error-stale.png'), fullPage: true })
report.scenarios.push(await measure(page, 'refresh-error-stale'))

// Zero triggered + zero improved edge
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 0, improved: 0, not_improved: 0, trigger_rate: 0, improve_rate: 0, not_improve_rate: 0 })) }))
await gotoPage(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.screenshot({ path: path.join(OUT, '08-zero-trigger.png'), fullPage: true })
report.scenarios.push(await measure(page, 'zero-trigger'))

// Triggered >0 but improved 0 (genuine danger) for comparison
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 10, improved: 0, not_improved: 10, trigger_rate: 10, improve_rate: 0, not_improve_rate: 100 })) }))
await gotoPage(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.screenshot({ path: path.join(OUT, '09-zero-improved.png'), fullPage: true })
report.scenarios.push(await measure(page, 'zero-improved'))

fs.writeFileSync(path.join(OUT, 'audit-before.json'), JSON.stringify(report, null, 2), 'utf8')
console.log(JSON.stringify(report, null, 2))
await browser.close()
