import { chromium } from '@playwright/test'
import fs from 'fs'
const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const events = []
page.on('response', (r) => { if (r.url().includes('rss-health')) events.push({ status: r.status(), url: r.url(), at: Date.now() }) })
page.on('requestfailed', (r) => { if (r.url().includes('rss-health')) events.push({ failed: r.failure()?.errorText, url: r.url(), at: Date.now() }) })
await page.goto('http://localhost:5181/news/login', { waitUntil: 'domcontentloaded', timeout: 60000 })
const login = await page.request.post('http://localhost:5181/news/admin/api/v1/auth/login', { data: { username: 'admin', password: 'admin123' }, timeout: 30000 })
console.log('LOGIN', login.status())
await page.evaluate(() => { localStorage.setItem('admin_username', 'admin'); localStorage.setItem('admin_role', 'admin') })
await page.goto('http://localhost:5181/news/stats/rss-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
await page.locator('.filter-bar .el-radio-button').first().waitFor({ timeout: 60000 })
await page.waitForFunction(() => document.querySelector('.summary-value')?.textContent.trim() !== '0', { timeout: 60000 }).catch(() => {})
await page.waitForTimeout(300)
const clickAt = Date.now()
console.log('CLICK')
const responsePromise = page.waitForResponse((r) => r.url().includes('rss-health') && r.url().includes('refresh=true'), { timeout: 120000 }).catch((e) => ({ error: e.message }))
await page.getByRole('button', { name: '立即巡检' }).click()
let response = null
try { response = await responsePromise } catch (e) { response = { error: e.message } }
let refreshDone = false
try {
  await page.waitForFunction(() => {
    const btn = [...document.querySelectorAll('button')].find((b) => (b.innerText || '').includes('立即巡检'))
    return btn && !btn.classList.contains('is-loading') && !btn.disabled
  }, null, { timeout: 120000 })
  refreshDone = true
} catch (e) { /* timeout */ }
const durationMs = Date.now() - clickAt
const state = await page.evaluate(() => {
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  return {
    summary: [...document.querySelectorAll('.summary-card')].map((c) => txt(c.querySelector('.summary-label')) + '=' + txt(c.querySelector('.summary-value'))),
    rows: document.querySelectorAll('.el-table__body .el-table__row').length,
    error: txt(document.querySelector('.list-load-error')) || null,
    lastCheck: txt(document.querySelector('.last-check')),
    button: txt(document.querySelector('.top-bar button')),
    pageHeight: Math.round(document.querySelector('.rss-health-page')?.getBoundingClientRect().height || 0),
    firstRows: [...document.querySelectorAll('.el-table__body .el-table__row')].slice(0, 5).map((r) => txt(r)),
  }
})
console.log('STATE', JSON.stringify({ durationMs, refreshDone, responseStatus: response?.status?.() ?? null, responseUrl: response?.url?.() ?? null, state, events }, null, 2))
const api = await page.evaluate(async () => {
  const r = await fetch('/news/admin/api/v1/stats/rss-health', { credentials: 'include' })
  return { status: r.status, body: await r.json().catch(() => null) }
})
console.log('API', api.status, api.body?.data ? JSON.stringify({ total: api.body.data.total, ok: api.body.data.ok, fail: api.body.data.fail, unknown: api.body.data.unknown, sources: api.body.data.sources?.length }) : null)
fs.writeFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health/rss-refresh-audit.json.json', JSON.stringify({ durationMs, refreshDone, responseStatus: response?.status?.() ?? null, state, events, api }, null, 2))
await page.screenshot({ path: `${OUT}/rss-health-1440-after-check.png`, fullPage: false })
await page.setViewportSize({ width: 1024, height: 900 })
await page.waitForTimeout(400)
await page.screenshot({ path: `${OUT}/rss-health-1024-after-check.png`, fullPage: false })
await browser.close()
