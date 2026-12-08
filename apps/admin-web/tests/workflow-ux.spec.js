import { test, expect } from '@playwright/test'
import {
  setLoginState,
  channelsListResponse,
  workflowListResponse,
  workflowDetailResponse,
} from './helpers/mock'

/**
 * 工作流监控页 UI 细节回归（2026-11-21）
 *
 * 与 workflow.spec.js 的功能回归互补，这里锁住本轮真实 UI 审计发现的问题：
 * - 首屏慢请求不得透出「暂无工作流」/「共 0 条」
 * - 首屏失败只报一次，且不把请求失败渲染成「暂无数据」
 * - 1440 九列全部可见；1024 折叠次要列后仍无横向滚动、ID 不被截断
 * - 同名图标触发器必须有可见文字，且文字/图标对比度 >= 4.5
 * - 改页长回到第 1 页，不再先请求一个越界页
 * - 详情步骤条成功/失败文字对比度、历史错误标注、脚本状态中文化、
 *   1024 表格列宽、详情失败时不露出「从指定步骤重跑」
 */

async function setupCommon(page) {
  await page.route('**/admin/api/v1/events/stream**', async (route) => {
    await route.fulfill({ status: 200, contentType: 'text/event-stream', body: '' })
  })
  await page.route('**/admin/api/v1/channels**', async (route) => {
    await route.fulfill({ json: channelsListResponse })
  })
}

async function routeList(page, response = workflowListResponse, status = 200) {
  await page.route('**/admin/api/v1/workflows?*', async (route) => {
    await route.fulfill({ status, json: response })
  })
}

async function routeDetail(page, response = workflowDetailResponse) {
  await page.route('**/admin/api/v1/workflows/wf-001', async (route) => {
    await route.fulfill({ json: response })
  })
}

async function openList(page, opt = {}) {
  await setupCommon(page)
  await routeList(page, opt.response || workflowListResponse, opt.status || 200)
  await page.goto(opt.url || '/workflows')
  await expect(page.locator('.workflow-list')).toBeVisible({ timeout: 30000 })
}

async function openDetail(page) {
  await setupCommon(page)
  await page.goto('/workflows/wf-001')
  await expect(page.locator('.workflow-detail')).toBeVisible({ timeout: 30000 })
}

async function contrastOf(locator) {
  return locator.evaluate((node) => {
    const parse = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
    const lum = (rgb) => {
      const a = rgb.map((v) => {
        v /= 255
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
      })
      return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
    }
    const cs = getComputedStyle(node)
    let bg = cs.backgroundColor
    let p = node.parentElement
    while (p && bg === 'rgba(0, 0, 0, 0)') {
      bg = getComputedStyle(p).backgroundColor
      p = p.parentElement
    }
    if (bg === 'rgba(0, 0, 0, 0)') bg = 'rgb(255,255,255)'
    const l1 = lum(parse(cs.color)); const l2 = lum(parse(bg))
    return +((Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)).toFixed(2)
  })
}

function makeList(count = 20) {
  return {
    code: 0,
    message: 'success',
    data: {
      total: 500,
      list: Array.from({ length: count }, (_, i) => ({
        id: `wf-20261121-${String(i + 1).padStart(4, '0')}`,
        episode_date: '2026-11-21',
        source: 'cron',
        status: 'success',
        channel_name: i === 0 ? '银行从业资格考试课堂' : '教育资讯',
        started_at: '2026-11-21T05:00:58',
        finished_at: '2026-11-21T06:17:06',
        steps_summary: [],
      })),
    },
  }
}

const detailWithHistory = {
  ...workflowDetailResponse,
  data: {
    ...workflowDetailResponse.data,
    channel_name: '教育资讯',
    steps: [
      { name: 'crawl', status: 'success', started_at: '2026-11-21T05:00:58', finished_at: '2026-11-21T05:08:23', retry_count: 0, error: null },
      { name: 'rewrite', status: 'success', started_at: '2026-11-21T05:08:23', finished_at: '2026-11-21T06:12:13', retry_count: 1, error: '(sqlite3.OperationalError) database is locked' },
      { name: 'quality_check', status: 'success', started_at: '2026-11-21T06:12:18', finished_at: '2026-11-21T06:12:43', retry_count: 0, error: null },
      { name: 'tts', status: 'success', started_at: '2026-11-21T06:12:43', finished_at: '2026-11-21T06:14:08', retry_count: 0, error: null },
      { name: 'stitch', status: 'success', started_at: '2026-11-21T06:14:08', finished_at: '2026-11-21T06:17:06', retry_count: 0, error: null },
      { name: 'review', status: 'success', started_at: '2026-11-21T06:17:06', finished_at: '2026-11-21T06:17:06', retry_count: 0, error: null },
    ],
  },
}

