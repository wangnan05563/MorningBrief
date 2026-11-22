import { chromium } from 'playwright'
import fs from 'node:fs'
import path from 'node:path'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-llm-metrics'
const BASE = 'http://localhost:5181/news'
const data = {
  code: 0, message: 'success', data: {
    total_calls: 100, triggered: 30, improved: 20, not_improved: 10,
    trigger_rate: 30, improve_rate: 66.67, not_improve_rate: 33.33,
    started_at: '2026-11-21T07:52:04', pid: 17180,
    meta: {
      total_calls: { label: '改写调用总数', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
      triggered: { label: '触发重试', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
      improved: { label: '重试有改善', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
      not_improved: { label: '重试未改善', unit: 'count', display: { unit: '次', factor: 1, precision: 0 } },
      trigger_rate: { label: '触发率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
      improve_rate: { label: '改善率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
      not_improve_rate: { label: '未改善率', unit: 'percent', display: { unit: '%', factor: 1, precision: 2 } },
    },
  },
}
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

await page.route('**/admin/api/v1/stats/llm-metrics*', async (route) => {
  await new Promise((r) => setTimeout(r, 5000))
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(data) })
})
await page.goto(BASE + '/stats/llm-metrics?loading-audit=1', { waitUntil: 'domcontentloaded' })
await page.waitForSelector('[data-guide="llm-metrics-page"]', { timeout: 30000 })
// Wait for the startup splash to be removed so the page itself is visible.
await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
await page.waitForTimeout(300)
await page.screenshot({ path: path.join(OUT, '05a-initial-loading-zeros.png'), fullPage: true })
const state = await page.evaluate(() => ({
  loadingMask: !!document.querySelector('.el-loading-mask') && getComputedStyle(document.querySelector('.el-loading-mask')).display !== 'none',
  rateValues: [...document.querySelectorAll('.rate-value')].map((e) => e.textContent.trim()),
  countValues: [...document.querySelectorAll('.count-value')].map((e) => e.textContent.trim()),
  rateCards: document.querySelectorAll('.rate-card').length,
  empty: !!document.querySelector('[data-guide="llm-metrics-empty"]'),
  bodyText: document.body.innerText.replace(/\s+/g, ' ').trim().slice(0, 500),
}))
fs.writeFileSync(path.join(OUT, 'audit-initial-loading.json'), JSON.stringify(state, null, 2), 'utf8')
console.log(JSON.stringify(state, null, 2))
await browser.close()
