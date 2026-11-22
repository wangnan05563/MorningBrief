import { chromium } from 'playwright'
import path from 'node:path'
import fs from 'node:fs'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-workflows'
const BASE = 'http://localhost:5181/news'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
const consoleErrors = []
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()) })
page.on('pageerror', (e) => consoleErrors.push('PAGEERROR: ' + e.message))

function contrast(rgb1, rgb2) {
  const parse = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
  const lum = (rgb) => {
    const a = rgb.map((v) => {
      v /= 255
      return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
    })
    return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
  }
  const l1 = lum(parse(rgb1)); const l2 = lum(parse(rgb2))
  return +((Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)).toFixed(2)
}
async function colors(loc) {
  const v = await loc.evaluate((node) => {
    const cs = getComputedStyle(node)
    let bg = cs.backgroundColor
    if (bg === 'rgba(0, 0, 0, 0)') {
      let p = node.parentElement
      while (p && getComputedStyle(p).backgroundColor === 'rgba(0, 0, 0, 0)') p = p.parentElement
      bg = p ? getComputedStyle(p).backgroundColor : 'rgb(255,255,255)'
    }
    return { fg: cs.color, bg, fontSize: cs.fontSize, text: node.innerText?.trim() }
  })
  return { ...v, contrast: contrast(v.fg, v.bg) }
}
async function shot(name, fullPage = false) {
  await page.keyboard.press('Escape')
  await page.evaluate(() => {
    if (document.activeElement instanceof HTMLElement) document.activeElement.blur()
  })
  await page.mouse.move(24, 840)
  await page.waitForTimeout(500)
  await page.screenshot({ path: path.join(OUT, name), fullPage })
}
async function open(url) {
  await page.goto(BASE + url, { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="workflows-page"]', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 20000 })
  await page.waitForTimeout(400)
}
async function openDetail(id) {
  await page.goto(BASE + '/workflows/' + id, { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('.workflow-detail', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 20000 })
  await page.waitForTimeout(400)
}

await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

await open('/workflows')
const list1440 = await page.evaluate(() => {
  const q = (s) => document.querySelector(s)
  const box = (el) => el ? { x: Math.round(el.getBoundingClientRect().x), y: Math.round(el.getBoundingClientRect().y), w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height), right: Math.round(el.getBoundingClientRect().right) } : null
  const wrap = q('.el-table .el-scrollbar__wrap')
  return {
    viewport: innerWidth,
    docScrollWidth: document.documentElement.scrollWidth,
    topBar: box(q('.top-bar')),
    filterBar: box(q('.filter-bar')),
    topActions: box(q('.top-actions')),
    actions: [...document.querySelectorAll('.top-actions button')].map((b) => ({ text: b.innerText.trim(), aria: b.getAttribute('aria-label'), w: Math.round(b.getBoundingClientRect().width) })),
    table: box(q('.el-table')),
    innerScrollWidth: wrap?.scrollWidth,
    clientWidth: wrap?.clientWidth,
    headers: [...document.querySelectorAll('.el-table__header th')].map((th) => ({ text: th.innerText.trim(), x: Math.round(th.getBoundingClientRect().x), w: Math.round(th.getBoundingClientRect().width), right: Math.round(th.getBoundingClientRect().right) })),
    rows: document.querySelectorAll('.el-table__body-wrapper .el-table__row').length,
  }
})
const allChannel = await colors(page.locator('.top-actions button[aria-label="全频道启动"]'))
const manual = await colors(page.locator('.top-actions button[aria-label="手动触发"]'))
const batch = await colors(page.locator('.top-actions button[aria-label="批量删除"]'))
await shot('20-after-list-1440.png', true)

await page.locator('.el-table__body-wrapper .el-checkbox').first().check()
await page.waitForTimeout(250)
const batchEnabled = await colors(page.locator('.top-actions button[aria-label="批量删除"]'))
await shot('35-after-batch-selected.png')
await page.locator('.el-table__body-wrapper .el-checkbox').first().uncheck()
await page.waitForTimeout(250)

await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(600)
const list1024 = await page.evaluate(() => {
  const q = (s) => document.querySelector(s)
  const box = (el) => el ? { x: Math.round(el.getBoundingClientRect().x), y: Math.round(el.getBoundingClientRect().y), w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height) } : null
  const wrap = q('.el-table .el-scrollbar__wrap')
  return {
    viewport: innerWidth,
    docScrollWidth: document.documentElement.scrollWidth,
    topBar: box(q('.top-bar')),
    filterBar: box(q('.filter-bar')),
    topActions: box(q('.top-actions')),
    table: box(q('.el-table')),
    innerScrollWidth: wrap?.scrollWidth,
    clientWidth: wrap?.clientWidth,
    headers: [...document.querySelectorAll('.el-table__header th')].map((th) => ({ text: th.innerText.trim(), x: Math.round(th.getBoundingClientRect().x), w: Math.round(th.getBoundingClientRect().width), right: Math.round(th.getBoundingClientRect().right) })),
  }
})
await shot('21-after-list-1024.png')

