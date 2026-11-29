import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 找书工具 UI 评审回归
 *
 * 真实页面：/news/ebooks；本 spec 只 mock 数据面，固定 1440×1000。
 * 覆盖：动作文字、听书频道过滤、检索结果链路、分类失败与重试、频道失败与重试、RBAC。
 */

const API = '**/admin/api/v1'
const ok = (data) => ({ code: 0, message: 'success', data })
const bizError = (message) => ({ code: 400, message, data: null })

const CHANNELS = [
  { id: 1, name: '科技前沿', channel_type: 'news' },
  { id: 2, name: '有声读物·豆瓣书评(自动生成)', channel_type: 'audiobook' },
  { id: 3, name: 'AI 通识课堂', channel_type: 'course' },
]

const HITS = [
  { title: '《活着》', author: '余华', category: '文学', url: 'https://pan.example.com/hz' },
  { title: '《许三观卖血记》', author: '余华', category: '文学', url: 'https://pan.example.com/xsg' },
]

async function mockFinder(page, { status = 'ready', categories = ['文学', '科技'], channels = CHANNELS } = {}) {
  await page.route(`${API}/**`, (route) => {
    const url = new URL(route.request().url())
    const p = url.pathname.replace(/^\/news\/admin\/api\/v1/, '')

    if (p === '/ebooks/index/status') {
      const ready = status === 'ready'
      return route.fulfill({
        json: ok({
          ready,
          book_count: ready ? 1234 : 0,
          category_count: ready ? 1000 : 0,
          built_at: ready ? '2026-11-20T08:00:00' : null,
          stale: false,
          build: { running: false, done: 0, total: 0, failed: 0, error: null },
        }),
      })
    }
    if (p === '/ebooks/categories') {
      return route.fulfill({ json: ok({ count: categories.length, categories }) })
    }
    if (p === '/channels' && route.request().method() === 'GET') {
      return route.fulfill({ json: ok(channels) })
    }
    if (p === '/ebooks/search') {
      return route.fulfill({
        json: ok({
          keyword: url.searchParams.get('keyword') || '',
          scanned_categories: ['文学'],
          failed_categories: [],
          hits: HITS,
          index_ready: true,
          index_stale: false,
          index_age_days: null,
          auto_rebuild: { triggered: false },
        }),
      })
    }
    if (p === '/ebooks/random') {
      return route.fulfill({
        json: ok({
          scanned_categories: ['index(1000 分类)'],
          failed_categories: [],
          hits: HITS,
          index_ready: true,
          index_stale: false,
          index_age_days: null,
          auto_rebuild: { triggered: false },
        }),
      })
    }
    if (p === '/ebooks/draft-material') {
      let body = {}
      try { body = JSON.parse(route.request().postData() || '{}') } catch { /* ignore */ }
      return route.fulfill({
        json: ok({
          created: true,
          material_id: 88,
          channel_id: body.channel_id ?? null,
          message: `《${body.title || '书'}》已加入待讲书单（素材库第 88 条）`,
        }),
      })
    }
    if (p === '/events/stream') {
      return route.fulfill({
        status: 200,
        headers: { 'content-type': 'text/event-stream' },
        body: 'event: connected\ndata: {"type":"connected","data":{},"timestamp":0}\n\n',
      })
    }
    return route.fulfill({ json: ok({ items: [], list: [], total: 0 }) })
  })
  await setLoginState(page, 'admin')
}

async function openFinder(page) {
  await page.goto('/ebooks')
  await expect(page.locator('.book-finder')).toBeVisible({ timeout: 15000 })
  await page.waitForTimeout(500)
}

