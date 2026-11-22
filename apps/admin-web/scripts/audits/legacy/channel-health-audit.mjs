import { chromium } from '@playwright/test'
import fs from 'fs'
import path from 'path'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-channel-health'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const consoleErrors = []
const healthRequests = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('request', (req) => { if (req.url().includes('/stats/channel-health')) healthRequests.push(req.url()) })

const snap = async () => page.evaluate(() => {
  const rect = (el) => {
    if (!el) return null
    const r = el.getBoundingClientRect()
    return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
  }
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  const root = document.querySelector('.channel-health-page')
  const pageRect = root?.getBoundingClientRect()
  const summaryCards = [...(root?.querySelectorAll('.summary-row .el-card') || [])]
  const channelCards = [...(root?.querySelectorAll('.channel-card') || [])]
  const grid = root?.querySelector('.channel-grid [data-guide="channel-health-cards"]')
  const radio = root?.querySelector('.top-bar .el-radio-group')
  return {
    url: location.href,
    viewport: { w: innerWidth, h: innerHeight },
    body: { scrollWidth: document.body.scrollWidth, scrollHeight: document.body.scrollHeight },
    page: rect(root),
    pagePaddingRight: pageRect ? Math.round(innerWidth - pageRect.right) : null,
    topBar: { rect: rect(root?.querySelector('.top-bar')), groupAria: radio?.getAttribute('aria-label'), groupRole: radio?.getAttribute('role'), buttons: [...(radio?.querySelectorAll('.el-radio-button') || [])].map((b) => txt(b)), window: txt(root?.querySelector('.window-note')) },
    error: txt(root?.querySelector('.list-load-error')) || null,
    summary: {
      rect: rect(root?.querySelector('.summary-row')),
      cards: summaryCards.map((c) => ({ rect: rect(c), label: txt(c.querySelector('.summary-label')), value: txt(c.querySelector('.summary-value')) })),
    },
    grid: {
      rect: rect(grid),
      cards: channelCards.map((c) => ({
        rect: rect(c),
        name: txt(c.querySelector('.name-text')),
        tag: txt(c.querySelector('.card-header .el-tag:last-child')),
        inactive: txt(c.querySelector('.card-header .el-tag:first-child')),
        metrics: [...(c.querySelectorAll('.metric-item') || [])].map((m) => ({ label: txt(m.querySelector('.metric-label')), value: txt(m.querySelector('.metric-value')) })),
        caption: txt(c.querySelector('[data-guide="channel-health-trend-caption"]')),
        canvas: rect(c.querySelector('canvas')),
        empty: txt(c.querySelector('.el-empty')) || null,
      })),
      gapAfterLast: pageRect && channelCards.length ? Math.round(pageRect.right - channelCards.at(-1).getBoundingClientRect().right) : null,
    },
    empty: txt(root?.querySelector('[data-guide="channel-health-empty"]')) || null,
    loadingMasks: [...(root?.querySelectorAll('.el-loading-mask') || [])].map((m) => ({ rect: rect(m), visible: getComputedStyle(m).display !== 'none' })),
  }
})

try {
  await page.goto('http://localhost:5181/news/login', { waitUntil: 'domcontentloaded', timeout: 60000 })
  const loginRes = await page.request.post('http://localhost:5181/news/admin/api/v1/auth/login', {
    data: { username: 'admin', password: 'admin123' }, timeout: 60000,
  })
  if (loginRes.status() !== 200) throw new Error(`login ${loginRes.status()}`)
  await page.evaluate(() => {
    localStorage.setItem('admin_username', 'admin')
    localStorage.setItem('admin_role', 'admin')
  })
  const started = Date.now()
  await page.goto('http://localhost:5181/news/stats/channel-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.channel-health-page').waitFor({ timeout: 60000 })
  await page.locator('.channel-grid .el-loading-mask').waitFor({ state: 'hidden', timeout: 60000 }).catch(() => {})
  await page.waitForTimeout(700)
  const renderMs = Date.now() - started
  const base = await snap()
  await page.screenshot({ path: path.join(OUT, 'channel-health-1440-before.png'), fullPage: false })

  const api = await page.evaluate(async () => {
    const r = await fetch('/news/admin/api/v1/stats/channel-health?range_days=7', { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  })

  let rangeSwitch = null
  const btn14 = page.locator('.el-radio-button').filter({ hasText: '近 14 天' })
  if (await btn14.count()) {
    const beforeCount = healthRequests.length
    await btn14.click()
    await page.waitForTimeout(1200)
    const after = await snap()
    rangeSwitch = {
      requestsAdded: healthRequests.length - beforeCount,
      last: healthRequests.at(-1) || null,
      window: after.topBar.window,
      summary: after.summary.cards.map((c) => `${c.label}=${c.value}`),
      loadingMasks: after.loadingMasks,
    }
    await page.screenshot({ path: path.join(OUT, 'channel-health-14d.png'), fullPage: false })
  }

  await page.setViewportSize({ width: 1024, height: 900 })
  await page.waitForTimeout(500)
  const narrow = await snap()
  await page.screenshot({ path: path.join(OUT, 'channel-health-1024.png'), fullPage: false })

  const result = { renderMs, base, api, rangeSwitch, narrow, healthRequests, consoleErrors }
  fs.writeFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-channel-health/channel-health-audit.json.json', JSON.stringify(result, null, 2))
  console.log(JSON.stringify({
    renderMs,
    apiStatus: api.status,
    apiChannels: api.body?.data?.channels?.length ?? null,
    apiSummary: api.body?.data?.summary ?? null,
    page: base.page,
    groupAria: base.topBar.groupAria,
    window: base.topBar.window,
    summaryCards: base.summary.cards.map((c) => ({ label: c.label, value: c.value, w: c.rect.w, x: c.rect.x })),
    channelCount: base.grid.cards.length,
    channelCards: base.grid.cards.map((c) => ({ name: c.name, tag: c.tag, w: c.rect.w, h: c.rect.h, x: c.rect.x, canvas: c.canvas, caption: c.caption })),
    gapAfterLast: base.grid.gapAfterLast,
    empty: base.empty,
    loadingMasks: base.loadingMasks,
    rangeSwitch,
    narrowCards: narrow.grid.cards.map((c) => ({ name: c.name, w: c.rect.w, x: c.rect.x })),
    consoleErrors: consoleErrors.length,
  }, null, 2))
} finally {
  await browser.close()
}
