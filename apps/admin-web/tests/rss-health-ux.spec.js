import { test, expect } from '@playwright/test'
import { setLoginState, rssHealthResponse } from './helpers/mock'

/**
 * RSS 源状态页 UI 评审回归（2026-11-21）
 *
 * 真实页面审计发现：130 个源一次性铺满 5,900px、无分页；9 列总宽约 1,490px，
 * 1,130px 表格把 URL/错误/修复建议裁掉；首屏先显示 0；刷新无进度提示。
 * 这里逐条钉住修复后的契约。
 */

const sourceRow = (page) => page.locator('.el-table__body .el-table__row')

function makeLargeResponse() {
  const sources = Array.from({ length: 130 }, (_, i) => {
    const n = i + 1
    const status = n <= 50 ? 'fail' : n <= 80 ? 'unknown' : 'ok'
    return {
      name: `源-${String(n).padStart(3, '0')}`,
      url: `https://example.com/rss/${n}`,
      category_hint: ['时政', '科技', '综合'][n % 3],
      status,
      latency_ms: status === 'fail' ? 8000 : status === 'unknown' ? 0 : 320,
      consecutive_failures: status === 'fail' ? 1 : 0,
      last_check: status === 'unknown' ? null : '2026-07-21T05:00:00+00:00',
      last_error: status === 'fail' ? `HTTP 403 | Content-Type: text/html | Body: 源-${n}` : null,
      suggestion: status === 'fail' ? '建议改用原生 RSS 或自建 RSSHub' : null,
    }
  })
  return {
    code: 0,
    message: 'success',
    data: {
      total: 130,
      ok: 50,
      fail: 50,
      unknown: 30,
      checked_at: '2026-07-21T05:00:00+00:00',
      started_at: '2026-07-18T09:30:00',
      pid: 4321,
      meta: rssHealthResponse.data.meta,
      sources,
    },
  }
}

