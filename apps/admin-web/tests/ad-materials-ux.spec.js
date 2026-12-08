import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

const BASE_ROWS = [
  {
    id: 1,
    name: '品牌广告A',
    description: '品牌宣传音频',
    duration: 15,
    file_url: 'https://cdn.example.com/ads/a.mp3',
    is_default: true,
    created_at: '2026-11-20T08:00:00+08:00',
  },
  {
    id: 2,
    name: '促销广告B',
    description: '促销活动音频',
    duration: 30,
    file_url: 'https://cdn.example.com/ads/b.mp3',
    is_default: false,
    created_at: '2026-11-20T08:01:00+08:00',
  },
]

const NAV_TIMEOUT = 60000

async function mockMaterials(page, { rows = BASE_ROWS, total = rows.length, onGet } = {}) {
  let getCount = 0
  await page.route('**/admin/api/v1/ads/materials*', async (route) => {
    const method = route.request().method()
    if (method === 'GET') {
      getCount += 1
      const result = onGet
        ? await onGet(route, getCount)
        : { rows, total }
      await route.fulfill({ json: { code: 0, message: 'success', data: { list: result.rows, total: result.total } } })
      return
    }
    await route.continue()
  })
}

async function openPage(page) {
  await page.goto('/ads/materials', { waitUntil: 'domcontentloaded', timeout: NAV_TIMEOUT })
  await page.locator('.ad-materials').waitFor({ timeout: NAV_TIMEOUT })
  // 列表终态有三类：有行、空态、加载失败。只等行会让空态/失败用例白等满 60s，
  // 触到测试总超时（默认 60s）后在 waitForTimeout 上被浏览器关闭，误报成页面崩溃。
  await page
    .locator('.ad-materials .el-table__row, .ad-materials .el-table__empty-block, .ad-materials .list-load-error')
    .first()
    .waitFor({ timeout: NAV_TIMEOUT })
    .catch(() => {})
  await page.waitForTimeout(300)
}

