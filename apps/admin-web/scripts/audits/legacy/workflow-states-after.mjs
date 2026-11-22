import { chromium } from 'playwright'
import path from 'node:path'
import fs from 'node:fs'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-workflows'
const BASE = 'http://localhost:5181/news'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()

function contrast(rgb1, rgb2) {
  const parse = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
  const lum = (rgb) => {
    const a = rgb.map((v) => {
      v /= 255
      return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
    })
    return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
  }
  const l1 = lum(parse(rgb1))
  const l2 = lum(parse(rgb2))
  return +( (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05) ).toFixed(2)
}
async function colors(el) {
  return el.evaluate((node) => {
    const cs = getComputedStyle(node)
    let bg = cs.backgroundColor
    if (bg === 'rgba(0, 0, 0, 0)') {
      let p = node.parentElement
      while (p && getComputedStyle(p).backgroundColor === 'rgba(0, 0, 0, 0)') p = p.parentElement
      bg = p ? getComputedStyle(p).backgroundColor : 'rgb(255,255,255)'
    }
    return { fg: cs.color, bg, fontSize: cs.fontSize, text: node.innerText?.trim() }
  })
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
async function open(url = '/workflows') {
  await page.goto(BASE + url, { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="workflows-page"]', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
}
async function waitLoaded() {
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 30000 })
  await page.waitForTimeout(300)
}

await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

const results = {}

// 1) 初始慢请求
await page.route('**/admin/api/v1/workflows?*', async (route) => {
  await new Promise((r) => setTimeout(r, 3000))
  await route.continue()
})
await open()
await page.waitForSelector('.el-loading-mask', { timeout: 15000 })
await page.waitForTimeout(150)
const loadingState = await page.evaluate(() => {
  const empty = document.querySelector('.el-table__empty-text')
  const mask = document.querySelector('.el-loading-mask')
  return {
    emptyText: empty?.innerText.trim() || '',
    emptyVisible: !!empty && empty.getBoundingClientRect().width > 0,
    maskVisible: !!mask && getComputedStyle(mask).display !== 'none',
    rowCount: document.querySelectorAll('.el-table__body-wrapper .el-table__row').length,
  }
})
await shot('27-after-initial-loading.png')
await waitLoaded()
await page.unroute('**/admin/api/v1/workflows?*')

// 2) 首屏失败：错误条 + 健康条是否重复
await page.route('**/admin/api/v1/workflows?*', (route) =>
  route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 5000, message: '模拟列表加载失败' }) }))
await open()
await page.waitForTimeout(700)
const errorState = await page.evaluate(() => ({
  alerts: [...document.querySelectorAll('.el-alert')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
  empty: document.querySelector('.el-table__empty-text')?.innerText.trim() || '',
  rows: document.querySelectorAll('.el-table__body-wrapper .el-table__row').length,
}))
await shot('28-after-initial-error.png')
await page.unroute('**/admin/api/v1/workflows?*')

// 3) 筛选空态
await open('/workflows?episode_date=2099-01-01')
await waitLoaded()
const emptyFilter = await page.evaluate(() => ({
  empty: document.querySelector('.el-table__empty-text')?.innerText.trim() || '',
  alertTexts: [...document.querySelectorAll('.el-alert')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
  filters: [...document.querySelectorAll('.filter-bar .el-input__inner')].map((el) => ({ placeholder: el.placeholder, value: el.value })),
  resetButton: !!document.querySelector('.filter-bar button[aria-label="重置"]'),
}))
await shot('29-after-filter-empty.png')

// 4) 页码深链 + 改页长
const requested = []
page.on('request', (r) => { if (r.url().includes('/admin/api/v1/workflows?')) requested.push(r.url()) })
await open('/workflows?page=9&size=20')
await waitLoaded()
await page.locator('.pagination .el-select').click()
await page.waitForTimeout(300)
await page.locator('.el-select-dropdown__item').filter({ hasText: '100条/页' }).last().click()
await page.waitForTimeout(1500)
const urlSoon = await page.evaluate(() => location.search)
await page.waitForTimeout(3000)
const sizeChange = await page.evaluate(() => ({
  urlFinal: location.search,
  pagination: document.querySelector('.pagination')?.innerText.replace(/\s+/g, ' ').trim(),
  alerts: [...document.querySelectorAll('.el-alert')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
  rows: document.querySelectorAll('.el-table__body-wrapper .el-table__row').length,
}))
await shot('30-after-size-change-from-page9.png')
results.sizeChange = { urlSoon, ...sizeChange, requested }

// 5) 普通刷新失败：先真实加载成功，再只让刷新请求失败，验证旧数据保留
await page.unroute('**/admin/api/v1/workflows?*')
await open('/workflows?status=success')
await waitLoaded()
await page.waitForSelector('.el-table__body-wrapper .el-table__row', { timeout: 30000 })
await page.waitForTimeout(300)
await page.route('**/admin/api/v1/workflows?*', (route) =>
  route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 5000, message: '模拟刷新失败' }) }))