test.describe('找书工具 UI 评审', () => {
  test('动作按钮有可见文字；检索、分类、归属频道可访问', async ({ page }) => {
    await mockFinder(page)
    await openFinder(page)

    for (const name of ['重建索引', '检索', '随机', '刷新分类']) {
      const btn = page.getByRole('button', { name })
      await expect(btn.locator('.icon-btn__text')).toHaveText(name)
    }

    await expect(page.getByRole('textbox', { name: '关键词' })).toBeVisible()
    await expect(page.getByRole('combobox', { name: '分类' })).toBeVisible()
    await expect(page.getByRole('combobox', { name: '选择待讲书单归属频道' })).toBeVisible()

    await page.getByRole('textbox', { name: '关键词' }).fill('余华')
    await page.getByRole('button', { name: '检索' }).click()
    await expect(page.locator('.el-table__row')).toHaveCount(2)
    await expect(page.getByRole('button', { name: '加入书单' }).first().locator('.icon-btn__text')).toHaveText('加入书单')
  })

  test('归属频道只列听书频道，不出现新闻/课程频道', async ({ page }) => {
    await mockFinder(page)
    await openFinder(page)

    await page.getByRole('combobox', { name: '选择待讲书单归属频道' }).click()
    await expect(page.locator('.el-select-dropdown__item').filter({ hasText: '有声读物·豆瓣书评' })).toBeVisible()
    await expect(page.locator('.el-select-dropdown__item').filter({ hasText: '科技前沿' })).toHaveCount(0)
    await expect(page.locator('.el-select-dropdown__item').filter({ hasText: 'AI 通识课堂' })).toHaveCount(0)
  })

  test('检索结果：行、下载链接、元信息与加入书单去向都可见', async ({ page }) => {
    await mockFinder(page)
    await openFinder(page)

    await page.getByRole('textbox', { name: '关键词' }).fill('余华')
    await page.getByRole('button', { name: '检索' }).click()

    await expect(page.getByText('命中 2 条')).toBeVisible()
    await expect(page.getByText('扫描 1 个分类')).toBeVisible()
    const row = page.locator('.el-table__row').filter({ hasText: '《活着》' })
    await expect(row.getByRole('link', { name: '打开链接 ↗' })).toHaveAttribute('href', 'https://pan.example.com/hz')

    await page.getByRole('combobox', { name: '选择待讲书单归属频道' }).click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '有声读物·豆瓣书评' }).click()
    const requestPromise = page.waitForRequest(
      (req) => req.method() === 'POST' && req.url().includes('draft-material')
    )
    await row.getByRole('button', { name: '加入书单' }).click()
    const request = await requestPromise
    expect(JSON.parse(request.postData()).channel_id).toBe(2)

    await expect(page.locator('.last-added')).toContainText('素材 #88')
    await expect(page.locator('.last-added-link')).toHaveAttribute(
      'href', /\/channels\/material-library\?materialId=88/
    )
  })

  test('两行可并发加入书单：单行完成不清另一行 loading，切频道撤掉旧提示', async ({ page }) => {
    const channels = [
      ...CHANNELS,
      { id: 4, name: '评书频道', channel_type: 'audiobook' },
    ]
    await mockFinder(page, { channels })
    const pending = []
    await page.route(`${API}/ebooks/draft-material`, (route) => {
      pending.push(route)
    })
    await openFinder(page)

    await page.getByRole('textbox', { name: '关键词' }).fill('余华')
    await page.getByRole('button', { name: '检索' }).click()
    const rowA = page.locator('.el-table__row').filter({ hasText: '《活着》' })
    const rowB = page.locator('.el-table__row').filter({ hasText: '《许三观卖血记》' })
    const btnA = rowA.getByRole('button', { name: '加入书单' })
    const btnB = rowB.getByRole('button', { name: '加入书单' })

    await page.getByRole('combobox', { name: '选择待讲书单归属频道' }).click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '有声读物·豆瓣书评' }).click()

    await btnA.click()
    await expect.poll(() => pending.length).toBe(1)
    await expect(btnA).toHaveClass(/is-loading/)

    await btnB.click()
    await expect.poll(() => pending.length).toBe(2)
    await expect(btnB).toHaveClass(/is-loading/)

    await pending[0].fulfill({
      json: ok({ created: true, material_id: 88, channel_id: 2, message: '《活着》已加入' }),
    })
    await expect(btnA).not.toHaveClass(/is-loading/)
    await expect(btnB).toHaveClass(/is-loading/)

    await pending[1].fulfill({
      json: ok({ created: true, material_id: 89, channel_id: 2, message: '《许三观卖血记》已加入' }),
    })
    await expect(btnB).not.toHaveClass(/is-loading/)
    await expect(page.locator('.last-added')).toContainText('《许三观卖血记》')
    await expect(page.locator('.last-added')).toContainText('有声读物·豆瓣书评')

    await page.getByRole('combobox', { name: '选择待讲书单归属频道' }).click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '评书频道' }).click()
    await expect(page.locator('.last-added')).toHaveCount(0)
  })

  test('分类失败：持久提示与重试，不再谎称可直接全量检索', async ({ page }) => {
    let fail = true
    await mockFinder(page)
    await page.route(`${API}/ebooks/categories*`, (route) =>
      fail
        ? route.fulfill({ json: bizError('书源仓库访问失败：连接被重置') })
        : route.fulfill({ json: ok({ count: 2, categories: ['文学', '科技'] }) })
    )
    await openFinder(page)

    const hint = page.locator('.category-error')
    await expect(hint).toContainText('书源分类加载失败')
    await expect(page.getByText('可直接用关键词全量检索')).toHaveCount(0)

    fail = false
    await page.getByRole('button', { name: '刷新分类' }).click()
    await expect(hint).toHaveCount(0)
    await page.getByRole('combobox', { name: '分类' }).click()
    await expect(page.locator('.el-select-dropdown__item').filter({ hasText: '文学' })).toBeVisible()
  })

  test('频道失败：给出真正的重试入口，不指向不存在的按钮', async ({ page }) => {
    let fail = true
    await mockFinder(page)
    await page.route(`${API}/channels*`, (route) =>
      fail
        ? route.fulfill({ status: 500, json: { code: 5000, message: '频道服务暂不可用', data: null } })
        : route.fulfill({ json: ok(CHANNELS) })
    )
    await openFinder(page)

    const hint = page.locator('.channel-error')
    await expect(hint).toContainText('频道列表加载失败')
    await expect(page.getByText('刷新分类」旁的重试入口')).toHaveCount(0)

    fail = false
    await hint.locator('.el-link').click()
    await expect(hint).toHaveCount(0)
    await page.getByRole('combobox', { name: '选择待讲书单归属频道' }).click()
    await expect(page.locator('.el-select-dropdown__item').filter({ hasText: '有声读物·豆瓣书评' })).toBeVisible()
  })

  test('operator 访问找书工具被路由拦截', async ({ page }) => {
    await setLoginState(page, 'operator')
    await page.goto('/ebooks')
    await expect(page.getByText('仅管理员可访问')).toBeVisible({ timeout: 10000 })
    await expect(page.locator('.book-finder')).toHaveCount(0)
  })

  test('随机结果按索引进度显示分类范围，不谎报「扫描 1 个分类」', async ({ page }) => {
    await mockFinder(page)
    await openFinder(page)

    await page.getByRole('button', { name: '随机' }).click()
    await expect(page.getByText('索引全量 1000 个分类')).toBeVisible()
    await expect(page.getByText('扫描 1 个分类')).toHaveCount(0)
  })

  test('索引过期只建议重建，不谎称系统已自动更新', async ({ page }) => {
    await mockFinder(page)
    await page.route(`${API}/ebooks/index/status`, (route) =>
      route.fulfill({
        json: ok({
          ready: true,
          book_count: 1234,
          category_count: 1000,
          built_at: '2026-10-01T08:00:00',
          stale: true,
          age_days: 30,
          build: { running: false, done: 0, total: 0, failed: 0, error: null },
        }),
      })
    )
    await openFinder(page)

    const indexCard = page.locator('.index-card')
    await expect(indexCard).toContainText('索引已过期')
    await expect(indexCard).toContainText('建议点右侧「重建索引」')
    await expect(indexCard).not.toContainText('系统已自动触发后台更新')
  })

  test('索引未构建时明确说明「随机」也需要索引', async ({ page }) => {
    await mockFinder(page, { status: 'missing' })
    await openFinder(page)
    await expect(page.locator('.index-card')).toContainText('「随机」浏览都需先构建本地索引')
    await expect(page.locator('.index-card')).toContainText('具体分类缩小范围后搜索')
  })

  test('检索超时：错误态可读、重试有文字且按钮恢复可用', async ({ page }) => {
    await mockFinder(page)
    await page.route(`${API}/ebooks/search*`, (route) => route.abort('timedout'))
    await openFinder(page)

    await page.getByRole('textbox', { name: '关键词' }).fill('余华')
    await page.getByRole('button', { name: '检索' }).click()

    const errorBanner = page.locator('.list-load-error')
    await expect(errorBanner).toBeVisible()
    await expect(errorBanner).toContainText('书源响应超时')
    await expect(errorBanner).not.toContainText('timeout of 15000ms exceeded')
    await expect(errorBanner.getByRole('button', { name: '重试' }).locator('.icon-btn__text')).toHaveText('重试')
    await expect(errorBanner.getByRole('button', { name: '重试' })).toBeEnabled()
    await expect(page.getByRole('button', { name: '检索' })).toBeEnabled()
    await expect(page.locator('.el-message')).toHaveCount(0)
  })

  test('分类检索 0 命中：空态不再让用户「先选分类」', async ({ page }) => {
    await mockFinder(page)
    await page.route(`${API}/ebooks/search*`, (route) =>
      route.fulfill({
        json: ok({
          keyword: '余华',
          scanned_categories: ['文学'],
          failed_categories: [],
          hits: [],
          index_ready: false,
          index_stale: false,
          index_age_days: null,
          auto_rebuild: { triggered: false },
        }),
      })
    )
    await openFinder(page)

    await page.getByRole('combobox', { name: '分类' }).click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '文学' }).click()
    await page.getByRole('textbox', { name: '关键词' }).fill('余华')
    await page.getByRole('button', { name: '检索' }).click()

    await expect(page.getByText('「文学」分类下没有匹配的书目（可换关键词或清空分类）')).toBeVisible()
    await expect(page.getByText('先选分类')).toHaveCount(0)
  })
})
