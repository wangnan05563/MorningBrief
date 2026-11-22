import { test, expect } from '@playwright/test'
import { setLoginState, channelHealthResponse } from './helpers/mock'

/**
 * 频道健康度 UI 评审回归（2026-11-21）
 *
 * 覆盖本轮修复：
 * - 3 个频道时卡片铺满整行，不再固定四列留 1/4 空白
 * - 严重频道排最前，同状态按区间入库量降序
 * - 长频道名不再固定 140px 截断
 * - 首屏加载显示「—」而非一排假 0
 * - 切换区间保留旧卡片，页面高度不塌缩
 * - 刷新失败保留旧数据，并展示后端中文错误、可重试
 * - 统计区间单选组/折线/口径提示具备可读的 aria 语义
 */

test.describe('频道健康度 UI 评审回归', () => {
  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      await route.fulfill({ json: channelHealthResponse })
    })
  })

  test('严重频道优先，3 张卡片铺满整行', async ({ page }) => {
    await page.goto('/stats/channel-health')

    const cards = page.locator('.channel-card')
    await expect(cards).toHaveCount(3, { timeout: 30000 })
    // 夹具顺序为 healthy/warning/critical；页面应把 critical 的「主机游戏」提到首位
    await expect(cards.first()).toContainText('主机游戏')
    await expect(cards.first()).toContainText('严重')

    const rowBox = await page.locator('[data-guide="channel-health-cards"]').boundingBox()
    const lastCardBox = await cards.last().boundingBox()
    expect(rowBox).not.toBeNull()
    expect(lastCardBox).not.toBeNull()
    // 固定 lg=6 时第 3 张卡右缘只会到 3/4 处；铺满后应贴近行右缘（gutter 8px）
    expect(lastCardBox.x + lastCardBox.width).toBeGreaterThanOrEqual(rowBox.x + rowBox.width - 10)
  })

  test('长频道名用可用宽度，不再固定 140px 截断', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      const data = JSON.parse(JSON.stringify(channelHealthResponse))
      data.data.channels[0].name = '有声读物·豆瓣书评(自动生成)'
      await route.fulfill({ json: data })
    })
    await page.goto('/stats/channel-health')

    const name = page.locator('.channel-card').filter({ hasText: '有声读物' }).locator('.name-text')
    await expect(name).toBeVisible({ timeout: 30000 })
    await expect(name).toHaveAttribute('title', '有声读物·豆瓣书评(自动生成)')
    const box = await name.evaluate((el) => ({
      width: el.getBoundingClientRect().width,
      clientWidth: el.clientWidth,
      scrollWidth: el.scrollWidth,
    }))
    expect(box.width).toBeGreaterThan(140)
    // 3 卡铺满时该名称应能完整显示，不应再出现省略号裁切
    expect(box.scrollWidth).toBeLessThanOrEqual(box.clientWidth + 1)
  })

  test('首屏加载显示占位符而非一排假 0', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 700))
      await route.fulfill({ json: channelHealthResponse })
    })
    await page.goto('/stats/channel-health')

    await expect(page.getByText('正在加载频道健康度…')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.summary-value')).toHaveText(['—', '—', '—', '—'])
    await expect(page.locator('.el-empty')).toHaveCount(0)

    await expect(page.locator('.channel-card')).toHaveCount(3, { timeout: 30000 })
    await expect(page.locator('.summary-value')).toHaveText(['1', '1', '1', '3'])
  })

  test('切换区间保留旧卡片，页面高度不塌缩', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      const range = new URL(route.request().url()).searchParams.get('range_days')
      if (range === '14') await new Promise((resolve) => setTimeout(resolve, 700))
      await route.fulfill({ json: channelHealthResponse })
    })
    await page.goto('/stats/channel-health')

    const cards = page.locator('.channel-card')
    await expect(cards).toHaveCount(3, { timeout: 30000 })
    const before = await page.locator('.channel-grid').boundingBox()

    await page.getByText('近 14 天', { exact: true }).click()
    await expect(page.getByText('更新中…')).toBeVisible()
    await expect(page.locator('.channel-grid')).toHaveAttribute('aria-busy', 'true')
    await expect(cards).toHaveCount(3)
    await expect(page.locator('.channel-grid .el-loading-mask')).toHaveCount(0)

    const during = await page.locator('.channel-grid').boundingBox()
    expect(before).not.toBeNull()
    expect(during).not.toBeNull()
    // 修复前 v-if="!loading && channels.length" 会把 14 张/3 张卡整块撤掉，只剩 200px
    expect(during.height).toBeGreaterThan(300)

    await expect(page.getByText('更新中…')).toBeHidden({ timeout: 30000 })
    await expect(page.locator('.channel-grid')).toHaveAttribute('aria-busy', 'false')
  })

  test('刷新失败保留旧数据，展示后端中文错误并可重试', async ({ page }) => {
    let failNext14 = true
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      const range = new URL(route.request().url()).searchParams.get('range_days')
      if (range === '14' && failNext14) {
        failNext14 = false
        await route.fulfill({
          status: 500,
          json: { code: 500, message: '频道健康度聚合失败，请稍后重试' },
        })
        return
      }
      await route.fulfill({ json: channelHealthResponse })
    })
    await page.goto('/stats/channel-health')
    await expect(page.locator('.channel-card')).toHaveCount(3, { timeout: 30000 })

    await page.getByText('近 14 天', { exact: true }).click()
    const error = page.locator('.list-load-error')
    await expect(error).toContainText('频道健康度聚合失败，请稍后重试')
    await expect(error).toContainText('上次成功加载的数据')
    await expect(page.locator('.channel-card')).toHaveCount(3)
    await expect(page.locator('.summary-value')).toHaveText(['1', '1', '1', '3'])

    await page.locator('.list-load-error').getByText('重试', { exact: true }).click()
    await expect(error).toHaveCount(0)
    await expect(page.locator('.channel-grid')).toHaveAttribute('aria-busy', 'false')
  })

  test('快速切换 7→30 天，旧响应不覆盖新结果', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      const range = new URL(route.request().url()).searchParams.get('range_days')
      if (range === '30') {
        const data = JSON.parse(JSON.stringify(channelHealthResponse))
        const dates = Array.from({ length: 30 }, (_, i) => {
          const d = new Date(Date.UTC(2026, 5, 22 + i))
          return d.toISOString().slice(0, 10)
        })
        data.data.channels[0].daily_trend = dates.map((date, i) => ({ date, count: i % 5 }))
        await route.fulfill({ json: data })
        return
      }
      await new Promise((resolve) => setTimeout(resolve, 900))
      // 7 天请求可能已被下一次切换 abort，迟到后 fulfill 会报 route 已失效
      await route.fulfill({ json: channelHealthResponse }).catch(() => {})
    })
    await page.goto('/stats/channel-health')
    await page.getByText('近 30 天', { exact: true }).click()

    // 30 天请求先返回；900ms 后 7 天响应才到，最终窗口必须仍是 30 天
    await expect(page.locator('.window-note')).toContainText('2026-06-22 ~ 2026-07-21', { timeout: 30000 })
    await page.waitForTimeout(1100)
    await expect(page.locator('.window-note')).toContainText('2026-06-22 ~ 2026-07-21')
    await expect(page.locator('.channel-card')).toHaveCount(3)
  })

  test('统计区间、折线和口径提示具备 aria 语义', async ({ page }) => {
    await page.goto('/stats/channel-health')

    const radio = page.locator('.el-radio-group')
    await expect(radio).toHaveAttribute('aria-label', '统计区间')
    await expect(page.locator('.window-note')).toHaveAttribute('aria-live', 'polite')

    const chart = page.locator('.trend-canvas').first()
    await expect(chart).toHaveAttribute('role', 'img', { timeout: 30000 })
    await expect(chart).toHaveAttribute('aria-label', /每日入库趋势.*峰值.*共用上限/)

    const hint = page.locator('.metric-label--hint').first()
    await expect(hint).toHaveAttribute('tabindex', '0')
    await expect(hint).toHaveAttribute('aria-label', /本频道配置的 RSS 源条数/)
  })
})
