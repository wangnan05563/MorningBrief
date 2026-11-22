import { chromium } from '@playwright/test'
import fs from 'fs'
import path from 'path'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const consoleErrors = []
const rssRequests = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('request', (req) => { if (req.url().includes('/stats/rss-health')) rssRequests.push(req.url()) })

const snap = async () => page.evaluate(() => {
  const rect = (el) => {
    if (!el) return null
    const r = el.getBoundingClientRect()
    return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
  }
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  const root = document.querySelector('.rss-health-page')
  const pageRect = root?.getBoundingClientRect()
  const cards = [...(root?.querySelectorAll('.summary-row .el-card') || [])]
  const table = root?.querySelector('.el-table')
  const tableBody = root?.querySelector('.el-table__body-wrapper')
  const header = root?.querySelector('.el-table__header-wrapper')
  const rows = [...(root?.querySelectorAll('.el-table__body .el-table__row') || [])]
  const buttons = [...(root?.querySelectorAll('.el-radio-button') || [])]
  const cols = [...(root?.querySelectorAll('.el-table__header th') || [])]
  return {
    url: location.href,
    viewport: { w: innerWidth, h: innerHeight },
    body: { scrollWidth: document.body.scrollWidth, scrollHeight: document.body.scrollHeight },
    page: rect(root),
    pagePaddingRight: pageRect ? Math.round(innerWidth - pageRect.right) : null,
    topBar: { rect: rect(root?.querySelector('.top-bar')), lastCheck: txt(root?.querySelector('.last-check')), button: txt(root?.querySelector('.top-bar button')) },
    summary: {
      rect: rect(root?.querySelector('.summary-row')),
      cards: cards.map((c) => ({ rect: rect(c), label: txt(c.querySelector('.summary-label')), value: txt(c.querySelector('.summary-value')) })),
    },
    scopeNotes: [...(root?.querySelectorAll('.scope-note') || [])].map((n) => ({ rect: rect(n), text: txt(n), uptime: txt(n.querySelector('.scope-note__uptime')) })),
    filter: {
      rect: rect(root?.querySelector('.filter-bar')),
      groupAria: root?.querySelector('.filter-bar .el-radio-group')?.getAttribute('aria-label'),
      groupRole: root?.querySelector('.filter-bar .el-radio-group')?.getAttribute('role'),
      buttons: buttons.map((b) => txt(b)),
      input: rect(root?.querySelector('.filter-input')),
    },
    table: {
      rect: rect(table),
      card: rect(root?.querySelector('.table-card')),
      body: rect(tableBody),
      header: rect(header),
      innerWidth: tableBody ? tableBody.scrollWidth : null,
      clientWidth: tableBody ? tableBody.clientWidth : null,
      overflowX: tableBody ? getComputedStyle(tableBody).overflowX : null,
      rowCount: rows.length,
      totalBodyHeight: tableBody ? tableBody.scrollHeight : null,
      pager: Boolean(root?.querySelector('.el-pagination')),
      columns: cols.map((th) => ({ label: txt(th), rect: rect(th) })),
    },
    rows: rows.slice(0, 8).map((r) => ({
      rect: rect(r),
      text: txt(r),
      cells: [...r.querySelectorAll('td')].map((td) => ({ text: txt(td), rect: rect(td) })),
    })),
    error: txt(root?.querySelector('.list-load-error')) || null,
    empty: txt(root?.querySelector('.el-empty')) || null,
    loadingMasks: [...(root?.querySelectorAll('.el-loading-mask') || [])].map((m) => ({ rect: rect(m), display: getComputedStyle(m).display })),
    buttonsDisabled: [...(root?.querySelectorAll('button') || [])].map((b) => ({ text: txt(b), disabled: b.disabled })),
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
  await page.goto('http://localhost:5181/news/stats/rss-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.rss-health-page').waitFor({ timeout: 60000 })
  await page.locator('.filter-bar .el-radio-button').first().waitFor({ timeout: 60000 }).catch(() => {})
  await page.waitForFunction(() => {
    const first = document.querySelector('.summary-value')
    return first && first.textContent.trim() !== '0'
  }, { timeout: 60000 }).catch(() => {})
  await page.waitForTimeout(800)
  const renderMs = Date.now() - started
  const base = await snap()
  await page.screenshot({ path: path.join(OUT, 'rss-health-1440-baseline.png'), fullPage: false })
  await page.screenshot({ path: path.join(OUT, 'rss-health-1440-full.png'), fullPage: true })

  const api = await page.evaluate(async () => {
    const r = await fetch('/news/admin/api/v1/stats/rss-health', { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  })

  // 状态筛选：失败
  const failBtn = page.locator('.el-radio-button').filter({ hasText: '失败' })
  await failBtn.click()
  await page.waitForTimeout(300)
  const failFilter = await snap()
  await page.screenshot({ path: path.join(OUT, 'rss-health-fail-filter.png'), fullPage: false })
  await page.locator('.el-radio-button').filter({ hasText: '全部' }).click()
  await page.waitForTimeout(200)

  // 搜索命中计数
  const input = page.getByPlaceholder('按源名/URL/品类搜索')
  await input.fill('人民')
  await page.waitForTimeout(300)
  const search = await snap()
  await page.screenshot({ path: path.join(OUT, 'rss-health-search.png'), fullPage: false })
  await input.fill('')

  // 1024 窄屏
  await page.setViewportSize({ width: 1024, height: 900 })
  await page.waitForTimeout(400)
  const narrow = await snap()
  await page.screenshot({ path: path.join(OUT, 'rss-health-1024.png'), fullPage: false })

  // 真实立即巡检：记录耗时、结果、失败提示
  await page.setViewportSize({ width: 1440, height: 1000 })
  await page.waitForTimeout(300)
  const refreshStarted = Date.now()
  await page.getByRole('button', { name: '立即巡检' }).click()
  let refresh = { durationMs: null, error: null, rowCount: null, summary: null, lastCheck: null, buttonDisabled: null }
  try {
    await page.waitForFunction(() => {
      const btn = [...document.querySelectorAll('button')].find((b) => (b.innerText || '').includes('立即巡检'))
      return btn && !btn.disabled
    }, { timeout: 90000 })
  } catch (e) {
    refresh.error = `wait-timeout: ${e.message.slice(0, 120)}`
  }
  refresh.durationMs = Date.now() - refreshStarted
  const afterRefresh = await snap()
  refresh.rowCount = afterRefresh.table.rowCount
  refresh.summary = afterRefresh.summary.cards.map((c) => `${c.label}=${c.value}`)
  refresh.lastCheck = afterRefresh.topBar.lastCheck
  refresh.error = refresh.error || afterRefresh.error
  await page.screenshot({ path: path.join(OUT, 'rss-health-after-refresh.png'), fullPage: false })

  const result = { renderMs, base, api, failFilter, search, narrow, refresh, rssRequests, consoleErrors }
  fs.writeFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health/rss-health-audit.json.json', JSON.stringify(result, null, 2))
  console.log(JSON.stringify({
    renderMs,
    apiStatus: api.status,
    apiTotal: api.body?.data?.total ?? null,
    apiSummary: api.body?.data ? { ok: api.body.data.ok, fail: api.body.data.fail, unknown: api.body.data.unknown } : null,
    apiSources: api.body?.data?.sources?.length ?? null,
    base: {
      page: base.page,
      body: base.body,
      topBar: base.topBar,
      summary: base.summary.cards.map((c) => ({ label: c.label, value: c.value, w: c.rect.w, h: c.rect.h })),
      filter: { groupAria: base.filter.groupAria, buttons: base.filter.buttons, input: base.filter.input },
      table: base.table,
      columns: base.table.columns.map((c) => ({ label: c.label, w: c.rect.w })),
      firstRows: base.rows.map((r) => r.text.slice(0, 140)),
      empty: base.empty,
      error: base.error,
      loadingMasks: base.loadingMasks,
    },
    failFilter: { rowCount: failFilter.table.rowCount, body: failFilter.table.body, empty: failFilter.empty, summary: failFilter.summary.cards.map((c) => `${c.label}=${c.value}`) },
    search: { rowCount: search.table.rowCount, buttons: search.filter.buttons, summary: search.summary.cards.map((c) => `${c.label}=${c.value}`) },
    narrow: { page: narrow.page, body: narrow.body, table: { rect: narrow.table.rect, innerWidth: narrow.table.innerWidth, clientWidth: narrow.table.clientWidth }, columns: narrow.table.columns.map((c) => ({ label: c.label, w: c.rect.w })) },
    refresh,
    rssRequests: rssRequests.map((u) => u.split('?')[1] || ''),
    consoleErrors: consoleErrors.length,
  }, null, 2))
} finally {
  await browser.close()
}
