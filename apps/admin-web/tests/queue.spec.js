import { test, expect } from '@playwright/test'
import {
  setLoginState,
  queueStatsResponse,
  queueConfigResponse,
  queueTasksResponse,
  queueActionSuccessResponse,
  channelsListResponse,
} from './helpers/mock'

/**
 * 队列管理页 E2E 测试
 *
 * 覆盖 SRS 10.2 要求：
 * - 页面加载（统计卡片 + 任务列表 + 配置面板）
 * - 筛选（状态/频道/优先级）
 * - 取消排队任务
 * - 改优先级
 * - 重试失败任务
 * - 保存配置
 * - 详情抽屉
 * - RBAC：operator 仅可查看详情
 */
test.describe('队列管理', () => {
  // vite 首次按需编译路由组件可能耗时 15-25s：真要放宽就写在具体断言上（{ timeout: N }）；
  // test.use({ expect: { timeout } }) 在 Playwright 1.61 是空选项，会被静默忽略（T02778）

  test.beforeEach(async ({ page }) => {
    // mock SSE 连接：QueueManagement 会发起 SSE 连接，后端未运行时 ECONNREFUSED 导致 flaky
    await page.route('**/admin/api/v1/events/stream**', async (route) => {
      // SSE 返回空的事件流，避免连接错误
      await route.fulfill({
        status: 200,
        contentType: 'text/event-stream',
        body: '',
      })
    })
    // 队列统计
    await page.route('**/admin/api/v1/queue/stats', async (route) => {
      await route.fulfill({ json: queueStatsResponse })
    })
    // 队列配置
    await page.route('**/admin/api/v1/queue/config', async (route) => {
      await route.fulfill({ json: queueConfigResponse })
    })
    // 任务列表（含查询参数）
    await page.route('**/admin/api/v1/queue/tasks*', async (route) => {
      await route.fulfill({ json: queueTasksResponse })
    })
    // 频道列表（筛选下拉用）
    await page.route('**/admin/api/v1/channels*', async (route) => {
      await route.fulfill({ json: channelsListResponse })
    })
    // 队列操作（取消/改优先级/重试）路径为 tasks/{id}/{action}，
    // glob 需用 ** 匹配多级子路径
    await page.route('**/admin/api/v1/queue/tasks/**', async (route) => {
      await route.fulfill({ json: queueActionSuccessResponse })
    })
    // 详情抽屉打开后会补拉工作流详情（steps/error 在列表接口里没有）
    await page.route('**/admin/api/v1/workflows/**', async (route) => {
      const id = route.request().url().split('/').pop()
      await route.fulfill({
        json: {
          code: 0,
          message: 'success',
          data: {
            workflow_id: id,
            status: id.endsWith('0002') ? 'failed' : 'queued',
            error: id.endsWith('0002') ? 'TTS 合成失败' : null,
            steps: id.endsWith('0002')
              ? [{ name: 'tts', status: 'failed', started_at: '2026-07-08T06:00:00', finished_at: '2026-07-08T06:10:00', retry_count: 1, error: 'TTS 合成失败' }]
              : [],
          },
        },
      })
    })
  })

  test('页面加载显示统计与任务列表', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 统计卡片：排队中 3 / 运行中 1 / 成功 10 / 失败 2
    // （T02504 起文案取自 src/constants/enums.js，与任务列表页同一口径：
    //   此前本页写「等待中 / 执行中 / 已完成」，同一状态在两个页面三种说法）
    await expect(page.locator('.stat-queued .stat-value')).toHaveText('3', { timeout: 30000 })
    await expect(page.locator('.stat-running .stat-value')).toHaveText('1', { timeout: 30000 })
    await expect(page.locator('.stat-success .stat-value')).toHaveText('10', { timeout: 30000 })
    await expect(page.locator('.stat-failed .stat-value')).toHaveText('2', { timeout: 30000 })

    // 任务表格应展示 mock 数据：channel_name 列应显示频道名（验证字段对齐）
    await expect(page.getByText('科技频道').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('财经频道').first()).toBeVisible({ timeout: 30000 })
    // 状态标签
    await expect(page.locator('.el-tag').filter({ hasText: '排队中' })).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.el-tag').filter({ hasText: '失败' })).toBeVisible({ timeout: 30000 })
  })

  test('优先级 0 筛选必须发出 priority=0，而不是被当成全部', async ({ page }) => {
    const listQueries = []
    await page.route('**/admin/api/v1/queue/tasks*', async (route) => {
      listQueries.push(new URL(route.request().url()).searchParams)
      await route.fulfill({ json: queueTasksResponse })
    })
    await setLoginState(page, 'admin')
    await page.goto('/queue')
    const priorityFilter = page.getByRole('combobox', { name: '按优先级筛选任务' })
    await expect(priorityFilter).toBeVisible({ timeout: 30000 })
    await expect.poll(() => listQueries.length, { timeout: 30000 }).toBeGreaterThan(0)
    // 默认「全部」不能带 priority 参数。
    expect(listQueries[0].get('priority')).toBe(null)

    // Element Plus 的可见占位层盖在只读 input 上，普通点击会被它拦截；点外层 .el-select
    // 让组件自己处理展开，并等 popper 真正可见后再选项，避免点到上一个已关闭的隐藏菜单。
    const select = page.locator('.el-select').filter({ has: priorityFilter }).first()
    await select.click()
    const option = page.locator('.el-select-dropdown__item').filter({ hasText: '优先级 0' })
    await expect(option).toBeVisible({ timeout: 5000 })
    await option.click()
    await expect
      .poll(() => listQueries.some((q) => q.get('priority') === '0'), { timeout: 30000 })
      .toBe(true)
  })

  test('配置面板加载默认串行模式', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 串行模式 radio 选中
    await expect(page.locator('input[value="serial"]')).toBeChecked({ timeout: 30000 })
    // 并行模式未选中
    await expect(page.locator('input[value="parallel"]')).not.toBeChecked({ timeout: 30000 })
    // 串行模式下不显示并发数 slider
    await expect(page.locator('.concurrency-slider')).toHaveCount(0, { timeout: 30000 })
  })

  test('切换并行模式显示并发数滑块', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 切换到并行
    await page.locator('label').filter({ hasText: '并行' }).click()
    // 并发数 slider 应出现
    await expect(page.locator('.concurrency-slider')).toBeVisible({ timeout: 30000 })
  })

  test('保存配置调用正确接口', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 切换并行 + 设置并发数
    await page.locator('label').filter({ hasText: '并行' }).click()

    // 捕获 PUT 请求体
    const configRequest = page.waitForRequest(
      (req) => req.url().includes('/queue/config') && req.method() === 'PUT'
    )
    await page.getByRole('button', { name: '保存配置' }).click()
    const request = await configRequest
    const body = JSON.parse(request.postData())
    // 验证前端发送的字段名与后端期望一致（execution_mode / max_concurrent）
    expect(body.execution_mode).toBe('parallel')
    expect(body.max_concurrent).toBeDefined()

    // 成功提示
    await expect(page.locator('.el-message').getByText('配置已保存')).toBeVisible({ timeout: 30000 })
  })

  test('取消排队任务：确认框写全对象与后果，取消不发请求', async ({ page }) => {
    // T02596：取消是破坏性动作，确认框必须点名任务与不可恢复的执行进度
    const actions = []
    await page.route('**/admin/api/v1/queue/tasks/*/cancel', async (route) => {
      actions.push(route.request().url())
      await route.fulfill({ json: queueActionSuccessResponse })
    })
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 第一行是 queued 状态，应有取消按钮
    await page.getByRole('button', { name: '取消' }).first().click()
    await expect(page.getByText('取消队列任务：任务 wf-20260708-0001（科技频道）')).toBeVisible()
    await expect(page.getByText('影响范围：队列任务 1 条')).toBeVisible()
    await expect(page.getByText('已排队/执行中的进度不会保留')).toBeVisible()

    await page.locator('.el-message-box').getByRole('button', { name: '取消', exact: true }).click()
    await expect(page.locator('.el-message-box')).toHaveCount(0)
    expect(actions).toHaveLength(0)

    await page.getByRole('button', { name: '取消' }).first().click()
    await page.locator('.el-message-box').getByRole('button', { name: '确认取消' }).click()
    await expect(page.locator('.el-message').getByText('已取消')).toBeVisible({ timeout: 30000 })
    expect(actions).toHaveLength(1)
    expect(actions[0]).toContain('/queue/tasks/wf-20260708-0001/cancel')
  })

  test('改优先级', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 点击改优先级按钮打开 popover（每行都有，用 first）
    await page.getByRole('button', { name: '改优先级' }).first().click()
    // popover 内确定按钮（T00812 后为纯图标，用 aria-label 定位）：用 visible 过滤避免匹配未打开的 popover
    await page.locator('.priority-popover').getByRole('button', { name: '确定' }).first().click()

    // 成功提示
    await expect(page.locator('.el-message').getByText('优先级已更新')).toBeVisible({ timeout: 30000 })
  })

  test('优先级输入清空后不发请求，给出可执行提示', async ({ page }) => {
    const puts = []
    await page.route('**/admin/api/v1/queue/tasks/*/priority', async (route) => {
      puts.push(route.request().url())
      await route.fulfill({ json: queueActionSuccessResponse })
    })
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    await page.getByRole('button', { name: '改优先级' }).first().click()
    const input = page.locator('.priority-popover').getByRole('spinbutton', { name: '新优先级' })
    await input.fill('')
    await page.locator('.priority-popover').getByRole('button', { name: '确定' }).first().click()

    await expect(page.locator('.el-message').getByText('优先级必须是 0-10 的整数')).toBeVisible({ timeout: 30000 })
    expect(puts).toHaveLength(0)
  })

  test('重试失败任务：确认框点名任务，取消不发请求', async ({ page }) => {
    // T02596：续跑会重新入队执行，确认框写清对象与「已成功步骤不重复执行」
    const actions = []
    await page.route('**/admin/api/v1/queue/tasks/*/retry', async (route) => {
      actions.push(route.request().url())
      await route.fulfill({ json: queueActionSuccessResponse })
    })
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 第二行是 failed 状态，重试按钮
    await page.getByRole('button', { name: '重试' }).click()
    await expect(page.getByText('重试失败任务：任务 wf-20260708-0002（财经频道）')).toBeVisible()
    await expect(page.getByText('影响范围：队列任务 1 条（在原工作流上从失败步骤续跑）')).toBeVisible()
    await expect(page.getByText('已成功的步骤（爬虫/改写等）不会重复执行')).toBeVisible()

    await page.locator('.el-message-box').getByRole('button', { name: '取消', exact: true }).click()
    await expect(page.locator('.el-message-box')).toHaveCount(0)
    expect(actions).toHaveLength(0)

    await page.getByRole('button', { name: '重试' }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '确认重试' }).click()
    await expect(page.locator('.el-message').getByText('已从失败步骤断点续跑，原工作流已重新入队')).toBeVisible({ timeout: 30000 })
    expect(actions).toHaveLength(1)
    expect(actions[0]).toContain('/queue/tasks/wf-20260708-0002/retry')
  })

  test('详情抽屉显示任务信息', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/queue')

    // 点击详情按钮
    await page.getByRole('button', { name: '详情' }).first().click()

    // 抽屉应可见
    await expect(page.locator('.el-drawer')).toBeVisible({ timeout: 30000 })
    // 抽屉标题
    await expect(page.locator('.el-drawer__title')).toHaveText('任务详情', { timeout: 30000 })
    // 任务 ID 应显示在描述列表中
    await expect(page.locator('.el-descriptions').getByText('wf-20260708-0001')).toBeVisible({ timeout: 30000 })
  })

  test('operator 仅可查看详情，无操作按钮', async ({ page }) => {
    await setLoginState(page, 'operator')
    await page.goto('/queue')

    // operator 不应看到取消/改优先级/重试按钮
    await expect(page.getByRole('button', { name: '取消' })).toHaveCount(0, { timeout: 30000 })
    await expect(page.getByRole('button', { name: '改优先级' })).toHaveCount(0, { timeout: 30000 })
    await expect(page.getByRole('button', { name: '重试' })).toHaveCount(0, { timeout: 30000 })
    // 但应看到详情按钮
    await expect(page.getByRole('button', { name: '详情' }).first()).toBeVisible({ timeout: 30000 })
  })
})
