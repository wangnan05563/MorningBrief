import { test, expect } from '@playwright/test'
import {
  setLoginState,
  statsOverviewResponse,
  statsTrendCompletionResponse,
  statsTrendResponse,
} from './helpers/mock'
import { statsMetricMeta } from './helpers/statsMeta'

/**
 * 数据统计页 UI 评审回归（D38 ~ D41）
 *
 * 补齐既有 stats.spec.js 未覆盖的界面契约：
 * - 5 张指标卡等宽铺满、等高，长口径脚注不撑高单卡
 * - 日期选择器与两个趋势分组有无障碍名称
 * - 改日期只遮卡片区，趋势图不被整页 loading 盖住
 * - 二次加载失败保留旧值时必须标注「已过期」
 * - 快速连点日期/趋势指标时，只采用最后一次响应
 * - 1024 视口下卡片行尾不留豁口、无横向滚动
 */

test.describe('数据统计页 UI 评审回归', () => {
  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.route('**/admin/api/v1/stats/overview*', async (route) => {
      await route.fulfill({ json: statsOverviewResponse })
    })
    await page.route('**/admin/api/v1/stats/trend*', async (route) => {
      await route.fulfill({ json: statsTrendResponse })
    })
  })

  test('五张指标卡等宽铺满、等高，口径脚注在卡片行下方', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await page.goto('/stats')
    await expect(page.locator('.metric-grid .el-card')).toHaveCount(5, { timeout: 30000 })
    await expect(page.locator('.trend-plot canvas')).toBeVisible({ timeout: 30000 })

    const layout = await page.evaluate(() => {
      const grid = document.querySelector('.metric-grid')
      const pageRoot = document.querySelector('.stats-page')
      const cards = [...document.querySelectorAll('.metric-grid .el-card')]
      const rect = (el) => {
        const r = el.getBoundingClientRect()
        return { x: r.x, y: r.y, w: r.width, h: r.height, right: r.right, bottom: r.bottom }
      }
      const widths = cards.map((c) => Math.round(c.getBoundingClientRect().width * 10) / 10)
      const heights = cards.map((c) => Math.round(c.getBoundingClientRect().height * 10) / 10)
      return {
        cardCount: cards.length,
        grid: rect(grid),
        page: rect(pageRoot),
        widths,
        heights,
        inCardNotes: document.querySelectorAll('.metric-grid .metric-note').length,
        footnote: document.querySelector('.metric-notes .metric-note')?.textContent || '',
        bodyScrollWidth: document.body.scrollWidth,
        viewportWidth: window.innerWidth,
      }
    })

    expect(layout.cardCount).toBe(5)
    // 等宽：5 张卡片最多 1px 的抗锯齿差
    expect(Math.max(...layout.widths) - Math.min(...layout.widths)).toBeLessThanOrEqual(1)
    // 等高：不再被「推算广告曝光」的长脚注撑高
    expect(Math.max(...layout.heights) - Math.min(...layout.heights)).toBeLessThanOrEqual(1)
    // 铺满内容区：右侧只留页面 24px padding，不再空出 1/6
    expect(layout.page.right - layout.grid.right).toBeGreaterThanOrEqual(20)
    expect(layout.page.right - layout.grid.right).toBeLessThanOrEqual(28)
    // 脚注已移出卡片，全文仍随页面展示（截图转发不丢口径）
    expect(layout.inCardNotes).toBe(0)
    expect(layout.footnote).toContain('按每期 3 段推算')
    expect(layout.footnote).toContain('不能用来算点击率/完播率')
    expect(layout.bodyScrollWidth).toBeLessThanOrEqual(layout.viewportWidth)
  })

  test('日期选择器与趋势分组有无障碍名称', async ({ page }) => {
    await page.goto('/stats')
    await expect(page.locator('.metric-grid .el-card')).toHaveCount(5, { timeout: 30000 })

    await expect(page.locator('.top-bar .el-date-editor input')).toHaveAttribute(
      'aria-label',
      '选择统计日期',
    )
    const metricGroup = page.locator('.trend-controls .el-radio-group').first()
    const rangeGroup = page.locator('.trend-controls .el-radio-group').nth(1)
    await expect(metricGroup).toHaveAttribute('aria-label', '趋势指标')
    await expect(rangeGroup).toHaveAttribute('aria-label', '趋势区间')
    await expect(metricGroup).not.toHaveAttribute('aria-label', 'radio-group')
    await expect(rangeGroup).not.toHaveAttribute('aria-label', 'radio-group')
  })

  test('改日期只遮住卡片区，趋势图保持可见', async ({ page }) => {
    let hold = false
    let release = null
    let overviewCalls = 0
    await page.route('**/admin/api/v1/stats/overview*', async (route) => {
      overviewCalls++
      if (hold) {
        await new Promise((resolve) => {
          release = resolve
        })
      }
      await route.fulfill({ json: statsOverviewResponse })
    })

    await page.goto('/stats')
    await expect(page.locator('.metric-grid .el-card')).toHaveCount(5, { timeout: 30000 })
    await expect(page.locator('.trend-plot canvas')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.stats-page > .el-loading-mask')).toHaveCount(0)

    const callsBefore = overviewCalls
    hold = true
    const dateInput = page.locator('.top-bar .el-date-editor input')
    await dateInput.fill('2026-07-05')
    await page.keyboard.press('Enter')
    await expect.poll(() => overviewCalls).toBe(callsBefore + 1)

    // 等待遮罩出现；趋势图在请求挂起期间仍应可读
    await expect(page.locator('.metric-grid .el-loading-mask')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.trend-card .el-loading-mask')).toHaveCount(0)
    await expect(page.locator('.trend-plot canvas')).toBeVisible()

    release()
    hold = false
    await expect(page.locator('.metric-grid .el-loading-mask')).toHaveCount(0, {
      timeout: 30000,
    })
    await expect(page.locator('.trend-plot canvas')).toBeVisible()
  })

  test('二次加载失败保留旧值时明确标注已过期，重试可恢复', async ({ page }) => {
    let fail = false
    await page.route('**/admin/api/v1/stats/overview*', async (route) => {
      if (fail) {
        await route.fulfill({
          status: 500,
          json: { code: 500, message: '模拟概览接口失败', data: null },
        })
        return
      }
      await route.fulfill({ json: statsOverviewResponse })
    })

    await page.goto('/stats')
    await expect(page.locator('.metric-value').filter({ hasText: '12,345' })).toBeVisible({
      timeout: 30000,
    })

    fail = true
    const dateInput = page.locator('.top-bar .el-date-editor input')
    await dateInput.fill('2026-07-05')
    await page.keyboard.press('Enter')

    await expect(page.locator('.list-load-error')).toBeVisible({ timeout: 30000 })
    // 页内错误用后端中文 message，不把 Axios 的英文 HTTP 异常甩给运维
    await expect(page.locator('.list-load-error')).toContainText('模拟概览接口失败')
    await expect(page.locator('.list-load-error')).not.toContainText(
      'Request failed with status code',
    )
    await expect(page.locator('.list-load-error')).toContainText('下方为上次成功加载的数据')
    // 旧值不消失，但已经有明确过期标注，不会被当成新日期的结果
    await expect(page.locator('.metric-value').filter({ hasText: '12,345' })).toBeVisible()

    fail = false
    await page.locator('.list-load-error').getByRole('button', { name: '重试' }).click()
    await expect(page.locator('.list-load-error')).toHaveCount(0, { timeout: 30000 })
    await expect(page.locator('.metric-value').filter({ hasText: '12,345' })).toBeVisible()
  })

  test('快速连续改日期只采用最后一次响应', async ({ page }) => {
    let overviewCalls = 0
    await page.route('**/admin/api/v1/stats/overview*', async (route) => {
      overviewCalls++
      const date = new URL(route.request().url()).searchParams.get('date')
      await new Promise((resolve) => setTimeout(resolve, date === '2026-07-05' ? 320 : 60))
      await route.fulfill({
        json: {
          ...statsOverviewResponse,
          data: {
            ...statsOverviewResponse.data,
            dau:
              date === '2026-07-05' ? 111 : date === '2026-07-06' ? 222 : 12345,
          },
        },
      })
    })

    await page.goto('/stats')
    await expect(page.locator('.metric-grid .el-card')).toHaveCount(5, { timeout: 30000 })
    await expect(page.locator('.metric-value').filter({ hasText: '12,345' })).toBeVisible()

    const dateInput = page.locator('.top-bar .el-date-editor input')
    const callsBefore = overviewCalls
    await dateInput.fill('2026-07-05')
    await page.keyboard.press('Enter')
    await expect.poll(() => overviewCalls).toBe(callsBefore + 1)
    await dateInput.fill('2026-07-06')
    await page.keyboard.press('Enter')
    await expect.poll(() => overviewCalls).toBe(callsBefore + 2)

    // 07-05 的响应晚到，但页面必须停在 07-06 的 222
    await expect(page.locator('.metric-value').first()).toHaveText('222', { timeout: 30000 })
    await expect(page.locator('.metric-value').filter({ hasText: '111' })).toHaveCount(0)
  })

  test('快速连续切趋势指标只采用最后一次响应', async ({ page }) => {
    let trendCalls = 0
    await page.route('**/admin/api/v1/stats/trend*', async (route) => {
      trendCalls++
      const metric = new URL(route.request().url()).searchParams.get('metric')
      await new Promise((resolve) => setTimeout(resolve, metric === 'completion_rate' ? 320 : 60))
      await route.fulfill({
        json:
          metric === 'completion_rate'
            ? statsTrendCompletionResponse
            : {
                ...statsTrendResponse,
                data: {
                  dates: ['2026-07-01', '2026-07-02', '2026-07-03'],
                  values: [100, 200, 300],
                  metric: 'play_count',
                  meta: { play_count: statsMetricMeta.play_count },
                },
              },
      })
    })

    await page.goto('/stats')
    await expect(page.locator('.trend-plot canvas')).toBeVisible({ timeout: 30000 })

    const callsBefore = trendCalls
    await page.locator('.el-radio-button').filter({ hasText: '完播率' }).click()
    await expect.poll(() => trendCalls).toBe(callsBefore + 1)
    await page.locator('.el-radio-button').filter({ hasText: '播放量' }).click()
    await expect.poll(() => trendCalls).toBe(callsBefore + 2)

    // 完播率的旧响应晚到，但纵轴必须仍是最后选择的播放量
    await expect(page.locator('.trend-summary__axis')).toHaveText('纵轴 播放量(次)', {
      timeout: 30000,
    })
    await expect(page.locator('.trend-summary__peak')).toHaveText('峰值 300 次（2026-07-03）', {
      timeout: 30000,
    })
  })

  test('1024 视口卡片行尾无豁口且无横向滚动', async ({ page }) => {
    await page.setViewportSize({ width: 1024, height: 900 })
    await page.goto('/stats')
    await expect(page.locator('.metric-grid .el-card')).toHaveCount(5, { timeout: 30000 })

    const layout = await page.evaluate(() => {
      const grid = document.querySelector('.metric-grid')
      const cards = [...document.querySelectorAll('.metric-grid .el-card')]
      const rect = (el) => {
        const r = el.getBoundingClientRect()
        return { x: r.x, w: r.width, right: r.right, y: r.y, h: r.height }
      }
      return {
        grid: rect(grid),
        cards: cards.map(rect),
        bodyScrollWidth: document.body.scrollWidth,
        viewportWidth: window.innerWidth,
      }
    })

    expect(layout.bodyScrollWidth).toBeLessThanOrEqual(layout.viewportWidth)
    // 3 列时前 3 张铺满首行，第 4 张起第二行、第 5 张跨 2 列补满行尾
    expect(Math.abs(layout.cards[3].x - layout.grid.x)).toBeLessThanOrEqual(1)
    expect(Math.abs(layout.cards[4].right - layout.grid.right)).toBeLessThanOrEqual(1)
    expect(layout.cards[4].w).toBeGreaterThan(layout.cards[3].w * 1.8)
  })
})
