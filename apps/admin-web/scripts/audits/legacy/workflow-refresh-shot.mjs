import { chromium } from 'playwright'
import path from 'node:path'
import fs from 'node:fs'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-workflows'
const BASE = 'http://localhost:5181/news'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()

await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

// 全成功列表不会启动轮询，确保第二次请求就是用户点击「刷新」发出的那一次
await page.goto(BASE + '/workflows?status=success', { waitUntil: 'domcontentloaded' })
await page.waitForSelector('.workflow-list')
await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 30000 })
await page.waitForSelector('.el-table__body-wrapper .el-table__row', { timeout: 30000 })
await page.waitForTimeout(300)
const beforeRows = await page.locator('.el-table__body-wrapper .el-table__row').count()

await page.route('**/admin/api/v1/workflows?*', async (route) => {
  await route.fulfill({
    status: 500,
    contentType: 'application/json',
    body: JSON.stringify({ code: 5000, message: '模拟刷新失败' }),
  })
})
await page.locator('.filter-bar button[aria-label="刷新"]').click()
await page.waitForSelector('.list-load-error', { timeout: 30000 })
await page.waitForFunction(() => {
  const el = document.querySelector('.list-load-error')
  return el && el.innerText.includes('下方为上次成功加载的数据')
}, null, { timeout: 30000 })
await page.waitForTimeout(400)
const afterRows = await page.locator('.el-table__body-wrapper .el-table__row').count()
const alerts = await page.locator('.el-alert').evaluateAll((els) => els.map((el) => el.innerText.replace(/\s+/g, ' ').trim()))

await page.keyboard.press('Escape')
await page.evaluate(() => { if (document.activeElement instanceof HTMLElement) document.activeElement.blur() })
await page.mouse.move(24, 840)
await page.waitForTimeout(500)
await page.screenshot({ path: path.join(OUT, '31-after-refresh-error.png') })
fs.writeFileSync(path.join(OUT, 'refresh-error-after.json'), JSON.stringify({ beforeRows, afterRows, alerts }, null, 2))
console.log(JSON.stringify({ beforeRows, afterRows, alerts }, null, 2))
await browser.close()
