import { test, expect } from '@playwright/test'
import { setLoginState, channelHealthResponse } from './helpers/mock'

/**
 * 频道健康度页面 E2E 测试
 *
 * 覆盖：
 * - 汇总卡片显示（healthy/warning/critical/total）
 * - 频道卡片渲染（含健康徽章）
 * - 切换回溯天数重新加载
 * - 折线口径标注（T02508 / FR-UX-503：仅趋势声明 + 具体统计区间）
 */
test.describe('频道健康度页面', () => {
  // vite 首次按需编译路由组件可能耗时 15-25s：真要放宽就写在具体断言上（{ timeout: N }）；
  // test.use({ expect: { timeout } }) 在 Playwright 1.61 是空选项，会被静默忽略（T02778）

  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      await route.fulfill({ json: channelHealthResponse })
    })
  })

  test('汇总卡片显示', async ({ page }) => {
    await page.goto('/stats/channel-health')

    // T00811：内容区标题已移除，标题改由导航栏展示（meta.title=频道健康度）
    await expect(page.getByText('频道健康度').first()).toBeVisible({ timeout: 30000 })

    // 4 个汇总卡片：健康/警告/严重/频道总数
    await expect(page.getByText('健康').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('警告').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('严重').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('频道总数').first()).toBeVisible({ timeout: 30000 })

    // 汇总数值：mock 数据 healthy=1, warning=1, critical=1, total=3
    const summaryValues = page.locator('.summary-value')
    await expect(summaryValues.filter({ hasText: '1' }).first()).toBeVisible({ timeout: 30000 })
    await expect(summaryValues.filter({ hasText: '3' }).first()).toBeVisible({ timeout: 30000 })
  })

  test('频道卡片渲染', async ({ page }) => {
    await page.goto('/stats/channel-health')

    // 3 个频道卡片应渲染：科技前沿/财经观察/主机游戏
    await expect(page.getByText('科技前沿').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('财经观察').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('主机游戏').first()).toBeVisible({ timeout: 30000 })

    // 每个频道卡片应含 mini 折线图 canvas
    await expect(page.locator('canvas').first()).toBeVisible({ timeout: 30000 })
  })

  test('切换回溯天数重新加载', async ({ page }) => {
    let callCount = 0
    let lastParams = null
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      callCount++
      lastParams = route.request().url()
      await route.fulfill({ json: channelHealthResponse })
    })

    await page.goto('/stats/channel-health')
    await expect(page.getByText('科技前沿').first()).toBeVisible({ timeout: 30000 })
    const initialCount = callCount
    expect(lastParams).toContain('range_days=7')

    // 切换到"近 14 天"
    await page.locator('.el-radio-button').filter({ hasText: '近 14 天' }).click()

    await expect.poll(() => callCount).toBe(initialCount + 1)
    expect(lastParams).toContain('range_days=14')
  })

  // T02508（FR-UX-503）：卡片里的 mini 折线刻意不画坐标轴，那就必须
  // ① 写明"仅趋势"，② 把"近 N 天"落到具体日期窗口，③ 悬停能读到带单位的准确值。
  // T02518（FR-UX-704 / D45）在此之上补第 ④ 条：**卡片之间可比**——
  // 各卡 Y 轴原本独立自适应，形状相似的两条线可能相差百倍，用户会据此误判「A 比 B 活跃」。
  // 现在所有卡片共用同一个上限（全体峰值），并把本卡峰值与共用上限写成数字。
  test('折线口径：给出统计区间、本卡峰值与全体共用标尺', async ({ page }) => {
    await page.goto('/stats/channel-health')

    const techCard = page.locator('.channel-card').filter({ hasText: '科技前沿' })
    const financeCard = page.locator('.channel-card').filter({ hasText: '财经观察' })
    const techCaption = techCard.locator('[data-guide="channel-health-trend-caption"]')
    await expect(techCaption).toContainText('同标尺', { timeout: 30000 })
    // 夹具：科技前沿峰值 7、财经观察峰值 10 ⇒ 共用上限取全体最大值 10
    await expect(techCaption).toContainText('峰值 7 条')
    await expect(techCaption).toContainText('上限 10 条')
    await expect(financeCard.locator('[data-guide="channel-health-trend-caption"]')).toContainText('峰值 10 条')

    // 统计区间直接来自后端下发的 daily_trend 首尾日期，不是前端按"今天"倒推
    await expect(page.locator('.window-note')).toContainText('2026-07-15 ~ 2026-07-21')
  })

  // D45：标尺数字是算出来的（computed），不是写死在模板里。
  // 全部频道无趋势时必须落到「上限 0 条」，既不能留上一次的 10，也不能显示 NaN。
  test('全部频道无数据时不编造标尺上限', async ({ page }) => {
    await page.route('**/admin/api/v1/stats/channel-health*', async (route) => {
      const empty = JSON.parse(JSON.stringify(channelHealthResponse))
      for (const ch of empty.data.channels) ch.daily_trend = []
      await route.fulfill({ json: empty })
    })
    await page.goto('/stats/channel-health')
    await expect(page.locator('[data-guide="channel-health-cards"]')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('[data-guide="channel-health-trend-caption"]').first())
      .toContainText('上限 0 条')
  })
})

