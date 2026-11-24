/**
 * 帮助文档页专项 UI 回归（2026-11-22）
 *
 * 覆盖真实页面：固定侧栏的可达性、搜索/空态/清除、章节高亮、API 文档入口、
 * 1024 版式与无障碍结构。只读，无写接口。
 */
import { test, expect } from '@playwright/test'

async function loginReal(page) {
  const response = await page.context().request.post(
    'http://localhost:5190/news/admin/api/v1/auth/login',
    { data: { username: 'admin', password: 'admin123' } },
  )
  expect(response.ok()).toBeTruthy()
  const body = await response.json()
  const token = body?.data?.token || ''
  await page.addInitScript(([token]) => {
    localStorage.setItem('admin_role', 'admin')
    localStorage.setItem('admin_username', 'admin')
    if (token) localStorage.setItem('admin_token', token)
  }, [token])
}

async function gotoHelp(page, width = 1440, height = 900) {
  await page.setViewportSize({ width, height })
  await loginReal(page)
  await page.goto('/news/help', { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 90_000 }).catch(() => {})
  await page.waitForSelector('[data-guide="help-page"]', { timeout: 90_000 })
  await page.waitForSelector('#quickstart', { timeout: 90_000 })
}

const searchInput = (page) => page.getByRole('textbox', { name: '搜索文档章节' })
const anchors = (page) => page.locator('.anchor-item')
const sidebar = (page) => page.locator('.sidebar-card')

