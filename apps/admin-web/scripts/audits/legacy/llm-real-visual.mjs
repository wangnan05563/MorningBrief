import { chromium } from 'playwright'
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
async function shot(page, name) {
  await page.mouse.move(720, 90)
  await page.waitForTimeout(350)
  await page.screenshot({ path: path.join(OUT, name), fullPage: true })
}
async function open(page) {
  await page.goto(BASE + '/stats/llm-metrics?real-visual=' + Date.now(), { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="llm-metrics-page"]', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
}
async function waitLoaded(page) {
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
}
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) }))
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await shot(page, '13-after-populated-1440.png')
await page.setViewportSize({ width: 1024, height: 768 })
await shot(page, '14-after-populated-1024.png')

await page.setViewportSize({ width: 1440, height: 900 })
await page.unroute(URLPAT)
await page.route(URLPAT, async (route) => {
  await new Promise((r) => setTimeout(r, 3500))
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated()) })
})
await open(page)
await page.waitForSelector('[data-guide="llm-metrics-skeleton"]', { timeout: 15000 })
await shot(page, '15-after-initial-loading.png')
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)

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
await page.waitForTimeout(400)
await shot(page, '16-after-refresh-error-stale.png')

await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 0, improved: 0, not_improved: 0, trigger_rate: 0, improve_rate: 0, not_improve_rate: 0 })) }))
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await shot(page, '17-after-zero-trigger.png')

await page.unroute(URLPAT)
await page.route(URLPAT, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(populated({ total_calls: 100, triggered: 10, improved: 0, not_improved: 10, trigger_rate: 10, improve_rate: 0, not_improve_rate: 100 })) }))
await open(page)
await page.waitForFunction(() => document.querySelectorAll('.rate-card').length === 3, null, { timeout: 15000 })
await waitLoaded(page)
await shot(page, '18-after-zero-improved.png')

console.log('real-login final visual screenshots updated')
await browser.close()
