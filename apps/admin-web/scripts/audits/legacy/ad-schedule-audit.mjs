import { chromium } from '@playwright/test'
import fs from 'fs'
import path from 'path'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261120-ad-schedule'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const consoleErrors = []
const scheduleRequests = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('request', (req) => {
  if (req.url().includes('/ads/schedule') && req.method() === 'GET') scheduleRequests.push(req.url())
})

const snap = async () => page.evaluate(() => {
  const rect = (el) => {
    if (!el) return null
    const r = el.getBoundingClientRect()
    return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
  }
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  const root = document.querySelector('.ad-schedule')
  const picker = root?.querySelector('.el-date-editor input')
  const calendar = root?.querySelector('.el-calendar')
  const cells = [...(root?.querySelectorAll('.date-cell') || [])]
  const dataCells = cells.filter((c) => c.querySelector('.slot-name'))
  const conflicts = [...(root?.querySelectorAll('.slot-conflict') || [])]
  return {
    url: location.href,
    viewport: { w: innerWidth, h: innerHeight },
    body: { scrollWidth: document.body.scrollWidth, scrollHeight: document.body.scrollHeight },
    page: rect(root),
    toolbar: {
      rect: rect(root?.querySelector('.toolbar')),
      picker: picker ? {
        value: picker.value,
        aria: picker.getAttribute('aria-label'),
        placeholder: picker.getAttribute('placeholder'),
        readonly: picker.readOnly,
        rect: rect(picker),
      } : null,
    },
    legend: {
      rect: rect(root?.querySelector('.legend')),
      items: [...(root?.querySelectorAll('.legend-item') || [])].map((i) => txt(i)),
    },
    monthEmpty: root?.querySelector('.month-empty-hint') ? {
      text: txt(root.querySelector('.month-empty-hint')),
      rect: rect(root.querySelector('.month-empty-hint')),
    } : null,
    calendar: calendar ? {
      rect: rect(calendar),
      scrollWidth: calendar.scrollWidth,
      clientWidth: calendar.clientWidth,
      title: txt(calendar.querySelector('.el-calendar__title')),
      headerButtons: [...calendar.querySelectorAll('.el-calendar__button-group button')].map((b) => ({
        text: txt(b), aria: b.getAttribute('aria-label'), rect: rect(b),
      })),
      weekdayHeaders: [...calendar.querySelectorAll('thead th')].map((th) => txt(th)),
      cellCount: cells.length,
      otherMonthCount: cells.filter((c) => c.classList.contains('other-month')).length,
      selected: txt(calendar.querySelector('td.is-selected .date-num')) || null,
      today: txt(calendar.querySelector('td.is-today .date-num')) || null,
      dataCells: dataCells.slice(0, 30).map((c) => ({
        day: txt(c.querySelector('.date-num')),
        slots: [...c.querySelectorAll('.slot')].filter((s) => s.querySelector('.slot-name')).map((s) => ({
          text: txt(s),
          classes: [...s.classList],
          nameAria: s.querySelector('.slot-name')?.getAttribute('aria-label') || null,
          nameTitle: s.querySelector('.slot-name')?.getAttribute('title') || null,
        })),
      })),
      statusTags: [...(calendar.querySelectorAll('.slot-status-tag') || [])].slice(0, 20).map((t) => ({ text: txt(t), classes: [...t.classList] })),
      conflicts: conflicts.slice(0, 10).map((c) => txt(c)),
    } : null,
    loadError: root?.querySelector('.list-load-error') ? txt(root.querySelector('.list-load-error')) : null,
    alerts: [...(root?.querySelectorAll('.el-message') || [])].map((m) => txt(m)),
  }
})

