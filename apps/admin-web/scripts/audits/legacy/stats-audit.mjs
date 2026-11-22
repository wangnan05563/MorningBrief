import { chromium } from '@playwright/test'
import fs from 'fs'
import path from 'path'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261120-stats'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const consoleErrors = []
const overviewRequests = []
const trendRequests = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('request', (req) => {
  if (req.url().includes('/stats/overview')) overviewRequests.push(req.url())
  if (req.url().includes('/stats/trend')) trendRequests.push(req.url())
})

const snap = async () => page.evaluate(() => {
  const rect = (el) => {
    if (!el) return null
    const r = el.getBoundingClientRect()
    return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
  }
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  const root = document.querySelector('.stats-page')
  const dateInput = root?.querySelector('.top-bar .el-date-editor input')
  const cards = [...(root?.querySelectorAll('.metric-grid .el-card') || [])]
  const row = root?.querySelector('.metric-grid')
  const pageContent = root?.getBoundingClientRect()
  return {
    url: location.href,
    viewport: { w: innerWidth, h: innerHeight },
    body: { scrollWidth: document.body.scrollWidth, scrollHeight: document.body.scrollHeight },
    page: rect(root),
    pageContentRight: pageContent ? Math.round(pageContent.right) : null,
    topBar: { rect: rect(root?.querySelector('.top-bar')), date: dateInput ? {
      value: dateInput.value,
      aria: dateInput.getAttribute('aria-label'),
      placeholder: dateInput.getAttribute('placeholder'),
      rect: rect(dateInput),
    } : null },
    scopeNote: txt(root?.querySelector('[data-guide="stats-scope-note"]')),
    footnote: txt(root?.querySelector('.metric-notes')),
    error: txt(root?.querySelector('.list-load-error')) || null,
    metricRow: row ? {
      rect: rect(row),
      cards: cards.map((c) => ({
        rect: rect(c),
        label: txt(c.querySelector('.metric-label')),
        value: txt(c.querySelector('.metric-value')),
        note: txt(c.querySelector('.metric-note')),
      })),
      gapAfterLast: pageContent ? Math.round(pageContent.right - cards.at(-1).getBoundingClientRect().right) : null,
    } : null,
    trend: {
      tags: [...(root?.querySelectorAll('.el-radio-group') || [])].map((g) => ({
        text: txt(g),
        aria: g.getAttribute('aria-label'),
        rect: rect(g),
        buttons: [...g.querySelectorAll('.el-radio-button')].map((b) => txt(b)),
      })),
      summary: [...(root?.querySelectorAll('.trend-summary > span') || [])].map((s) => txt(s)),
      canvas: rect(root?.querySelector('.trend-plot canvas')),
      plotAria: root?.querySelector('.trend-plot')?.getAttribute('aria-label') || null,
      plotRole: root?.querySelector('.trend-plot')?.getAttribute('role') || null,
      empty: txt(root?.querySelector('.trend-plot .el-empty')) || null,
      loadingMasks: [...(root?.querySelectorAll('.el-loading-mask') || [])].map((m) => ({ rect: rect(m), visible: getComputedStyle(m).display !== 'none' })),
      cardRect: rect(root?.querySelector('.trend-card')),
    },
    bodyLoadingMask: !!document.querySelector('.stats-page > .el-loading-mask'),
  }
})

