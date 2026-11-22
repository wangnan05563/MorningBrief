import { test, expect } from '@playwright/test'
import { setLoginState, channelsListResponse, queueStatsResponse } from './helpers/mock'

/**
 * 队列管理页 UI 评审回归（2026-11-20）
 *
 * 这组用例盯的是真实页面审计里暴露、但旧用例没覆盖的边界：
 * 1. 失败任务的错误信息与详情步骤必须真的可见（列表接口不含 steps，详情要补拉 /workflows/{id}）；
 * 2. 改优先级只对 queued 任务开放，优先级范围与后端一致为 0-10；
 * 3. operator 的配置面板只读、保存按钮隐藏，不能只靠后端 403 兜底；
 * 4. 统计失败显示「—」而不是伪装成 0，列表失败与空队列仍要区分；
 * 5. 运行中/排队中的行禁止勾选批量删除，避免先勾选再被后端整批回滚；
 * 6. 筛选/配置控件有可访问名称，错误列加入后 1440 宽度下仍不横向溢出。
 */

const NAV_TIMEOUT = 30000

const queueTasks = {
  code: 0,
  message: 'success',
  data: {
    total: 3,
    items: [
      {
        id: 'wf-queue-0001',
        workflow_id: 'wf-queue-0001',
        status: 'queued',
        channel_id: 1,
        channel_name: '排队频道',
        priority: 8,
        started_at: '2026-11-20T09:00:00',
        finished_at: null,
        error: null,
      },
      {
        id: 'wf-queue-0002',
        workflow_id: 'wf-queue-0002',
        status: 'failed',
        channel_id: 2,
        channel_name: '失败频道',
        priority: 5,
        started_at: '2026-11-20T08:00:00',
        finished_at: '2026-11-20T08:03:00',
        error: 'TTS 合成失败：音频服务返回 502，未生成成品音频',
      },
      {
        id: 'wf-queue-0003',
        workflow_id: 'wf-queue-0003',
        status: 'running',
        channel_id: 3,
        channel_name: '运行频道',
        priority: 3,
        started_at: '2026-11-20T09:03:00',
        finished_at: null,
        error: null,
      },
    ],
  },
}

const failedSteps = [
  { name: 'crawl', status: 'success', started_at: '2026-11-20T08:00:00', finished_at: '2026-11-20T08:00:40', retry_count: 0, error: null },
  { name: 'rewrite', status: 'success', started_at: '2026-11-20T08:00:40', finished_at: '2026-11-20T08:01:10', retry_count: 0, error: null },
  { name: 'quality_check', status: 'success', started_at: '2026-11-20T08:01:10', finished_at: '2026-11-20T08:01:20', retry_count: 0, error: null },
  { name: 'tts', status: 'failed', started_at: '2026-11-20T08:01:20', finished_at: '2026-11-20T08:03:00', retry_count: 2, error: '音频服务返回 502' },
]

async function mockQueue(page, options = {}) {
  const {
    statsResponse = queueStatsResponse,
    configResponse = { code: 0, message: 'success', data: { execution_mode: 'parallel', max_concurrent: 3 } },
    tasksResponse = queueTasks,
    detailResponse = {
      code: 0,
      message: 'success',
      data: {
        workflow_id: 'wf-queue-0002',
        status: 'failed',
        error: 'TTS 合成失败：音频服务返回 502，未生成成品音频',
        steps: failedSteps,
      },
    },
    detailFails = false,
  } = options

  await page.route('**/admin/api/v1/events/stream**', (route) =>
    route.fulfill({ status: 200, contentType: 'text/event-stream', body: '' }))
  await page.route('**/admin/api/v1/queue/stats', (route) => {
    if (options.statsFails) return route.abort()
    return route.fulfill({ json: statsResponse })
  })
  await page.route('**/admin/api/v1/queue/config', (route) =>
    route.fulfill({ json: configResponse }))
  await page.route('**/admin/api/v1/queue/tasks*', (route) =>
    route.fulfill({ json: tasksResponse }))
  await page.route('**/admin/api/v1/queue/tasks/**', (route) =>
    route.fulfill({ json: { code: 0, message: 'success', data: null } }))
  await page.route('**/admin/api/v1/channels*', (route) =>
    route.fulfill({ json: channelsListResponse }))
  await page.route('**/admin/api/v1/workflows/**', (route) => {
    if (detailFails) return route.abort()
    return route.fulfill({ json: detailResponse })
  })
}

