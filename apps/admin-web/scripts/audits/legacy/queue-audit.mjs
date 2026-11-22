import { chromium } from '@playwright/test'
import fs from 'fs'
import path from 'path'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261120-queue'
fs.mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
const consoleErrors = []
page.on('console', (msg) => {
  if (msg.type() === 'error') consoleErrors.push(msg.text())
})

const snap = async () => page.evaluate(() => {
  const rect = (el) => {
    if (!el) return null
    const r = el.getBoundingClientRect()
    return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
  }
  const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
  const table = document.querySelector('.queue-management .el-table')
  return {
    url: location.href,
    viewport: { w: innerWidth, h: innerHeight },
    body: { scrollWidth: document.body.scrollWidth, scrollHeight: document.body.scrollHeight },
    page: rect(document.querySelector('.queue-management')),
    stats: [...document.querySelectorAll('.queue-management .stat-card')].map((c) => ({
      cls: c.className,
      label: txt(c.querySelector('.stat-label')),
      value: txt(c.querySelector('.stat-value')),
      rect: rect(c),
    })),
    config: {
      text: txt(document.querySelector('.queue-management .config-panel')),
      rect: rect(document.querySelector('.queue-management .config-panel')),
      radios: [...document.querySelectorAll('.queue-management .config-panel input[type=radio]')].map((i) => ({ value: i.value, checked: i.checked, aria: i.getAttribute('aria-label') })),
      slider: document.querySelector('.queue-management .concurrency-slider') ? {
        rect: rect(document.querySelector('.queue-management .concurrency-slider')),
        aria: document.querySelector('.queue-management .concurrency-slider [role="slider"]')?.getAttribute('aria-label') || null,
        disabled: document.querySelector('.queue-management .concurrency-slider [role="slider"]')?.getAttribute('aria-disabled') || null,
        readonlyClass: document.querySelector('.queue-management .concurrency-slider')?.classList.contains('is-readonly') || false,
        opacity: getComputedStyle(document.querySelector('.queue-management .concurrency-slider')).opacity,
      } : null,
    },
    filters: [...document.querySelectorAll('.queue-management .filter-panel .el-select')].map((s) => ({
      rect: rect(s),
      aria: s.querySelector('input')?.getAttribute('aria-label') || null,
      placeholder: s.querySelector('input')?.getAttribute('placeholder') || null,
      value: txt(s.querySelector('.el-select__selected-item')) || null,
    })),
    table: table ? {
      rect: rect(table),
      scrollWidth: table.scrollWidth,
      clientWidth: table.clientWidth,
      headers: [...table.querySelectorAll('thead th')].map((th) => txt(th)),
      rows: [...table.querySelectorAll('tbody tr.el-table__row')].map((tr) => ({
        text: txt(tr).slice(0, 320),
        cells: [...tr.querySelectorAll('td')].map((td) => txt(td)),
        buttons: [...tr.querySelectorAll('button')].map((b) => ({
          name: b.getAttribute('aria-label') || txt(b),
          disabled: b.disabled,
          rect: rect(b),
        })),
        checkbox: !!tr.querySelector('input[type=checkbox]'),
      })),
    } : null,
    pagination: document.querySelector('.queue-management .pagination') ? {
      text: txt(document.querySelector('.queue-management .pagination')),
      rect: rect(document.querySelector('.queue-management .pagination')),
    } : null,
    buttons: [...document.querySelectorAll('.queue-management button')].map((b) => ({
      name: b.getAttribute('aria-label') || txt(b),
      text: txt(b.querySelector('.icon-btn__text')),
      disabled: b.disabled,
      rect: rect(b),
    })),
    alerts: [...document.querySelectorAll('.queue-management .el-alert')].map((a) => ({ text: txt(a), rect: rect(a) })),
    empty: txt(document.querySelector('.queue-management .el-table__empty-block')) || null,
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
  await page.goto('http://localhost:5181/news/queue', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.queue-management').waitFor({ timeout: 60000 })
  await page.locator('#app-splash').waitFor({ state: 'hidden', timeout: 30000 }).catch(() => {})
  await page.locator('.queue-management .el-table__row').first().waitFor({ timeout: 30000 }).catch(() => {})
  await page.waitForTimeout(1000)
  const renderMs = Date.now() - started
  const base = await snap()
  await page.screenshot({ path: path.join(OUT, 'queue-1440-after.png'), fullPage: false })

  // 先记录真实接口统计，判断卡片是否一致
  const apiStats = await page.evaluate(async () => {
    const r = await fetch('/news/admin/api/v1/queue/stats', { credentials: 'include' })
    return { status: r.status, body: await r.json().catch(() => null) }
  })

  // 打开第一条失败任务详情（只读）
  let detail = null
  const firstDetail = page.getByRole('button', { name: '详情' }).first()
  if (await firstDetail.count()) {
    await firstDetail.click()
    await page.locator('.el-drawer').waitFor({ state: 'visible', timeout: 20000 })
    await page.waitForTimeout(500)
    detail = await page.evaluate(() => {
      const rect = (el) => {
        if (!el) return null
        const r = el.getBoundingClientRect()
        return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height) }
      }
      const txt = (el) => (el?.innerText || el?.textContent || '').replace(/\s+/g, ' ').trim()
      const drawer = document.querySelector('.el-drawer')
      return {
        title: txt(drawer?.querySelector('.el-drawer__title')),
        text: txt(drawer),
        hasStepsTitle: !!drawer?.querySelector('.steps-title'),
        hasTimeline: !!drawer?.querySelector('.el-timeline'),
        hasErrorAlert: !!drawer?.querySelector('.el-alert'),
        stepCount: drawer?.querySelectorAll('.el-timeline-item').length || 0,
        stepNames: [...(drawer?.querySelectorAll('.step-name') || [])].map((d) => txt(d)),
        stepErrors: [...(drawer?.querySelectorAll('.step-error') || [])].map((d) => txt(d)),
        stepDurations: [...(drawer?.querySelectorAll('.step-duration') || [])].map((d) => txt(d)),
        stepMetas: [...(drawer?.querySelectorAll('.step-meta') || [])].map((d) => txt(d)),
        failureReason: txt(drawer?.querySelector('.task-error__text')),
        loadingError: txt(drawer?.querySelector('.list-load-error')),
        emptyText: txt(drawer?.querySelector('.el-empty')),
        descriptions: [...(drawer?.querySelectorAll('.el-descriptions__label') || [])].map((d) => txt(d)),
        rect: rect(drawer),
      }
    })
    await page.screenshot({ path: path.join(OUT, 'queue-detail-after.png'), fullPage: false })
    await page.keyboard.press('Escape')
    await page.waitForTimeout(300)
  }

  // 优先级筛选可选项（只读，记录 0 是否存在）
  let priorityOptions = []
  const prioritySelect = page.locator('.queue-management .filter-panel .el-select').nth(2)
  if (await prioritySelect.count()) {
    await prioritySelect.click()
    await page.waitForTimeout(300)
    priorityOptions = await page.locator('.el-select-dropdown__item:visible').allInnerTexts()
    await page.keyboard.press('Escape')
    await page.waitForTimeout(200)
  }

  // operator 视角：不操作写接口，只检查可见控件
  await page.evaluate(() => localStorage.setItem('admin_role', 'operator'))
  await page.reload({ waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.queue-management').waitFor({ timeout: 60000 })
  await page.locator('.queue-management .el-table__row').first().waitFor({ timeout: 30000 }).catch(() => {})
  await page.waitForTimeout(800)
  const operator = await snap()
  await page.screenshot({ path: path.join(OUT, 'queue-operator-after.png'), fullPage: false })

  // 回 admin，真实筛选状态=失败（只读）
  await page.evaluate(() => localStorage.setItem('admin_role', 'admin'))
  await page.reload({ waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.queue-management').waitFor({ timeout: 60000 })
  await page.locator('.queue-management .el-table__row').first().waitFor({ timeout: 30000 }).catch(() => {})
  await page.waitForTimeout(600)
  const statusSelect = page.locator('.queue-management .filter-panel .el-select').first()
  await statusSelect.click()
  await page.waitForTimeout(300)
  const failedOption = page.locator('.el-select-dropdown__item:visible').filter({ hasText: '失败' }).first()
  let filtered = null
  if (await failedOption.count()) {
    await failedOption.click()
    await page.waitForTimeout(1200)
    filtered = await snap()
    await page.screenshot({ path: path.join(OUT, 'queue-filter-failed-after.png'), fullPage: false })
  }

  console.log(JSON.stringify({ renderMs, base, apiStats, detail, priorityOptions, operator, filtered, consoleErrors }, null, 2))
} finally {
  await browser.close()
}