test.describe('RSS 源状态 UI 评审回归', () => {
  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
  })

  test('默认失败源优先，且统计区间筛选有可访问名称', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', (route) =>
      route.fulfill({ json: rssHealthResponse }),
    )
    await page.goto('/stats/rss-health')

    const rows = sourceRow(page)
    await expect(rows.first()).toBeVisible({ timeout: 30000 })
    await expect(rows.first()).toContainText('rsshub 失效源')
    await expect(page.locator('.filter-bar .el-radio-group')).toHaveAttribute(
      'aria-label',
      'RSS 源状态筛选',
    )
    await expect(page.locator('.last-check')).toContainText('最近巡检：')
  })

  test('130 个源分页为每页 20 条，表格没有横向溢出', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', (route) =>
      route.fulfill({ json: makeLargeResponse() }),
    )
    await page.goto('/stats/rss-health')
    await expect(sourceRow(page).first()).toBeVisible({ timeout: 30000 })
    await expect(sourceRow(page)).toHaveCount(20)
    await expect(page.locator('.el-pagination')).toBeVisible()
    await expect(page.getByText('共 130 条')).toBeVisible()

    const layout = await page.evaluate(() => {
      const table = document.querySelector('.el-table')
      const body = document.querySelector('.el-table__body-wrapper')
      const headers = [...document.querySelectorAll('.el-table__header th')]
      const pageRoot = document.querySelector('.rss-health-page')
      return {
        tableRight: Math.round(table.getBoundingClientRect().right),
        lastHeaderRight: Math.round(headers.at(-1).getBoundingClientRect().right),
        bodyScrollWidth: body.scrollWidth,
        bodyClientWidth: body.clientWidth,
        pageScrollWidth: document.documentElement.scrollWidth,
        pageHeight: Math.round(pageRoot.getBoundingClientRect().height),
        viewportWidth: window.innerWidth,
      }
    })
    expect(layout.bodyScrollWidth).toBeLessThanOrEqual(layout.bodyClientWidth + 1)
    expect(layout.lastHeaderRight).toBeLessThanOrEqual(layout.tableRight + 1)
    expect(layout.pageScrollWidth).toBe(layout.viewportWidth)
    expect(layout.pageHeight).toBeLessThan(2200)

    await page.locator('.el-pager li').filter({ hasText: '2' }).click()
    await expect(sourceRow(page).first()).toContainText('源-021')

    await page.setViewportSize({ width: 1024, height: 900 })
    await page.waitForTimeout(300)
    const narrow = await page.evaluate(() => {
      const table = document.querySelector('.el-table')
      const body = document.querySelector('.el-table__body-wrapper')
      const headers = [...document.querySelectorAll('.el-table__header th')]
      return {
        tableRight: Math.round(table.getBoundingClientRect().right),
        lastHeaderRight: Math.round(headers.at(-1).getBoundingClientRect().right),
        bodyScrollWidth: body.scrollWidth,
        bodyClientWidth: body.clientWidth,
        pageScrollWidth: document.documentElement.scrollWidth,
        viewportWidth: window.innerWidth,
      }
    })
    expect(narrow.bodyScrollWidth).toBeLessThanOrEqual(narrow.bodyClientWidth + 1)
    expect(narrow.lastHeaderRight).toBeLessThanOrEqual(narrow.tableRight + 1)
    expect(narrow.pageScrollWidth).toBe(narrow.viewportWidth)
  })

  test('首屏汇总先显示占位符，不把未加载数据说成 0', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 1800))
      await route.fulfill({ json: rssHealthResponse })
    })
    await page.goto('/stats/rss-health')
    await expect(page.locator('.summary-value').first()).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.summary-value').first()).toHaveText('—')
    await expect(page.getByText('正在读取最近巡检状态…')).toBeVisible()
    // 首屏未取到数据时，筛选按钮的 0 和表格空态同样不能冒充真实结果
    await expect(page.locator('.filter-bar')).toHaveCount(0)
    await expect(page.getByText('暂无 RSS 源')).toHaveCount(0)

    await expect(page.locator('.summary-value').first()).toHaveText('3', { timeout: 10000 })
    await expect(page.getByText('正在读取最近巡检状态…')).toHaveCount(0)
    await expect(page.locator('.filter-bar')).toBeVisible()
  })

  test('诊断弹窗展示完整 URL、错误与修复建议', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', (route) =>
      route.fulfill({ json: rssHealthResponse }),
    )
    await page.goto('/stats/rss-health')
    const failed = sourceRow(page).filter({ hasText: 'rsshub 失效源' })
    await expect(failed).toBeVisible({ timeout: 30000 })
    await failed.getByRole('button', { name: /诊断详情/ }).click()

    const dialog = page.locator('.el-dialog').filter({ hasText: '诊断详情：rsshub 失效源' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('link')).toHaveAttribute('href', 'https://rsshub.app/failed')
    await expect(dialog.getByText('ConnectError: DNS resolution failed')).toBeVisible()
    await expect(dialog.getByText('rsshub.app 公共实例在大陆被 DNS 污染，建议改用原生 RSS 或自建 RSSHub')).toBeVisible()

    // 2026-11-21 真实页面复核发现 :global(.rss-detail-dialog) 把弹窗自身变成 grid，
    // 标题挤成竖排、正文错位；这里钉住弹窗布局，防止再次回归。
    const dlgLayout = await dialog.evaluate((el) => {
      const title = el.querySelector('.el-dialog__title').getBoundingClientRect()
      const row = el.querySelector('.detail-row')
      const tag = el.querySelector('.el-tag').getBoundingClientRect()
      return {
        titleWidth: Math.round(title.width),
        titleHeight: Math.round(title.height),
        rowDisplay: getComputedStyle(row).display,
        rowColumns: getComputedStyle(row).gridTemplateColumns,
        tagWidth: Math.round(tag.width),
      }
    })
    expect(dlgLayout.titleWidth).toBeGreaterThan(80)
    expect(dlgLayout.titleHeight).toBeLessThan(40)
    expect(dlgLayout.rowDisplay).toBe('grid')
    expect(dlgLayout.rowColumns).toContain('74px')
    expect(dlgLayout.tagWidth).toBeLessThan(100)

    await dialog.getByRole('button', { name: '关闭', exact: true }).click()
    await expect(dialog).toBeHidden()
  })

  test('后端未给修复建议时，失败源展示可执行的兜底建议', async ({ page }) => {
    const withoutSuggestion = structuredClone(rssHealthResponse)
    delete withoutSuggestion.data.sources.find((s) => s.status === 'fail').suggestion
    await page.route('**/admin/api/v1/stats/rss-health*', (route) =>
      route.fulfill({ json: withoutSuggestion }),
    )
    await page.goto('/stats/rss-health')
    const failed = sourceRow(page).filter({ hasText: 'rsshub 失效源' })
    await expect(failed).toBeVisible({ timeout: 30000 })
    await failed.getByRole('button', { name: /诊断详情/ }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '诊断详情：rsshub 失效源' })
    await expect(dialog.getByText('建议先核对源站是否仍提供 RSS')).toBeVisible()
    await expect(dialog.getByText('暂无修复建议')).toHaveCount(0)
  })

  test('立即巡检显示进度、禁用按钮，并保留旧表数据', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', async (route) => {
      if (route.request().url().includes('refresh=true')) {
        await new Promise((resolve) => setTimeout(resolve, 1200))
      }
      await route.fulfill({ json: rssHealthResponse })
    })
    await page.goto('/stats/rss-health')
    await expect(sourceRow(page).first()).toBeVisible({ timeout: 30000 })
    await expect(sourceRow(page)).toHaveCount(3)

    const button = page.getByRole('button', { name: '立即巡检' })
    await button.click()
    await expect(page.locator('[data-guide="rss-refresh-status"]')).toBeVisible()
    await expect(page.locator('[data-guide="rss-refresh-status"]')).toContainText('正在巡检 3 个源')
    await expect(button).toBeDisabled()
    await expect(page.locator('.el-table')).toHaveAttribute('aria-busy', 'true')
    await expect(sourceRow(page)).toHaveCount(3)

    await expect(page.locator('[data-guide="rss-refresh-status"]')).toBeHidden({ timeout: 5000 })
    await expect(button).toBeEnabled()
  })

  test('巡检失败保留旧数据并展示后端中文错误，可重试恢复', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/rss-health*', (route) => {
      if (route.request().url().includes('refresh=true')) {
        return route.fulfill({
          status: 500,
          contentType: 'application/json',
          body: JSON.stringify({ code: 500, message: '巡检服务暂时不可用' }),
        })
      }
      return route.fulfill({ json: rssHealthResponse })
    })
    await page.goto('/stats/rss-health')
    await expect(sourceRow(page).first()).toBeVisible({ timeout: 30000 })

    await page.getByRole('button', { name: '立即巡检' }).click()
    const alert = page.locator('.list-load-error')
    await expect(alert).toContainText('巡检服务暂时不可用')
    await expect(alert).toContainText('上次成功加载的数据')
    await expect(sourceRow(page)).toHaveCount(3)

    await alert.getByRole('button', { name: '重试' }).click()
    await expect(alert).toBeHidden({ timeout: 5000 })
    await expect(sourceRow(page)).toHaveCount(3)
  })
})
