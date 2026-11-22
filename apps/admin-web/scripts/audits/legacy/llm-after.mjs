import { chromium } from 'playwright'
import fs from 'node:fs'
import path from 'node:path'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-llm-metrics'
const BASE = 'http://localhost:5181/news'
const URLPAT = '**/admin/api/v1/stats/llm-metrics'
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
  return {
    code: 0, message: 'success', data: {
      total_calls: 100, triggered: 30, improved: 20, not_improved: 10,
      trigger_rate: 30, improve_rate: 66.67, not_improve_rate: 33.33,
      started_at: '2026-11-21T08:10:00', pid: 18000, meta: META, ...over,
    },
  }
}
async function login(page) {
  await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
  await page.getByPlaceholder('请输入用户名').fill('admin')
  await page.getByPlaceholder('请输入密码').fill('admin123')
  await page.getByRole('button', { name: '登录' }).click()
  await page.waitForURL(/\/review$/, { timeout: 30000 })
}
async function open(page) {
  await page.goto(BASE + '/stats/llm-metrics?after-audit=' + Date.now(), { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="llm-metrics-page"]', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
}
async function waitLoaded(page) {
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
}
async function measure(page, label) {
  return page.evaluate((label) => {
    const rect = (el) => {
      if (!el) return null
      const b = el.getBoundingClientRect()
      return { x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height), right: Math.round(b.right) }
    }
    const topBar = document.querySelector('.top-bar')
    const refresh = document.querySelector('.top-bar .icon-btn')
    const barRect = topBar?.getBoundingClientRect()
    const btnRect = refresh?.getBoundingClientRect()
    const funnel = document.querySelector('.funnel')
    return {
      label,
      topBarJustify: topBar ? getComputedStyle(topBar).justifyContent : null,
      refreshRightGap: barRect && btnRect ? Math.round(barRect.right - btnRect.right) : null,
      skeleton: !!document.querySelector('[data-guide="llm-metrics-skeleton"]'),
      rateCards: document.querySelectorAll('.rate-card').length,
      countCards: document.querySelectorAll('.count-card').length,
      scopeText: document.querySelector('[data-guide="llm-metrics-scope"]')?.innerText.replace(/\s+/g, ' ').trim() || null,
      empty: !!document.querySelector('[data-guide="llm-metrics-empty"]'),
      emptyText: document.querySelector('[data-guide="llm-metrics-empty"]')?.innerText.replace(/\s+/g, ' ').trim() || null,
      rateTexts: [...document.querySelectorAll('.rate-card')].map((e) => e.innerText.replace(/\s+/g, ' ').trim()),
      rateClasses: [...document.querySelectorAll('.rate-card')].map((e) => e.className),
      countTexts: [...document.querySelectorAll('.count-card')].map((e) => e.innerText.replace(/\s+/g, ' ').trim()),
      stageBars: [...document.querySelectorAll('.stage-bar')].map((e) => e.innerText.replace(/\s+/g, ' ').trim()),
      zeroStages: [...document.querySelectorAll('.stage-zero')].map((e) => ({ text: e.innerText.replace(/\s+/g, ' ').trim(), ...rect(e) })),
      funnelWidth: funnel ? Math.round(funnel.getBoundingClientRect().width) : null,
      bodyScrollW: document.body.scrollWidth,
      viewportW: window.innerWidth,
      overflowX: document.body.scrollWidth > window.innerWidth + 1,
    }
  }, label)
}
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
const errors = []
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
page.on('pageerror', (e) => errors.push('PAGEERROR: ' + e.message))
const report = { errors, scenarios: [] }
await login(page)

// Real empty state
await page.setViewportSize({ width: 1440, height: 900 })
await open(page)
await page.waitForSelector('[data-guide="llm-metrics-empty"]', { timeout: 30000 })
await waitLoaded(page)
await page.waitForTimeout(250)
await page.screenshot({ path: path.join(OUT, '11-after-real-empty-1440.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-real-empty-1440'))
await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '12-after-real-empty-1024.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-real-empty-1024'))

// Populated state
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) }))
await page.setViewportSize({ width: 1440, height: 900 })
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await page.waitForTimeout(250)
await page.screenshot({ path: path.join(OUT, '13-after-populated-1440.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-populated-1440'))
await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '14-after-populated-1024.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-populated-1024'))

// Initial loading skeleton (fresh reload with delayed first request)
await page.unroute(URLPAT)
await page.setViewportSize({ width: 1440, height: 900 })
await page.route(URLPAT, async (route) => {
  await new Promise((r) => setTimeout(r, 4000))
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) })
})
await open(page)
await page.waitForSelector('[data-guide="llm-metrics-skeleton"]', { timeout: 15000 })
await page.waitForTimeout(250)
await page.screenshot({ path: path.join(OUT, '15-after-initial-loading.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-initial-loading'))
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)

// Stale refresh error
await page.unroute(URLPAT)
let calls = 0
await page.route(URLPAT, async (route) => {
  calls += 1
  if (calls === 1) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) })
  return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 5000, message: '模拟刷新失败' }) })
})
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await page.getByRole('button', { name: '刷新' }).click()
await page.waitForSelector('.list-load-error', { timeout: 15000 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '16-after-refresh-error-stale.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-refresh-error-stale'))

// Zero trigger
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 0, improved: 0, not_improved: 0, trigger_rate: 0, improve_rate: 0, not_improve_rate: 0 })) }))
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await page.waitForTimeout(250)
await page.screenshot({ path: path.join(OUT, '17-after-zero-trigger.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-zero-trigger'))

// Triggered > 0 but zero improved
await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 10, improved: 0, not_improved: 10, trigger_rate: 10, improve_rate: 0, not_improve_rate: 100 })) }))
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await page.waitForTimeout(250)
await page.screenshot({ path: path.join(OUT, '18-after-zero-improved.png'), fullPage: true })
report.scenarios.push(await measure(page, 'after-zero-improved'))

fs.writeFileSync(path.join(OUT, 'audit-after.json'), JSON.stringify(report, null, 2), 'utf8')
console.log(JSON.stringify(report, null, 2))
await browser.close()
