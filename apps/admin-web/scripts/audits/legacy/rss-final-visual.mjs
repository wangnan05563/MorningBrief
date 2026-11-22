import { chromium } from '@playwright/test'
import { readFileSync } from 'node:fs'

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health'
const snapshot = JSON.parse(readFileSync('D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health/rss-health-final.json', 'utf8'))
const browser = await chromium.launch({ channel: 'chrome', headless: true })

async function openPage(width, height) {
  const page = await browser.newPage({ viewport: { width, height } })
  await page.addInitScript(() => {
    localStorage.setItem('admin_username', 'admin')
    localStorage.setItem('admin_role', 'admin')
  })
  await page.route('**/admin/api/v1/**', (route) => {
    if (route.request().url().includes('/stats/rss-health')) return route.fulfill({ json: snapshot })
    return route.fulfill({ json: { code: 0, message: 'success', data: {} } })
  })
  await page.goto('http://localhost:5181/news/stats/rss-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.el-table__body .el-table__row').first().waitFor({ timeout: 30000 })
  await page.locator('#app-splash').waitFor({ state: 'detached', timeout: 15000 }).catch(() => {})
  return page
}

function measure(page) {
  return page.evaluate(() => {
    const r = (sel) => {
      const el = document.querySelector(sel)
      if (!el) return null
      const x = el.getBoundingClientRect()
      return { x: Math.round(x.x), y: Math.round(x.y), w: Math.round(x.width), h: Math.round(x.height), right: Math.round(x.right) }
    }
    const body = document.querySelector('.el-table__body-wrapper')
    return {
      summary: [...document.querySelectorAll('.summary-value')].map((el) => el.textContent.trim()),
      lastCheck: document.querySelector('.last-check')?.textContent?.trim(),
      rows: document.querySelectorAll('.el-table__body .el-table__row').length,
      page: r('.rss-health-page'),
      table: r('.el-table'),
      body: { ...r('.el-table__body-wrapper'), scrollW: body.scrollWidth, clientW: body.clientWidth, overflowX: getComputedStyle(body).overflowX },
      columns: [...document.querySelectorAll('.el-table__header th')].map((el) => ({
        label: el.textContent.replace(/\s+/g, ' ').trim(),
        w: Math.round(el.getBoundingClientRect().width),
      })),
      pager: !!document.querySelector('.el-pagination'),
      pagerText: document.querySelector('.el-pagination')?.textContent?.replace(/\s+/g, ' ').trim(),
    }
  })
}

{
  const page = await openPage(1440, 1000)
  const m = await measure(page)
  console.log('WIDE', JSON.stringify(m, null, 2))
  await page.screenshot({ path: `${OUT}/rss-health-1440-final.png`, fullPage: false })
  await page.screenshot({ path: `${OUT}/rss-health-1440-final-full.png`, fullPage: true })
  await page.locator('.el-table__body .el-table__row').first().getByRole('button', { name: /诊断详情/ }).click()
  await page.waitForTimeout(300)
  await page.screenshot({ path: `${OUT}/rss-health-detail-dialog.png`, fullPage: false })
  await page.close()
}

{
  const page = await openPage(1024, 900)
  const m = await measure(page)
  console.log('NARROW', JSON.stringify(m, null, 2))
  await page.screenshot({ path: `${OUT}/rss-health-1024-final.png`, fullPage: false })
  await page.evaluate(() => { const el = document.querySelector('.main-content'); el.scrollTop = el.scrollHeight })
  await page.waitForTimeout(300)
  await page.screenshot({ path: `${OUT}/rss-health-pagination.png`, fullPage: false })
  await page.close()
}

await browser.close()