test.describe('帮助文档页 UI 评审回归', () => {
  test('页面层级、目录语义与可见的 API 文档入口', async ({ page }) => {
    await gotoHelp(page)

    await expect(page.locator('h1')).toHaveCount(1)
    await expect(page.locator('h1')).toHaveText('帮助文档')
    await expect(page.locator('h1')).toHaveCSS('width', '1px')
    await expect(page.locator('.header-title')).toHaveText('MorningBrief 使用文档')

    const nav = page.getByRole('navigation', { name: '文档章节' })
    await expect(nav).toHaveCount(1)
    await expect(nav.locator('.anchor-item')).toHaveCount(27)

    await expect(searchInput(page)).toHaveCount(1)
    await expect(searchInput(page)).toHaveAttribute('placeholder', '搜索章节...')

    const api = page.getByRole('button', { name: 'API 文档', exact: true })
    await expect(api).toBeVisible()
    await expect(api).toContainText('API 文档')
    const apiBox = await api.boundingBox()
    expect(apiBox.width).toBeGreaterThan(80)
    expect(apiBox.height).toBeGreaterThanOrEqual(30)
  })

  test('侧栏限制在视口内，底部锚点与引导重放可通过内部滚动到达', async ({ page }) => {
    await gotoHelp(page)
    const box = await sidebar(page).evaluate((el) => ({
      clientHeight: el.clientHeight,
      scrollHeight: el.scrollHeight,
      overflowY: getComputedStyle(el).overflowY,
    }))
    expect(box.clientHeight).toBeLessThanOrEqual(825)
    expect(box.scrollHeight).toBeGreaterThan(box.clientHeight)
    expect(box.overflowY).toBe('auto')

    // 先滚页面让 sticky 卡完整进入视口，再滚卡片内部到最底部
    await page.locator('.el-main').evaluate((el) => {
      el.scrollTop = 200
    })
    await page.waitForTimeout(300)
    await sidebar(page).evaluate((el) => {
      el.scrollTop = el.scrollHeight
    })
    await page.waitForTimeout(300)

    await expect(anchors(page).filter({ hasText: '关于 / 版本信息' })).toBeInViewport()
    const replay = page.locator('.replay-chip')
    expect(await replay.count()).toBeGreaterThan(20)
    await expect(replay.last()).toBeInViewport({ ratio: 0.5 })
  })

  test('搜索命中显示数量、可访问高亮，并从页面底部回到结果顶部', async ({ page }) => {
    await gotoHelp(page)
    const main = page.locator('.el-main')
    await main.evaluate((el) => {
      el.scrollTop = el.scrollHeight
    })
    await page.waitForTimeout(300)
    await searchInput(page).fill('COS')
    await page.waitForTimeout(500)

    await expect(anchors(page)).toHaveCount(2)
    await expect(page.locator('.search-meta')).toHaveText('找到 2 个章节')
    await expect(page.locator('.search-meta')).toHaveAttribute('role', 'status')
    await expect(page.locator('.search-meta')).toHaveAttribute('aria-live', 'polite')
    await expect(anchors(page).first()).toHaveAttribute('aria-current', 'location')

    const scrollTop = await main.evaluate((el) => el.scrollTop)
    expect(scrollTop).toBeLessThan(60)
    await expect(page.locator('.header-title')).toBeInViewport()
    await expect(page.locator('#quickstart')).toBeInViewport()
    await expect(page.locator('#cos-storage')).toHaveCount(1)
  })

  test('搜索空态有状态播报和清空动作，清空后恢复全部章节', async ({ page }) => {
    await gotoHelp(page)
    await searchInput(page).fill('zzzz-no-match')
    await page.waitForTimeout(300)

    const empty = page.locator('.empty-state')
    await expect(empty).toBeVisible()
    await expect(empty).toHaveAttribute('role', 'status')
    await expect(empty).toContainText('未找到匹配的章节')
    await expect(anchors(page)).toHaveCount(0)
    await expect(page.locator('.search-meta')).toHaveCount(0)

    const clear = empty.getByRole('button', { name: '清空搜索' })
    await expect(clear).toBeVisible()
    await clear.click()
    await expect(anchors(page)).toHaveCount(27)
    await expect(empty).toHaveCount(0)
    await expect(page.locator('#quickstart')).toHaveCount(1)
  })

  test('正文滚到底部时，目录当前项自动回到侧栏可视区', async ({ page }) => {
    await gotoHelp(page)
    await page.locator('.el-main').evaluate((el) => {
      el.scrollTop = el.scrollHeight
    })
    await page.waitForTimeout(500)

    const aboutLink = anchors(page).filter({ hasText: '关于 / 版本信息' })
    await expect(aboutLink).toHaveAttribute('aria-current', 'location')
    await expect(aboutLink).toBeInViewport()
  })

  test('点击目录末节后高亮跟随到末节，不在页面底部停留在上一节', async ({ page }) => {
    await gotoHelp(page)
    const aboutLink = anchors(page).filter({ hasText: '关于 / 版本信息' })
    await aboutLink.click()
    // 15k 文档的 smooth 滚动需要时间；等真正到底后再判断末节高亮
    await expect.poll(async () => {
      return page.locator('.el-main').evaluate(
        (el) => el.scrollTop + el.clientHeight >= el.scrollHeight - 2,
      )
    }, { timeout: 10_000 }).toBe(true)
    await page.waitForTimeout(200)

    await expect(aboutLink).toHaveAttribute('aria-current', 'location')
    await expect(page.locator('#about')).toBeVisible()
  })

  test('1440 与 1024 均无横向溢出，1024 保持双栏且侧栏可滚动', async ({ page }) => {
    await gotoHelp(page, 1024, 900)

    const overflow = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }))
    expect(overflow.scrollWidth).toBeLessThanOrEqual(overflow.clientWidth)

    const sidebarBox = await sidebar(page).boundingBox()
    const contentBox = await page.locator('.content-area').boundingBox()
    expect(sidebarBox.width).toBe(220)
    expect(contentBox.width).toBeGreaterThan(500)
    expect(contentBox.width).toBeLessThan(560)
    expect(contentBox.x).toBeGreaterThan(sidebarBox.x + sidebarBox.width)

    const sidebarScroll = await sidebar(page).evaluate((el) => ({
      clientHeight: el.clientHeight,
      scrollHeight: el.scrollHeight,
    }))
    expect(sidebarScroll.scrollHeight).toBeGreaterThan(sidebarScroll.clientHeight)
  })
})