await page.setViewportSize({ width: 1440, height: 900 })
await page.waitForTimeout(500)
await openDetail('wf-20261121-0008')
const stepTitle = await colors(page.locator('.el-step__title.is-success').first())
const stepCircle = await colors(page.locator('.el-step__head.is-success .el-step__icon').first())
const breadcrumb = await colors(page.locator('[data-guide="breadcrumb-parent"]'))
const detail1440 = await page.evaluate(() => {
  const q = (s) => document.querySelector(s)
  const wrap = q('.table-card .el-table .el-scrollbar__wrap')
  const row = [...document.querySelectorAll('.table-card .el-table__body tr')].find((r) => r.innerText.includes('LLM改写'))
  return {
    innerScrollWidth: wrap?.scrollWidth,
    clientWidth: wrap?.clientWidth,
    headers: [...document.querySelectorAll('.table-card .el-table__header th')].map((th) => th.innerText.trim()),
    historyError: row ? {
      text: row.querySelectorAll('td')[6]?.innerText.trim(),
      hasBadge: !!row.querySelector('.step-error__label'),
      badgeText: row.querySelector('.step-error__label')?.innerText.trim(),
    } : null,
    actionCard: !!q('.action-card'),
    actionButtonText: q('.action-card button')?.innerText.trim(),
  }
})
await shot('22-after-detail-success-1440.png', true)

await page.locator('.el-collapse-item__header').filter({ hasText: 'LLM改写 · 稿件' }).click()
await page.waitForSelector('.script-info .el-tag', { timeout: 30000 })
await page.waitForTimeout(300)
const scriptPanel = await page.evaluate(() => {
  const panel = [...document.querySelectorAll('.el-collapse-item')].find((el) => el.getAttribute('name') === 'rewrite' || el.innerText.includes('LLM改写 · 稿件'))
  const tag = panel?.querySelector('.script-info .el-tag')
  return { tagText: tag?.innerText.trim(), color: tag ? getComputedStyle(tag).color : null, bg: tag ? getComputedStyle(tag).backgroundColor : null }
})
await page.locator('.el-collapse-item').filter({ hasText: 'LLM改写 · 稿件' }).scrollIntoViewIfNeeded()
await page.waitForTimeout(300)
await shot('23-after-detail-script-panel.png')

await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(600)
// 页面滚动容器不是 window；用 Playwright 把顶栏滚进视口，保证 1024 截图从页首开始
await page.locator('.workflow-detail .top-bar').scrollIntoViewIfNeeded()
await page.waitForTimeout(300)
const detail1024 = await page.evaluate(() => {
  const wrap = document.querySelector('.table-card .el-table .el-scrollbar__wrap')
  return {
    innerScrollWidth: wrap?.scrollWidth,
    clientWidth: wrap?.clientWidth,
    headers: [...document.querySelectorAll('.table-card .el-table__header th')].map((th) => ({ text: th.innerText.trim(), right: Math.round(th.getBoundingClientRect().right) })),
    docScrollWidth: document.documentElement.scrollWidth,
  }
})
await shot('24-after-detail-1024.png')

await page.setViewportSize({ width: 1440, height: 900 })
await openDetail('wf-20261121-0010')
await shot('25-after-detail-failed-1440.png', true)
await openDetail('wf-20261121-0013')
await shot('26-after-detail-queued-1440.png', true)

const audit = { list1440, list1024, detail1440, detail1024, scriptPanel, colors: { allChannel, manual, batch, batchEnabled, stepTitle, stepCircle, breadcrumb }, consoleErrors }
fs.writeFileSync(path.join(OUT, 'audit-after.json'), JSON.stringify(audit, null, 2))
console.log(JSON.stringify(audit, null, 2))
await browser.close()
