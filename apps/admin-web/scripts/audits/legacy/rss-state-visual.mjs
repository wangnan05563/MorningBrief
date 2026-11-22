import { chromium } from '@playwright/test'

const rssHealthResponse = {
  code: 0,
  message: 'success',
  data: {
    total: 3,
    ok: 1,
    fail: 1,
    unknown: 1,
    checked_at: '2026-07-21T05:00:00+00:00',
    started_at: '2026-07-18T09:30:00',
    pid: 4321,
    meta: {
      latency_ms: { label: '响应延迟', unit: 'ms' },
      consecutive_failures: { label: '连续失败', unit: '次' },
    },
    sources: [
      {
        name: '人民网-国内',
        url: 'http://www.people.com.cn/rss/politics.xml',
        category_hint: '时政',
        status: 'ok',
        latency_ms: 320,
        consecutive_failures: 0,
        last_check: '2026-07-21T05:00:00+00:00',
        last_error: null,
      },
      {
        name: 'rsshub 失效源',
        url: 'https://rsshub.app/failed',
        category_hint: '科技',
        status: 'fail',
        latency_ms: 8000,
        consecutive_failures: 3,
        last_check: '2026-07-21T05:00:00+00:00',
        last_error: 'ConnectError: DNS resolution failed',
        suggestion: 'rsshub.app 公共实例在大陆被 DNS 污染，建议改用原生 RSS 或自建 RSSHub',
      },
      {
        name: '未巡检源',
        url: 'http://example.com/rss',
        category_hint: '科技',
        status: 'unknown',
        latency_ms: 0,
        consecutive_failures: 0,
        last_check: null,
        last_error: null,
      },
    ],
  },
}

const OUT = 'D:/code/otherProjects/MorningBrief/docs/reviews/assets/20261121-rss-health'
const browser = await chromium.launch({ channel: 'chrome', headless: true })

async function newPage() {
  const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
  await page.addInitScript(() => {
    localStorage.setItem('admin_username', 'admin')
    localStorage.setItem('admin_role', 'admin')
  })
  return page
}

{
  const page = await newPage()
  await page.route('**/admin/api/v1/**', async (route) => {
    if (!route.request().url().includes('/stats/rss-health')) {
      return route.fulfill({ json: { code: 0, message: 'success', data: {} } })
    }
    await new Promise((r) => setTimeout(r, 10000))
    await route.fulfill({ json: rssHealthResponse })
  })
  await page.goto('http://localhost:5181/news/stats/rss-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.rss-health-page').waitFor({ timeout: 30000 })
  await page.locator('.summary-value').first().waitFor({ timeout: 5000 })
  await page.locator('#app-splash').waitFor({ state: 'detached', timeout: 15000 }).catch(() => {})
  const placeholder = await page.evaluate(() => ({
    values: [...document.querySelectorAll('.summary-value')].map((el) => el.textContent.trim()),
    status: document.querySelector('.last-check')?.textContent?.trim(),
    summaryBusy: document.querySelector('.summary-row')?.getAttribute('aria-busy'),
  }))
  console.log('PLACEHOLDER', placeholder)
  await page.screenshot({ path: `${OUT}/rss-health-initial-loading.png`, fullPage: false })
  await page.close()
}

{
  const page = await newPage()
  await page.route('**/admin/api/v1/**', async (route) => {
    if (!route.request().url().includes('/stats/rss-health')) {
      return route.fulfill({ json: { code: 0, message: 'success', data: {} } })
    }
    if (route.request().url().includes('refresh=true')) {
      await new Promise((r) => setTimeout(r, 2600))
    }
    await route.fulfill({ json: rssHealthResponse })
  })
  await page.goto('http://localhost:5181/news/stats/rss-health', { waitUntil: 'domcontentloaded', timeout: 60000 })
  await page.locator('.el-table__body .el-table__row').first().waitFor({ timeout: 30000 })
  await page.locator('#app-splash').waitFor({ state: 'detached', timeout: 15000 }).catch(() => {})
  await page.getByRole('button', { name: '立即巡检' }).click()
  await page.waitForTimeout(350)
  const state = await page.evaluate(() => ({
    status: document.querySelector('[data-guide="rss-refresh-status"]')?.textContent?.replace(/\s+/g, ' ').trim(),
    buttonDisabled: document.querySelector('.actions .el-button')?.disabled,
    tableBusy: document.querySelector('.el-table')?.getAttribute('aria-busy'),
    rows: document.querySelectorAll('.el-table__body .el-table__row').length,
  }))
  console.log('REFRESHING', state)
  await page.screenshot({ path: `${OUT}/rss-health-refreshing.png`, fullPage: false })
  await page.close()
}

await browser.close()