try {
  await page.goto('http://localhost:5181/news/login', { waitUntil: 'domcontentloaded', timeout: 60000 })
  const loginRes = await page.request.post('http://localhost:5181/news/admin/api/v1/auth/login', {
    data: { username: 'admin', password: 'admin123' }, timeout: 30000,
  })
  if (loginRes.status() !== 200) throw new Error(`login ${loginRes.status()}: ${await loginRes.text()}`)
  await page.evaluate(() => {
    localStorage.setItem('admin_username', 'admin')
    localStorage.setItem('admin_role', 'admin')
  })
  const started = Date.now()
  await page.goto('http://localhost:5181/news/ads/schedule', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.ad-schedule').waitFor({ timeout: 60000 })
  await page.locator('.ad-schedule .el-calendar').waitFor({ timeout: 60000 }).catch(() => {})
  await page.waitForTimeout(1200)
  const renderMs = Date.now() - started
  const base = await snap()
  await page.screenshot({ path: path.join(OUT, 'ad-schedule-1440-baseline.png'), fullPage: false })

  const month = base.toolbar?.picker?.value?.replace(/[^0-9]/g, '') || new Date().toISOString().slice(0, 7).replace('-', '')
  const apiMonth = `${month.slice(0, 4)}-${month.slice(4, 6)}`
  const apiSchedule = await page.evaluate(async (m) => {
    const r = await fetch(`/news/admin/api/v1/ads/schedule?month=${m}`, { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  }, apiMonth)

  // 点击有排期的日期格：当前页面是否会给出“当天详情”
  let clickDate = null
  const dataCell = page.locator('.ad-schedule .date-cell:not(.other-month)').filter({ has: page.locator('.slot-name') }).first()
  if (await dataCell.count()) {
    const before = await snap()
    await dataCell.locator('.date-num').click()
    await page.waitForTimeout(500)
    const after = await snap()
    clickDate = {
      clickedDay: before.calendar?.dataCells?.[0]?.day || null,
      selectedBefore: before.calendar?.selected,
      selectedAfter: after.calendar?.selected,
      pageChanged: JSON.stringify(before.calendar) !== JSON.stringify(after.calendar),
      detailVisible: await page.locator('.el-drawer, .el-dialog, .day-detail').count() > 0,
    }
    await page.screenshot({ path: path.join(OUT, 'ad-schedule-date-click.png'), fullPage: false })
  }

  // 月份切换：记录请求与标题，验证选择器/日历同步
  const next = page.locator('.el-calendar__button-group button').last()
  const requestsBefore = scheduleRequests.length
  let monthSwitch = null
  if (await next.count()) {
    const beforeTitle = base.calendar?.title
    await next.click()
    await page.waitForTimeout(1200)
    const after = await snap()
    monthSwitch = {
      requestsAdded: scheduleRequests.length - requestsBefore,
      lastRequest: scheduleRequests.at(-1) || null,
      titleBefore: beforeTitle,
      titleAfter: after.calendar?.title,
      pickerAfter: after.toolbar?.picker?.value,
    }
    await page.screenshot({ path: path.join(OUT, 'ad-schedule-next-month.png'), fullPage: false })
  }

  // 快速连点下个月 3 次：观察是否发出多余请求、最终月份是否一致
  let rapidSwitch = null
  if (await next.count()) {
    const beforeCount = scheduleRequests.length
    await next.click({ clickCount: 3, delay: 0 })
    await page.waitForTimeout(1800)
    const after = await snap()
    rapidSwitch = {
      requestsAdded: scheduleRequests.length - beforeCount,
      titleAfter: after.calendar?.title,
      pickerAfter: after.toolbar?.picker?.value,
      lastRequest: scheduleRequests.at(-1) || null,
    }
  }

  const result = { renderMs, base, apiMonth, apiSchedule, clickDate, monthSwitch, rapidSwitch, scheduleRequests, consoleErrors }
  fs.writeFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261120-ad-schedule/ad-schedule-audit.json.json', JSON.stringify(result, null, 2))
  console.log(JSON.stringify({
    renderMs,
    apiStatus: apiSchedule.status,
    placements: apiSchedule.body?.data?.placements?.length,
    title: base.calendar?.title,
    picker: base.toolbar?.picker?.value,
    pickerAria: base.toolbar?.picker?.aria,
    cellCount: base.calendar?.cellCount,
    dataCells: base.calendar?.dataCells?.length,
    conflicts: base.calendar?.conflicts?.length,
    monthEmpty: base.monthEmpty?.text,
    page: base.page,
    calendar: base.calendar?.rect,
    body: base.body,
    clickDate,
    monthSwitch,
    rapidSwitch,
    consoleErrors: consoleErrors.length,
  }, null, 2))
} finally {
  await browser.close()
}