test.describe('广告素材 UI 评审回归', () => {
  test.use({ viewport: { width: 1440, height: 1000 } })

  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
  })

  test('空态文案与右上角新增入口一致，1440 无横向溢出', async ({ page }) => {
    await mockMaterials(page, { rows: [], total: 0 })
    await openPage(page)

    const empty = page.locator('.ad-materials .el-table__empty-block')
    await expect(empty).toContainText('暂无广告素材')
    await expect(empty).toContainText('点击右上角「新增素材」添加')

    const add = page.getByRole('button', { name: '新增素材' })
    await expect(add).toBeVisible()
    await expect(add.locator('.icon-btn__text')).toHaveText('新增素材')

    const search = page.locator('.ad-materials .toolbar .el-input')
    await expect(search.locator('input')).toHaveAttribute('aria-label', '按素材名称搜索')
    await expect(page.getByRole('button', { name: '搜索' })).toBeVisible()

    const metrics = await page.evaluate(() => {
      const root = document.querySelector('.ad-materials')
      const searchBox = root?.querySelector('.toolbar .el-input')?.getBoundingClientRect()
      const addBox = [...root.querySelectorAll('button')]
        .find((b) => b.getAttribute('aria-label') === '新增素材')?.getBoundingClientRect()
      const table = root?.querySelector('.el-table')
      return {
        tableScrollWidth: table?.scrollWidth,
        tableClientWidth: table?.clientWidth,
        bodyScrollWidth: document.body.scrollWidth,
        addLeft: addBox?.left,
        searchRight: searchBox?.right,
      }
    })
    expect(metrics.bodyScrollWidth).toBe(1440)
    expect(metrics.tableScrollWidth).toBeLessThanOrEqual(metrics.tableClientWidth)
    expect(metrics.addLeft).toBeGreaterThan(metrics.searchRight)
  })

  test('搜索走服务端；无结果不谎报「暂无素材」，可一键清空', async ({ page }) => {
    const requests = []
    await mockMaterials(page, {
      onGet: (route) => {
        const url = new URL(route.request().url())
        const keyword = url.searchParams.get('keyword')
        requests.push({ keyword, page: url.searchParams.get('page') })
        if (keyword === '不存在') return { rows: [], total: 0 }
        return { rows: BASE_ROWS, total: 2 }
      },
    })
    await openPage(page)
    await expect(page.getByText('品牌广告A')).toBeVisible()

    const input = page.getByPlaceholder('按素材名称搜索')
    await input.fill('不存在')
    await page.getByRole('button', { name: '搜索' }).click()

    await expect(page.locator('.ad-materials .el-table__empty-block')).toContainText('没有匹配「不存在」的广告素材')
    await expect(page.getByRole('button', { name: '清空搜索' })).toBeVisible()
    expect(requests.at(-1)).toEqual({ keyword: '不存在', page: '1' })

    await page.getByRole('button', { name: '清空搜索' }).click()
    await expect(page.getByText('品牌广告A')).toBeVisible()
    expect(requests.at(-1).keyword).toBeNull()
  })

  test('新增对话框有可访问名称，URL 与 1–60 秒范围会被前端校验', async ({ page }) => {
    let postCount = 0
    await mockMaterials(page)
    await page.route('**/admin/api/v1/ads/materials', async (route) => {
      if (route.request().method() === 'POST') {
        postCount += 1
        await route.fulfill({ json: { code: 0, message: 'success', data: { id: 3 } } })
        return
      }
      await route.continue()
    })
    await openPage(page)
    await page.getByRole('button', { name: '新增素材' }).click()

    const dialog = page.getByRole('dialog', { name: '新增素材' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('textbox', { name: '素材名称' })).toBeVisible()
    await expect(dialog.getByRole('textbox', { name: '文件URL' })).toBeVisible()
    await expect(dialog.getByRole('textbox', { name: '素材描述' })).toBeVisible()
    await expect(dialog.locator('input[aria-label="素材时长"]')).toHaveAttribute('max', '60')
    await expect(dialog).toContainText('1–60 秒')

    await dialog.getByRole('button', { name: '确定' }).click()
    await expect(dialog).toContainText('请输入名称')
    await expect(dialog).toContainText('请输入文件URL')

    await dialog.getByRole('textbox', { name: '素材名称' }).fill('测试素材')
    await dialog.getByRole('textbox', { name: '文件URL' }).fill('not-a-url')
    await dialog.getByRole('button', { name: '确定' }).click()
    await expect(dialog).toContainText('请输入以 http(s) 开头的音频地址')
    expect(postCount).toBe(0)

    await dialog.getByRole('button', { name: '取消' }).click()
  })

  test('创建请求体使用 trim 后的名称和 URL，时长按秒提交', async ({ page }) => {
    let body = null
    await mockMaterials(page)
    await page.route('**/admin/api/v1/ads/materials', async (route) => {
      if (route.request().method() === 'POST') {
        body = route.request().postDataJSON()
        await route.fulfill({ json: { code: 0, message: 'success', data: { id: 3 } } })
        return
      }
      await route.continue()
    })
    await openPage(page)
    await page.getByRole('button', { name: '新增素材' }).click()

    const dialog = page.getByRole('dialog', { name: '新增素材' })
    await dialog.getByRole('textbox', { name: '素材名称' }).fill('  测试素材  ')
    await dialog.getByRole('textbox', { name: '文件URL' }).fill('  https://cdn.example.com/new.mp3  ')
    await dialog.locator('input[aria-label="素材时长"]').fill('15')
    await dialog.getByRole('button', { name: '确定' }).click()

    await expect(page.locator('.el-message').getByText('创建成功')).toBeVisible()
    expect(body).toMatchObject({
      name: '测试素材',
      file_url: 'https://cdn.example.com/new.mp3',
      duration: 15,
    })
  })

  test('识别时长按钮能从音频元数据回填 42 秒', async ({ page }) => {
    await page.addInitScript(() => {
      class FakeAudio {
        constructor() {
          this.onloadedmetadata = null
          this.onerror = null
          this.duration = 0
          this._src = ''
        }
        set src(value) {
          this._src = value
          if (!value) return
          setTimeout(() => {
            this.duration = 42
            this.onloadedmetadata?.()
          }, 0)
        }
        get src() {
          return this._src
        }
      }
      window.Audio = FakeAudio
    })
    await mockMaterials(page)
    await openPage(page)
    await page.getByRole('button', { name: '新增素材' }).click()

    const dialog = page.getByRole('dialog', { name: '新增素材' })
    await dialog.getByRole('textbox', { name: '文件URL' }).fill('https://cdn.example.com/detect.mp3')
    await dialog.getByRole('button', { name: '识别时长' }).click()
    await expect(dialog.locator('input[aria-label="素材时长"]')).toHaveValue('42')
    await expect(page.locator('.el-message').getByText('已识别时长：42 秒')).toBeVisible()
  })

  test('默认素材禁删；非默认删除确认写明对象与影响面，取消不发 DELETE', async ({ page }) => {
    let deleteCount = 0
    await mockMaterials(page)
    await page.route('**/admin/api/v1/ads/materials/*', async (route) => {
      if (route.request().method() === 'DELETE') {
        deleteCount += 1
        await route.fulfill({ json: { code: 0, message: 'success', data: { success: true } } })
        return
      }
      await route.continue()
    })
    await openPage(page)

    const deleteButtons = page.getByRole('button', { name: '删除' })
    await expect(deleteButtons.first()).toBeDisabled()
    await expect(deleteButtons.nth(1)).toBeEnabled()
    await expect(page.locator('.ad-materials .table-note')).toContainText('默认占位素材用于无投放时兜底，不可删除')
    await deleteButtons.nth(1).click()
    const box = page.locator('.el-message-box')
    await expect(box).toContainText('促销广告B')
    await expect(box).toContainText('ID 2')
    await expect(box).toContainText('关联的投放规则不会被连带删除')
    await expect(box).toContainText('删除后不可恢复')
    await box.getByRole('button', { name: '取消' }).click()
    expect(deleteCount).toBe(0)
  })

  test('列表加载失败不显示「暂无素材」，重试后恢复且新增按钮解禁', async ({ page }) => {
    let fail = true
    await page.route('**/admin/api/v1/ads/materials*', async (route) => {
      if (route.request().method() !== 'GET') return route.continue()
      if (fail) {
        fail = false
        await route.fulfill({ status: 500, json: { code: 500, message: '广告素材列表加载失败' } })
        return
      }
      await route.fulfill({ json: { code: 0, message: 'success', data: { list: BASE_ROWS, total: 2 } } })
    })
    await openPage(page)

    await expect(page.locator('.list-load-error')).toContainText('广告素材列表加载失败')
    await expect(page.locator('.ad-materials .el-table__empty-block')).toContainText('数据未加载')
    await expect(page.locator('.ad-materials .el-table__empty-block')).not.toContainText('暂无数据')
    await expect(page.getByRole('button', { name: '新增素材' })).toBeDisabled()

    await page.getByRole('button', { name: '重试' }).click()
    await expect(page.getByText('品牌广告A')).toBeVisible()
    await expect(page.locator('.list-load-error')).toHaveCount(0)
    await expect(page.getByRole('button', { name: '新增素材' })).toBeEnabled()
  })

  test('长名称/描述在 1440 下截断而不撑破表格', async ({ page }) => {
    const longRows = [
      {
        ...BASE_ROWS[0],
        name: '双十一品牌联合促销广告素材-超长名称-用于验证表格截断不会撑破布局-20261120',
        description: '这是一段很长的广告素材描述，用于验证在 1440 视口下描述列会使用省略号而不是把表格撑出横向滚动条，同时名称列也要保持单行。',
      },
      BASE_ROWS[1],
    ]
    await mockMaterials(page, { rows: longRows, total: 2 })
    await openPage(page)

    const metrics = await page.evaluate(() => {
      const root = document.querySelector('.ad-materials')
      const table = root?.querySelector('.el-table')
      const firstRow = root?.querySelector('.el-table__row')
      const nameCell = firstRow?.querySelector('td .cell')
      return {
        tableScrollWidth: table?.scrollWidth,
        tableClientWidth: table?.clientWidth,
        bodyScrollWidth: document.body.scrollWidth,
        rowHeight: firstRow?.getBoundingClientRect().height,
        nameOverflow: nameCell ? nameCell.scrollWidth > nameCell.clientWidth : false,
      }
    })
    expect(metrics.bodyScrollWidth).toBe(1440)
    expect(metrics.tableScrollWidth).toBeLessThanOrEqual(metrics.tableClientWidth)
    expect(metrics.rowHeight).toBeLessThan(80)
    expect(metrics.nameOverflow).toBe(true)
  })
})