const failedDetail = {
  ...workflowDetailResponse,
  data: {
    ...workflowDetailResponse.data,
    status: 'failed',
    finished_at: '2026-11-21T06:17:06',
    error: '步骤 crawl 失败: 爬虫未获取到有效素材（原始 0 条，提取 0 条，入库 0 条）',
    steps: [
      { name: 'crawl', status: 'failed', started_at: '2026-11-21T06:15:31', finished_at: '2026-11-21T06:17:06', retry_count: 3, error: '爬虫未获取到有效素材' },
    ],
  },
}

test.describe('工作流监控 UI 细节', () => {
  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
  })

  test('首屏慢请求不显示假空态与假分页', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    let release
    const gate = new Promise((resolve) => { release = resolve })
    await page.route('**/admin/api/v1/workflows?*', async (route) => {
      await gate
      await route.fulfill({ json: workflowListResponse })
    })
    await page.goto('/workflows')
    await expect(page.locator('.workflow-list')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.el-loading-mask')).toBeVisible()
    await expect(page.getByText('暂无工作流')).toHaveCount(0)
    await expect(page.getByText(/共\s*0\s*条/)).toHaveCount(0)

    release()
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.el-loading-mask')).toBeHidden({ timeout: 30000 })
  })

  test('首屏失败只出现一次错误，不渲染空表也不说自动刷新失败', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await openList(page, { status: 500, response: { code: 5000, message: '模拟列表加载失败' } })

    await expect(page.locator('.list-load-error')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.list-load-error')).toContainText('加载失败')
    await expect(page.locator('[data-guide="workflows-table"]')).toHaveCount(0)
    await expect(page.getByText('自动刷新失败')).toHaveCount(0)
    // 页面错误文案里会解释「这与暂无数据不同」，所以只认表格自身的空态节点
    await expect(page.locator('.el-table__empty-text')).toHaveCount(0)
    // 首屏错误由 ListLoadError 单点表达，不叠加健康度条
    await expect(page.locator('.list-load-error')).toHaveCount(1)
  })

  test('刷新失败保留旧数据，且不误报为自动刷新失败', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    let calls = 0
    await page.route('**/admin/api/v1/workflows?*', async (route) => {
      calls += 1
      if (calls === 1) return route.fulfill({ json: workflowListResponse })
      return route.fulfill({ status: 500, json: { code: 5000, message: '模拟刷新失败' } })
    })
    await page.goto('/workflows')
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    await page.locator('.filter-bar button[aria-label="刷新"]').click()
    await expect(page.locator('.list-load-error')).toContainText('下方为上次成功加载的数据', { timeout: 30000 })
    await expect(page.getByText('wf-001')).toBeVisible()
    await expect(page.getByText('wf-002')).toBeVisible()
    await expect(page.getByText('自动刷新失败')).toHaveCount(0)
    await expect(page.locator('.list-load-error')).toHaveCount(1)
  })

  test('1440 九列全显，1024 折叠次要列后无横向滚动', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await openList(page, { response: makeList(3) })

    const headers1440 = page.locator('.el-table__header th')
    await expect(headers1440).toHaveCount(9)
    await expect(headers1440.filter({ hasText: '结束时间' })).toBeVisible()
    const tableWide = await page.locator('.el-table').evaluate((el) => {
      const wrap = el.querySelector('.el-scrollbar__wrap')
      return { inner: wrap.scrollWidth, client: wrap.clientWidth }
    })
    expect(tableWide.inner).toBeLessThanOrEqual(tableWide.client)

    await page.setViewportSize({ width: 1024, height: 768 })
    await page.waitForTimeout(300)
    const headers1024 = page.locator('.el-table__header th')
    await expect(headers1024).toHaveCount(6)
    await expect(headers1024.filter({ hasText: '来源' })).toHaveCount(0)
    await expect(headers1024.filter({ hasText: '开始时间' })).toHaveCount(0)
    await expect(headers1024.filter({ hasText: '结束时间' })).toHaveCount(0)
    await expect(headers1024.filter({ hasText: '进度' })).toBeVisible()
    const tableNarrow = await page.locator('.el-table').evaluate((el) => {
      const wrap = el.querySelector('.el-scrollbar__wrap')
      return { inner: wrap.scrollWidth, client: wrap.clientWidth }
    })
    expect(tableNarrow.inner).toBeLessThanOrEqual(tableNarrow.client)
    await expect(page.getByText('wf-20261121-0001')).toBeVisible()
  })

  test('同名图标触发器有可见文字且对比度达标；批量删除选中后同样达标', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await openList(page)

    const all = page.getByRole('button', { name: '全频道启动' })
    const one = page.getByRole('button', { name: '手动触发' })
    const batch = page.getByRole('button', { name: '批量删除' })
    await expect(all).toContainText('全频道启动')
    await expect(one).toContainText('手动触发')
    await expect(batch).toContainText('批量删除')
    expect(await contrastOf(all)).toBeGreaterThanOrEqual(4.5)
    expect(await contrastOf(one)).toBeGreaterThanOrEqual(4.5)

    await page.locator('.el-table__body-wrapper .el-checkbox').first().check()
    await expect(batch).toBeEnabled()
    // 由禁用转启用时按钮底色/文字色有 0.1s 过渡，紧读 computed style 会量到中间色
    // （实测 3.59，稳定后 6+:1）。等过渡结束再断言，不能把动画中间帧当最终配色。
    await expect.poll(() => contrastOf(batch)).toBeGreaterThanOrEqual(4.5)
  })

  test('改页长回到第 1 页，不再先请求越界页', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    const requested = []
    await page.route('**/admin/api/v1/workflows?*', async (route) => {
      requested.push(route.request().url())
      await route.fulfill({ json: makeList(20) })
    })
    await page.goto('/workflows?page=9&size=20')
    await expect(page.locator('.pagination')).toContainText('共 500 条', { timeout: 30000 })

    await page.locator('.pagination .el-select').click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '100条/页' }).last().click()
    await expect(page).toHaveURL(/size=100/)
    await expect(page).not.toHaveURL(/page=9/)
    expect(requested.some((url) => /page=9&size=100/.test(url))).toBe(false)
    expect(requested.some((url) => /page=1&size=100/.test(url))).toBe(true)
  })

  test('筛选空态说明当前筛选条件，不再是通用暂无工作流', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await openList(page, {
      response: { code: 0, message: 'success', data: { total: 0, list: [] } },
      url: '/workflows?episode_date=2099-01-01',
    })
    await expect(page.getByText('当前筛选条件下暂无工作流')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('共 0 条')).toBeVisible()
  })

  test('详情步骤条成功文字/面包屑对比度达标，1024 详情表无横向滚动', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    await routeDetail(page)
    await page.goto('/workflows/wf-001')
    await expect(page.locator('.workflow-detail')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.el-step__title.is-success').first()).toBeVisible()

    expect(await contrastOf(page.locator('.el-step__title.is-success').first())).toBeGreaterThanOrEqual(4.5)
    expect(await contrastOf(page.locator('[data-guide="breadcrumb-parent"]'))).toBeGreaterThanOrEqual(4.5)

    await page.setViewportSize({ width: 1024, height: 768 })
    await page.waitForTimeout(300)
    const detailHeaders = page.locator('.table-card .el-table__header th')
    await expect(detailHeaders.filter({ hasText: '结束时间' })).toHaveCount(0)
    await expect(detailHeaders.filter({ hasText: '错误信息' })).toBeVisible()
    const detailTable = await page.locator('.table-card .el-table').evaluate((el) => {
      const wrap = el.querySelector('.el-scrollbar__wrap')
      return { inner: wrap.scrollWidth, client: wrap.clientWidth }
    })
    expect(detailTable.inner).toBeLessThanOrEqual(detailTable.client)
  })

  test('成功步骤的历史错误标为「重试前错误」，脚本状态显示中文', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    await routeDetail(page, detailWithHistory)
    await page.route('**/admin/api/v1/scripts**', async (route) => {
      await route.fulfill({
        json: {
          code: 0,
          message: 'success',
          data: {
            id: 112,
            workflow_id: 'wf-001',
            total_words: 1587,
            estimated_duration: 288,
            status: 'draft',
            segments: [{ seq: 1, title: '开场白', content: '今天是11月21日星期六。' }],
          },
        },
      })
    })
    await page.goto('/workflows/wf-001')
    await expect(page.locator('.workflow-detail')).toBeVisible({ timeout: 30000 })

    const rewriteRow = page.locator('.table-card .el-table__body tr').filter({ hasText: 'LLM改写' })
    await expect(rewriteRow.locator('.step-error__label')).toHaveText('重试前错误')
    await expect(rewriteRow).toContainText('database is locked')

    await page.locator('.el-collapse-item__header', { hasText: 'LLM改写 · 稿件' }).click()
    const scriptPanel = page.locator('.el-collapse-item').filter({ hasText: 'LLM改写 · 稿件' })
    await expect(scriptPanel.getByText('草稿', { exact: true })).toBeVisible({ timeout: 30000 })
    await expect(scriptPanel.getByText('draft', { exact: true })).toHaveCount(0)
  })

  test('详情失败只报一次，并把 crawl 步骤名中文化', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await setupCommon(page)
    await routeDetail(page, failedDetail)
    await page.goto('/workflows/wf-001')
    await expect(page.locator('.workflow-detail')).toBeVisible({ timeout: 30000 })

    await expect(page.locator('.error-alert')).toContainText('步骤 爬虫采集 失败')
    await expect(page.locator('.error-alert')).not.toContainText('步骤 crawl 失败')

    await page.unroute('**/admin/api/v1/workflows/wf-001')
    await page.route('**/admin/api/v1/workflows/wf-001', async (route) => {
      await route.fulfill({ status: 500, json: { code: 5000, message: '模拟详情加载失败' } })
    })
    await page.goto('/workflows/wf-001')
    await expect(page.locator('.list-load-error')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.action-card')).toHaveCount(0)
    await expect(page.locator('.list-load-error')).toHaveCount(1)
    await expect(page.getByText('自动刷新失败')).toHaveCount(0)
  })
})