try {
  await page.goto('http://localhost:5181/news/login', { waitUntil: 'domcontentloaded', timeout: 60000 })
  const loginRes = await page.request.post('http://localhost:5181/news/admin/api/v1/auth/login', {
    data: { username: 'admin', password: 'admin123' }, timeout: 30000,
  })
  if (loginRes.status() !== 200) throw new Error(`login ${loginRes.status()}`)
  await page.evaluate(() => {
    localStorage.setItem('admin_username', 'admin')
    localStorage.setItem('admin_role', 'admin')
  })
  const started = Date.now()
  await page.goto('http://localhost:5181/news/stats', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.stats-page').waitFor({ timeout: 60000 })
  await page.locator('.metric-value').first().waitFor({ timeout: 60000 }).catch(() => {})
  // Vite 首次预构建依赖会触发一次整页刷新，等趋势请求真正结束再截图
  await page.locator('.trend-summary__window').waitFor({ timeout: 60000 }).catch(() => {})
  await page.locator('.trend-canvas .el-loading-mask').waitFor({ state: 'hidden', timeout: 60000 }).catch(() => {})
  await page.waitForTimeout(600)
  const renderMs = Date.now() - started
  const base = await snap()
  await page.screenshot({ path: path.join(OUT, 'stats-1440-baseline.png'), fullPage: false })

  const apiOverview = await page.evaluate(async () => {
    const date = document.querySelector('.top-bar .el-date-editor input')?.value || ''
    const r = await fetch(`/news/admin/api/v1/stats/overview?date=${date}`, { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  })
  const apiTrend = await page.evaluate(async () => {
    const r = await fetch('/news/admin/api/v1/stats/trend?metric=dau&range=7d', { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  })

  // 切换 30 天：只应重发 trend
  let rangeSwitch = null
  const rangeBtn = page.locator('.el-radio-button').filter({ hasText: '30 天' })
  if (await rangeBtn.count()) {
    const o0 = overviewRequests.length
    const t0 = trendRequests.length
    const before = await snap()
    await rangeBtn.click()
    await page.waitForTimeout(1200)
    const after = await snap()
    rangeSwitch = {
      overviewAdded: overviewRequests.length - o0,
      trendAdded: trendRequests.length - t0,
      lastTrend: trendRequests.at(-1) || null,
      summaryBefore: before.trend.summary,
      summaryAfter: after.trend.summary,
      bodyLoadingMask: after.bodyLoadingMask,
      masks: after.trend.loadingMasks,
    }
    await page.screenshot({ path: path.join(OUT, 'stats-range-30d.png'), fullPage: false })
  }

  // 切换完播率：峰值、纵轴、aria
  let metricSwitch = null
  const completionBtn = page.locator('.el-radio-button').filter({ hasText: '完播率' })
  if (await completionBtn.count()) {
    await completionBtn.click()
    await page.waitForTimeout(1200)
    const after = await snap()
    metricSwitch = {
      summary: after.trend.summary,
      plotAria: after.trend.plotAria,
      plotRole: after.trend.plotRole,
      canvas: after.trend.canvas,
    }
    await page.screenshot({ path: path.join(OUT, 'stats-completion.png'), fullPage: false })
  }

  // 改日期：只应重发 overview；观察整页是否被 loading 盖住
  let dateChange = null
  const dateInput = page.locator('.stats-page .top-bar .el-date-editor input')
  if (await dateInput.count()) {
    const o0 = overviewRequests.length
    const t0 = trendRequests.length
    await dateInput.click()
    await dateInput.fill('2026-11-19')
    await page.keyboard.press('Enter')
    await page.waitForTimeout(150)
    const during = await snap()
    await page.waitForTimeout(900)
    const after = await snap()
    dateChange = {
      overviewAdded: overviewRequests.length - o0,
      trendAdded: trendRequests.length - t0,
      lastOverview: overviewRequests.at(-1) || null,
      duringPageMask: during.bodyLoadingMask,
      afterPageMask: after.bodyLoadingMask,
      duringCardValues: during.metricRow?.cards?.map((c) => c.value),
      afterCardValues: after.metricRow?.cards?.map((c) => c.value),
      error: after.error,
    }
    await page.screenshot({ path: path.join(OUT, 'stats-date-change.png'), fullPage: false })
  }

  // 1024 视口：3 列 + 第 5 张跨 2 列，检查行尾无豁口
  await page.setViewportSize({ width: 1024, height: 900 })
  await page.waitForTimeout(500)
  const narrow = await snap()
  await page.screenshot({ path: path.join(OUT, 'stats-1024.png'), fullPage: false })

  const result = { renderMs, base, apiOverview, apiTrend, rangeSwitch, metricSwitch, dateChange, narrow, overviewRequests, trendRequests, consoleErrors }
  fs.writeFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-stats/stats-audit.json.json', JSON.stringify(result, null, 2))
  console.log(JSON.stringify({
    renderMs,
    overviewStatus: apiOverview.status,
    trendStatus: apiTrend.status,
    page: base.page,
    date: base.topBar.date,
    cards: base.metricRow.cards.map((c) => ({ label: c.label, value: c.value, w: c.rect.w })),
    gapAfterLast: base.metricRow.gapAfterLast,
    scope: base.scopeNote,
    footnote: base.footnote,
    trendSummary: base.trend.summary,
    plotAria: base.trend.plotAria,
    plotRole: base.trend.plotRole,
    radioGroups: base.trend.tags.map((g) => ({ aria: g.aria, text: g.text })),
    masks: base.trend.loadingMasks,
    rangeSwitch,
    metricSwitch,
    dateChange,
    narrow: {
      page: narrow.page,
      cards: narrow.metricRow?.cards?.map((c) => ({ x: c.rect.x, w: c.rect.w, h: c.rect.h })),
    },
    consoleErrors: consoleErrors.length,
  }, null, 2))
} finally {
  await browser.close()
}