await page.locator('.filter-bar button[aria-label="刷新"]').click()
await page.waitForSelector('.list-load-error', { timeout: 30000 })
await page.waitForFunction(() => {
  const el = document.querySelector('.list-load-error')
  return el && el.innerText.includes('下方为上次成功加载的数据')
}, null, { timeout: 30000 })
await page.waitForTimeout(300)
const refreshFail = await page.evaluate(() => ({
  rows: document.querySelectorAll('.el-table__body-wrapper .el-table__row').length,
  alerts: [...document.querySelectorAll('.el-alert')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
}))
await shot('31-after-refresh-error.png')
await page.unroute('**/admin/api/v1/workflows?*')

// 6) 对比度与按钮可读性
await open()
await waitLoaded()
const listColors = {
  allChannel: await colors(page.locator('.top-actions button[aria-label="全频道启动"]')),
  manual: await colors(page.locator('.top-actions button[aria-label="手动触发"]')),
  batchDelete: await colors(page.locator('.top-actions button[aria-label="批量删除"]')),
  successTag: await colors(page.locator('.el-tag--success').first()),
}
for (const [k, v] of Object.entries(listColors)) results[k] = { ...v, contrast: contrast(v.fg, v.bg) }

// 7) 详情：对比度、脚本状态、历史错误、面板宽度
const successId = 'wf-20261121-0008'
await page.goto(BASE + '/workflows/' + successId, { waitUntil: 'domcontentloaded' })
await page.waitForSelector('.workflow-detail', { timeout: 30000 })
await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 15000 })
await page.waitForTimeout(400)
const detailColors = {
  breadcrumb: await colors(page.locator('[data-guide="breadcrumb-parent"]')),
  stepSuccessTitle: await colors(page.locator('.el-step__title.is-success').first()),
  stepSuccessCircle: await colors(page.locator('.el-step__head.is-success .el-step__icon').first()),
  successTag: await colors(page.locator('.info-card .el-tag--success').first()),
  errorCell: await colors(page.locator('.table-card .el-table__body tr').nth(1).locator('td').last()),
}
for (const [k, v] of Object.entries(detailColors)) results[k] = { ...v, contrast: contrast(v.fg, v.bg) }
const history = await page.evaluate(() => {
  const rows = [...document.querySelectorAll('.table-card .el-table__body tr')]
  const row = rows.find((r) => r.innerText.includes('LLM改写'))
  return {
    text: row?.innerText.replace(/\s+/g, ' ').trim(),
    status: row?.querySelector('.el-tag')?.innerText.trim(),
    errorText: row?.querySelectorAll('td')[6]?.innerText.trim(),
    errorTitle: row?.querySelectorAll('td')[6]?.getAttribute('title') || '',
    errorClass: row?.querySelectorAll('td')[6]?.className,
  }
})
results.historyError = history
await page.locator('.el-collapse-item__header').filter({ hasText: 'LLM改写 · 稿件' }).click()
await page.waitForSelector('.script-info .el-tag', { timeout: 30000 })
await page.waitForTimeout(300)
const scriptPanel = await page.evaluate(() => {
  const panel = [...document.querySelectorAll('.el-collapse-item')].find((el) => el.innerText.includes('LLM改写 · 稿件'))
  const tag = panel?.querySelector('.el-descriptions .el-tag')
  return { tagText: tag?.innerText.trim(), tagColor: tag ? getComputedStyle(tag).color : null }
})
results.scriptStatus = scriptPanel
await page.screenshot({ path: path.join(OUT, '32-after-detail-script-panel.png'), fullPage: false })

// 详情 1024 表头几何
await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(500)
const detail1024 = await page.evaluate(() => {
  const table = document.querySelector('.table-card .el-table')
  const wrap = document.querySelector('.table-card .el-table .el-scrollbar__wrap')
  return {
    tableWidth: table?.getBoundingClientRect().width,
    innerScrollWidth: wrap?.scrollWidth,
    clientWidth: wrap?.clientWidth,
    headers: [...document.querySelectorAll('.table-card .el-table__header th')].map((th) => ({ text: th.innerText.trim(), x: Math.round(th.getBoundingClientRect().x), w: Math.round(th.getBoundingClientRect().width), right: Math.round(th.getBoundingClientRect().right) })),
  }
})
results.detail1024 = detail1024
await page.screenshot({ path: path.join(OUT, '33-after-detail-script-panel-1024.png'), fullPage: false })

// 8) 详情首屏失败是否重复提示
await page.unroute('**/admin/api/v1/workflows?*')
await page.route('**/admin/api/v1/workflows/' + successId, (route) =>
  route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 5000, message: '模拟详情加载失败' }) }))
await page.setViewportSize({ width: 1440, height: 900 })
await page.goto(BASE + '/workflows/' + successId, { waitUntil: 'domcontentloaded' })
await page.waitForSelector('.workflow-detail', { timeout: 30000 })
await page.waitForTimeout(900)
const detailError = await page.evaluate(() => ({
  alerts: [...document.querySelectorAll('.el-alert')].map((el) => el.innerText.replace(/\s+/g, ' ').trim()),
  actionCard: document.querySelector('.action-card')?.innerText.trim(),
}))
results.detailError = detailError
await page.screenshot({ path: path.join(OUT, '34-after-detail-error.png'), fullPage: false })

fs.writeFileSync(path.join(OUT, 'audit-states-after.json'), JSON.stringify({ results, loadingState, errorState, emptyFilter, refreshFail }, null, 2))
console.log('LOADING', JSON.stringify(loadingState, null, 2))
console.log('ERROR', JSON.stringify(errorState, null, 2))
console.log('EMPTY', JSON.stringify(emptyFilter, null, 2))
console.log('SIZE', JSON.stringify(sizeChange, null, 2))
console.log('REFRESHFAIL', JSON.stringify(refreshFail, null, 2))
console.log('RESULTS', JSON.stringify(results, null, 2))
await browser.close()