async function openQueue(page, role = 'admin', options = {}) {
  await setLoginState(page, role)
  await mockQueue(page, options)
  await page.goto('/queue')
  await expect(page.locator('.queue-management')).toBeVisible({ timeout: 90000 })
  await expect(page.locator('.el-table__row').first()).toBeVisible({ timeout: NAV_TIMEOUT })
}

function rowByChannel(page, name) {
  return page.locator('.el-table__row').filter({ hasText: name })
}

test.describe('队列管理 UI 评审回归', () => {
  test('失败行的错误信息可见，且只有排队行才有取消/改优先级', async ({ page }) => {
    await openQueue(page)

    const failed = rowByChannel(page, '失败频道')
    await expect(failed).toContainText('TTS 合成失败：音频服务返回 502')
    await expect(failed.getByRole('button', { name: '重试' })).toBeVisible()
    await expect(failed.getByRole('button', { name: '详情' })).toBeVisible()
    await expect(failed.getByRole('button', { name: '改优先级' })).toHaveCount(0)
    await expect(failed.getByRole('button', { name: '取消' })).toHaveCount(0)

    const queued = rowByChannel(page, '排队频道')
    await expect(queued.getByRole('button', { name: '取消' })).toBeVisible()
    await expect(queued.getByRole('button', { name: '改优先级' })).toBeVisible()
    await expect(queued.getByRole('button', { name: '重试' })).toHaveCount(0)

    const running = rowByChannel(page, '运行频道')
    await expect(running.getByRole('button', { name: '取消' })).toHaveCount(0)
    await expect(running.getByRole('button', { name: '改优先级' })).toHaveCount(0)
  })

  test('优先级筛选项包含 0，排队任务可保存优先级 0', async ({ page }) => {
    await openQueue(page)

    await page.locator('.filter-panel .el-select').nth(2).click()
    await expect(page.locator('.el-select-dropdown__item:visible').filter({ hasText: '优先级 0' })).toBeVisible()
    await page.keyboard.press('Escape')

    await rowByChannel(page, '排队频道').getByRole('button', { name: '改优先级' }).click()
    const popover = page.locator('.priority-popover')
    await expect(popover).toBeVisible()
    await popover.locator('input').fill('0')

    const priorityReq = page.waitForRequest(
      (req) => req.url().includes('/queue/tasks/wf-queue-0001/priority') && req.method() === 'PUT',
    )
    await popover.getByRole('button', { name: '确定' }).click()
    const req = await priorityReq
    expect(JSON.parse(req.postData()).priority).toBe(0)
    await expect(page.locator('.el-message').getByText('优先级已更新')).toBeVisible()
  })

  test('operator：配置只读、保存按钮隐藏、无任务操作按钮', async ({ page }) => {
    await openQueue(page, 'operator')

    await expect(page.getByRole('button', { name: '保存配置' })).toHaveCount(0)
    await expect(page.locator('.config-readonly')).toHaveText('仅管理员可修改')
    await expect(page.locator('.config-panel input[value="parallel"]')).toBeDisabled()
    await expect(page.getByRole('slider', { name: '并发数' })).toBeDisabled()
    await expect(page.locator('.concurrency-slider')).toHaveClass(/is-readonly/)
    await expect(page.getByRole('button', { name: '取消' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '改优先级' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '重试' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '详情' }).first()).toBeVisible()
  })

  test('详情补拉工作流：失败原因、步骤名/状态/错误与重试次数都可见', async ({ page }) => {
    await openQueue(page)

    const detailReq = page.waitForRequest(
      (req) => req.url().includes('/admin/api/v1/workflows/wf-queue-0002'),
    )
    await rowByChannel(page, '失败频道').getByRole('button', { name: '详情' }).click()
    await detailReq

    const drawer = page.locator('.el-drawer')
    await expect(drawer).toBeVisible()
    await expect(drawer.locator('.task-error')).toContainText('TTS 合成失败：音频服务返回 502')
    await expect(drawer.locator('.el-timeline-item')).toHaveCount(6)
    await expect(drawer.locator('.step-name')).toHaveText(['爬虫采集', 'LLM改写', '质量审核', '语音合成', '音频拼接', '创建审核'])
    await expect(drawer.locator('.step-status')).toHaveText(['成功', '成功', '成功', '失败', '等待中', '等待中'])
    await expect(drawer.locator('.steps-progress')).toContainText('已执行 4 / 6 步')
    await expect(drawer.locator('.step-error')).toContainText('音频服务返回 502')
    await expect(drawer.locator('.step-meta')).toContainText('重试次数 2')
    // 时间线侧栏时间戳与步骤内容里的起止区间重复；Element Plus 仍会渲染空的时间戳容器，
    // 因此断言「没有任何可见时间戳文本」，而不是按 DOM 数量断言。
    const timestampTexts = await drawer.locator('.el-timeline-item__timestamp').allInnerTexts()
    expect(timestampTexts.filter((text) => text.trim())).toHaveLength(0)
    await expect(drawer.locator('.step-time')).toHaveCount(4)
    await expect(drawer.getByText('暂无步骤数据')).toHaveCount(0)
  })

  test('详情接口失败：显示加载失败与重试，不谎报暂无步骤；重试成功后恢复时间线', async ({ page }) => {
    let detailFails = true
    await setLoginState(page, 'admin')
    await mockQueue(page, {
      detailFails,
      detailResponse: {
        code: 0,
        message: 'success',
        data: { workflow_id: 'wf-queue-0002', status: 'failed', error: 'TTS 合成失败', steps: failedSteps },
      },
    })

    // 让详情接口先失败，重试时再成功（验证错误态与恢复路径）
    await page.unroute('**/admin/api/v1/workflows/**')
    await page.route('**/admin/api/v1/workflows/**', (route) => {
      if (detailFails) return route.abort()
      return route.fulfill({
        json: {
          code: 0,
          message: 'success',
          data: { workflow_id: 'wf-queue-0002', status: 'failed', error: 'TTS 合成失败', steps: failedSteps },
        },
      })
    })

    await page.goto('/queue')
    await expect(page.locator('.queue-management')).toBeVisible({ timeout: 90000 })
    await rowByChannel(page, '失败频道').getByRole('button', { name: '详情' }).click()

    const drawer = page.locator('.el-drawer')
    await expect(drawer.locator('.list-load-error')).toBeVisible()
    await expect(drawer.getByText('暂无步骤数据')).toHaveCount(0)

    detailFails = false
    await drawer.getByRole('button', { name: '重试' }).click()
    await expect(drawer.locator('.el-timeline-item')).toHaveCount(6, { timeout: NAV_TIMEOUT })
    await expect(drawer.locator('.list-load-error')).toHaveCount(0)
  })

  test('统计接口失败：四张卡显示「—」并提示统计不可用，任务列表仍可读', async ({ page }) => {
    await openQueue(page, 'admin', { statsFails: true })

    await expect(page.locator('.stat-value')).toHaveText(['—', '—', '—', '—'])
    await expect(page.locator('.queue-management .el-alert')).toContainText('队列统计加载失败')
    await expect(rowByChannel(page, '失败频道')).toBeVisible()
  })

  test('运行中/排队中的行禁止勾选批量删除，错误列加入后 1440 下不横向溢出', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 1000 })
    await openQueue(page)

    const queued = rowByChannel(page, '排队频道')
    const running = rowByChannel(page, '运行频道')
    await expect(queued.locator('.el-checkbox__input')).toHaveClass(/is-disabled/)
    await expect(running.locator('.el-checkbox__input')).toHaveClass(/is-disabled/)
    await expect(rowByChannel(page, '失败频道').locator('.el-checkbox__input')).not.toHaveClass(/is-disabled/)
    await expect(page.getByRole('button', { name: '批量删除' })).toBeDisabled()

    const metrics = await page.locator('.queue-management .el-table').evaluate((el) => ({
      scrollWidth: el.scrollWidth,
      clientWidth: el.clientWidth,
    }))
    expect(metrics.scrollWidth).toBeLessThanOrEqual(metrics.clientWidth)
  })

  test('筛选与配置控件有可访问名称', async ({ page }) => {
    await openQueue(page)

    const labels = await page.evaluate(() => ({
      selects: [...document.querySelectorAll('.filter-panel .el-select input')].map((i) => i.getAttribute('aria-label')),
      radioGroup: document.querySelector('.config-panel .el-radio-group')?.getAttribute('aria-label') || null,
      slider: document.querySelector('.concurrency-slider [role="slider"]')?.getAttribute('aria-label')
        || null,
    }))
    expect(labels.selects).toEqual(['按状态筛选任务', '按频道筛选任务', '按优先级筛选任务'])
    expect(labels.radioGroup).toBe('执行模式')
    expect(labels.slider).toBe('并发数')
  })
})
