/**
 * 系统清理页专项 UI 回归（2026-11-22）
 *
 * 真实后端只用于默认/预览态的基线；本 spec 的破坏性动作全部走受控 mock：
 * 预览、目标切换、确认框、任务轮询、状态失败、1024/1440 版式。
 * 不向真实数据库发任何 cleanup 执行请求。
 */
import { test, expect } from '@playwright/test'

const API = '**/admin/api/v1'
const ok = (data) => ({ code: 0, message: 'success', data })

const statusPayload = {
  db: {
    db_size_mb: 12.5,
    playlog_count: 8121,
    workflow_count: 30,
    review_count: 44,
    blacklist_count: 2,
    dedup_count: 188,
    ai_usage_count: 900,
    inbox_count: 21,
  },
  logs: { total_size_mb: 3.2, file_count: 7, oldest: '2026-10-01' },
  cache: { ttlcache_count: 5, pycache_count: 3, pycache_mb: 0.42, temp_files: 2 },
  retention: { admin_inbox_days: 90 },
}

const auditPayload = ok({
  items: [
    { id: 1, category: 'maintenance', action: 'cleanup_database', target: 'old_playlogs', operator: 'admin', detail: { days: 30, cleaned_count: 8 }, created_at: '2026-11-21T09:30:00' },
    { id: 2, category: 'maintenance', action: 'cleanup_cache', target: 'pycache', operator: 'ops01', detail: { cleaned_count: 3 }, created_at: '2026-11-20T18:05:00' },
  ],
  total: 2,
  page: 1,
  page_size: 5,
})

const taskRunning = ok({
  task_id: 'task-ui-1',
  category: 'database',
  target: 'old_playlogs',
  state: 'running',
  merged: false,
  elapsed_ms: 800,
  result: null,
  error: null,
})

const taskSucceeded = ok({
  task_id: 'task-ui-1',
  category: 'database',
  target: 'old_playlogs',
  state: 'succeeded',
  merged: false,
  elapsed_ms: 1800,
  result: {
    target: 'old_playlogs',
    days: 30,
    dry_run: false,
    cleaned: ['播放日志 已删除 8 条（30 天前）'],
    errors: [],
    total_deleted: 8,
  },
  error: null,
})

async function loginReal(page) {
  const response = await page.context().request.post('http://localhost:5190/news/admin/api/v1/auth/login', {
    data: { username: 'admin', password: 'admin123' },
  })
  expect(response.ok()).toBeTruthy()
  const body = await response.json()
  const token = body?.data?.token || ''
  await page.addInitScript(([token]) => {
    localStorage.setItem('admin_role', 'admin')
    localStorage.setItem('admin_username', 'admin')
    // 真实 cookie 才是服务端会话；localStorage 只补前端路由守卫需要的字段
    if (token) localStorage.setItem('admin_token', token)
  }, [token])
}

async function gotoMaintenance(page, width = 1440, height = 900) {
  await page.setViewportSize({ width, height })
  await loginReal(page)
  await page.goto('/news/maintenance', { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 90_000 }).catch(() => {})
  await page.waitForSelector('[data-guide="maintenance-page"]', { timeout: 90_000 })
}

async function mockCommon(page, { statusDelay = 0, statusHandler, audit = true } = {}) {
  await page.route(`${API}/maintenance/status*`, async (route) => {
    if (statusDelay) await new Promise((resolve) => setTimeout(resolve, statusDelay))
    if (statusHandler) return statusHandler(route)
    return route.fulfill({ json: ok(statusPayload) })
  })
  if (audit) {
    await page.route(`${API}/audit-logs*`, (route) => route.fulfill({ json: auditPayload }))
  }
  await page.route(`${API}/m/maintenance-status`, (route) =>
    route.fulfill({ json: ok({ enabled: false, reason: null, by: null, at: null }) }))
  await page.route(`${API}/m/emergency/audit*`, (route) => route.fulfill({ json: ok({ items: [] }) }))
}

async function selectTarget(card, label) {
  await card.locator('.el-select').first().click()
  await card.page().locator('.el-select-dropdown__item:visible').filter({ hasText: label }).first().click()
}

async function openDangerAndCancel(page, card) {
  const switchControl = card.locator('.el-switch')
  await switchControl.click()
  await card.getByRole('button', { name: /立即执行清理/ }).click()
  const dialog = page.locator('.el-message-box')
  await expect(dialog).toBeVisible({ timeout: 5000 })
  return dialog
}

test.describe('系统清理页 UI 评审回归', () => {
  test('页面层级：h1、存储状态与各区块 h2，刷新按钮有可见文字', async ({ page }) => {
    await mockCommon(page)
    await gotoMaintenance(page)

    await expect(page.locator('h1')).toHaveText('系统清理')
    await expect(page.locator('[data-guide="maintenance-page"] h2')).toHaveText([
      '存储状态',
      '缓存清理',
      '数据库清理',
      '日志清理',
      '应急停服',
      '最近清理审计',
      '使用说明',
    ])
    const toolbarRefresh = page.getByRole('button', { name: '刷新状态' })
    await expect(toolbarRefresh).toBeVisible()
    await expect(toolbarRefresh).toContainText('刷新状态')
    expect(await toolbarRefresh.getAttribute('aria-label')).toBe('刷新状态')
    const box = await toolbarRefresh.boundingBox()
    expect(box.width).toBeGreaterThan(80)
  })

  test('表单控件使用唯一可访问名称，不再出现三个匿名“清理目标”', async ({ page }) => {
    await mockCommon(page)
    await gotoMaintenance(page)

    await expect(page.getByRole('combobox', { name: '缓存清理目标' })).toHaveCount(1)
    await expect(page.getByRole('combobox', { name: '数据库清理目标' })).toHaveCount(1)
    await expect(page.getByRole('combobox', { name: '日志清理目标' })).toHaveCount(1)
    await expect(page.getByRole('switch', { name: '缓存清理预览模式' })).toHaveCount(1)
    await expect(page.getByRole('switch', { name: '数据库清理预览模式' })).toHaveCount(1)
    await expect(page.getByRole('switch', { name: '日志清理预览模式' })).toHaveCount(1)
    await expect(page.getByRole('spinbutton', { name: '数据库清理保留天数' })).toHaveCount(1)
    await expect(page.getByRole('spinbutton', { name: '日志清理保留天数' })).toHaveCount(1)
    await expect(page.getByRole('combobox', { name: '清理目标', exact: true })).toHaveCount(0)
    await expect(page.getByRole('switch', { name: '预览模式', exact: true })).toHaveCount(0)
  })

  test('状态卡补齐去重 / AI 用量 / PyCache 体积', async ({ page }) => {
    await mockCommon(page)
    await gotoMaintenance(page)

    const dbCard = page.locator('.stat-card').filter({ hasText: '数据库' })
    await expect(dbCard).toContainText('爬虫去重 188 条')
    await expect(dbCard).toContainText('AI 用量 900 条')
    const cacheCard = page.locator('.stat-card').filter({ hasText: '缓存' })
    await expect(cacheCard).toContainText('PyCache 3 目录')
    await expect(cacheCard).toContainText(/430(\.1)? KB/)
    await expect(cacheCard).toContainText('条 TTLCache')
  })

  test('状态首次加载失败：一条页内错误，不重复 toast，可重试恢复', async ({ page }) => {
    await mockCommon(page, { statusHandler: (route) => route.abort() })
    await gotoMaintenance(page)
    const banner = page.locator('[data-guide="maintenance-page"] > .list-load-error')
    await expect(banner).toBeVisible({ timeout: 10_000 })
    await expect(banner).toHaveAttribute('role', 'alert')
    await expect(banner).toContainText('存储状态加载失败')
    await expect(banner).toContainText('网络连接失败，请检查后端服务是否可达')
    await expect(page.locator('.stat-card')).toHaveCount(0)
    await expect(page.locator('.el-message')).toHaveCount(0)

    await page.unroute(`${API}/maintenance/status*`)
    await page.route(`${API}/maintenance/status*`, (route) => route.fulfill({ json: ok(statusPayload) }))
    await page.getByRole('button', { name: '重试' }).click()
    await expect(page.locator('.stat-card')).toHaveCount(3)
    await expect(banner).toHaveCount(0)
  })

  test('二次刷新失败保留旧状态，并明确标记为上次成功加载', async ({ page }) => {
    let calls = 0
    await mockCommon(page, {
      statusHandler: async (route) => {
        calls += 1
        if (calls === 1) return route.fulfill({ json: ok(statusPayload) })
        return route.abort()
      },
    })
    await gotoMaintenance(page)
    await expect(page.locator('.stat-card')).toHaveCount(3)

    await page.getByRole('button', { name: '刷新状态' }).click()
    const banner = page.locator('[data-guide="maintenance-page"] > .list-load-error')
    await expect(banner).toBeVisible()
    await expect(banner).toContainText('下方为上次成功加载的数据，可能已过期')
    await expect(page.locator('.status-stamp')).toContainText('上次成功获取：')
    await expect(page.locator('.stat-card')).toHaveCount(3)
    await expect(page.locator('.el-message')).toHaveCount(0)
  })

  test('首次加载显示状态占位，不先掉进空白页', async ({ page }) => {
    await mockCommon(page, { statusDelay: 1500 })
    await gotoMaintenance(page)
    const placeholder = page.locator('[data-guide="status-loading"]')
    await expect(placeholder).toBeVisible()
    // 占位只在 1.5s 的延迟窗口内存在：一次 evaluate 同时取文案 / role / 高度，
    // 避免连续三个 Web-First 断言把窗口耗完后再报「元素不存在」的假失败。
    const snapshot = await placeholder.evaluate((el) => ({
      text: el.innerText,
      role: el.getAttribute('role'),
      height: Math.round(el.getBoundingClientRect().height),
    }))
    expect(snapshot.text).toContain('正在读取存储状态')
    expect(snapshot.role).toBe('status')
    // 占位高度与加载后的状态卡对齐，避免数据到达时下方清理表单整体跳动
    expect(snapshot.height).toBeGreaterThanOrEqual(260)
    await expect(page.locator('.stat-card')).toHaveCount(3, { timeout: 10_000 })
    await expect(placeholder).toHaveCount(0)
  })

  test('切换数据库目标后旧预览失效，确认框不再引用旧目标命中项', async ({ page }) => {
    await mockCommon(page)
    await page.route(`${API}/maintenance/database`, async (route) => {
      const body = JSON.parse(route.request().postData() || '{}')
      if (!body.dry_run) return route.fulfill({ json: taskRunning })
      return route.fulfill({
        json: ok({
          target: 'old_playlogs',
          days: 30,
          dry_run: true,
          cleaned: ['旧播放日志：将删除 999 条（30 天前）'],
          errors: [],
        }),
      })
    })
    await gotoMaintenance(page)

    const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
    await selectTarget(dbCard, '旧播放日志')
    await dbCard.getByRole('button', { name: '预览清理' }).click()
    await expect(dbCard.locator('.cleanup-result')).toContainText('999 条')

    await selectTarget(dbCard, '无主素材删除')
    await expect(dbCard.locator('.cleanup-result')).toHaveCount(0)

    const dialog = await openDangerAndCancel(page, dbCard)
    await expect(dialog).not.toContainText('999 条')
    await expect(dialog).toContainText('尚未做过 dry-run 预览')
    await dialog.getByRole('button', { name: '取消' }).click()
  })

  test('切换数据库保留天数后旧预览失效', async ({ page }) => {
    await mockCommon(page)
    await page.route(`${API}/maintenance/database`, (route) =>
      route.fulfill({
        json: ok({
          target: 'old_playlogs',
          days: 30,
          dry_run: true,
          cleaned: ['30 天窗口：将删除 9 条'],
          errors: [],
        }),
      }))
    await gotoMaintenance(page)

    const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
    await selectTarget(dbCard, '旧播放日志')
    await dbCard.getByRole('button', { name: '预览清理' }).click()
    await expect(dbCard.locator('.cleanup-result')).toContainText('30 天窗口')

    await dbCard.getByRole('spinbutton', { name: '数据库清理保留天数' }).fill('60')
    await dbCard.getByRole('spinbutton', { name: '数据库清理保留天数' }).press('Tab')
    await expect(dbCard.locator('.cleanup-result')).toHaveCount(0)
  })

  test('切换工作流 ID 后旧预览失效', async ({ page }) => {
    await mockCommon(page)
    await page.route(`${API}/maintenance/workflow-chain`, (route) =>
      route.fulfill({
        json: ok({
          target: 'workflow_chain',
          workflow_id: 'wf-a',
          dry_run: true,
          cleaned: ['工作流 wf-a：将删除 7 条'],
          errors: [],
        }),
      }))
    await gotoMaintenance(page)

    const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
    await selectTarget(dbCard, '指定工作流全链清理')
    const wfInput = dbCard.locator('input[placeholder="粘贴工作流 ID"]')
    await wfInput.fill('wf-a')
    await dbCard.getByRole('button', { name: '预览清理' }).click()
    await expect(dbCard.locator('.cleanup-result')).toContainText('wf-a')

    await wfInput.fill('wf-b')
    await expect(dbCard.locator('.cleanup-result')).toHaveCount(0)

    const dialog = await openDangerAndCancel(page, dbCard)
    await expect(dialog).toContainText('工作流 wf-b')
    await expect(dialog).not.toContainText('wf-a')
    await expect(dialog).toContainText('尚未做过 dry-run 预览')
    await dialog.getByRole('button', { name: '取消' }).click()
  })

  test('后台任务进度可被读屏播报，成功后刷新状态与审计', async ({ page }) => {
    let statusCalls = 0
    let auditCalls = 0
    let pollCalls = 0
    await mockCommon(page, {
      statusHandler: (route) => {
        statusCalls += 1
        return route.fulfill({ json: ok(statusPayload) })
      },
    })
    await page.unroute(`${API}/audit-logs*`)
    await page.route(`${API}/audit-logs*`, (route) => {
      auditCalls += 1
      return route.fulfill({ json: auditPayload })
    })
    await page.route(`${API}/maintenance/database`, (route) => {
      const body = JSON.parse(route.request().postData() || '{}')
      if (body.dry_run) {
        return route.fulfill({
          json: ok({ target: 'old_playlogs', days: 30, dry_run: true, cleaned: ['播放日志：将删除 8 条'], errors: [] }),
        })
      }
      return route.fulfill({ json: taskRunning })
    })
    await page.route(`${API}/maintenance/tasks/**`, (route) => {
      pollCalls += 1
      return route.fulfill({ json: pollCalls < 2 ? taskRunning : taskSucceeded })
    })
    await gotoMaintenance(page)

    const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
    await selectTarget(dbCard, '旧播放日志')
    await dbCard.getByRole('button', { name: '预览清理' }).click()
    await expect(dbCard.locator('.cleanup-result')).toContainText('将删除 8 条')
    await dbCard.locator('.el-switch').click()
    await dbCard.getByRole('button', { name: /立即执行清理/ }).click()
    const dialog = page.locator('.el-message-box')
    await expect(dialog).toBeVisible()
    await dialog.getByRole('button', { name: '确认执行' }).click()

    const progress = page.locator('[data-guide="maintenance-task-progress"]')
    await expect(progress).toBeVisible({ timeout: 5000 })
    await expect(progress).toHaveAttribute('role', 'status')
    await expect(progress).toHaveAttribute('aria-label', /执行中.*旧播放日志/)
    await expect(progress).toHaveAttribute('aria-live', 'polite')

    await expect(progress).toHaveAttribute('aria-label', /已完成.*旧播放日志/, { timeout: 8000 })
    await expect(dbCard.locator('.cleanup-result')).toContainText('已删除 8 条')
    await expect.poll(() => statusCalls).toBeGreaterThanOrEqual(2)
    await expect.poll(() => auditCalls).toBeGreaterThanOrEqual(2)
  })

  test('1024：清理卡两列，危险按钮不越过卡片内容区，页面无横向溢出', async ({ page }) => {
    await mockCommon(page)
    await gotoMaintenance(page, 1024, 900)

    const grid = page.locator('.cleanup-section')
    const cols = await grid.evaluate((el) => getComputedStyle(el).gridTemplateColumns)
    expect(cols.split(' ')).toHaveLength(2)

    const cards = page.locator('.cleanup-section .cleanup-card')
    const first = await cards.nth(0).boundingBox()
    const second = await cards.nth(1).boundingBox()
    const third = await cards.nth(2).boundingBox()
    expect(first.width).toBeGreaterThan(350)
    expect(second.y).toBe(first.y)
    expect(third.y).toBeGreaterThan(first.y)

    const dbCard = cards.nth(1)
    await dbCard.locator('.el-switch').click()
    const danger = dbCard.getByRole('button', { name: /立即执行清理/ })
    const cardBox = await dbCard.boundingBox()
    const btnBox = await danger.boundingBox()
    expect(btnBox.width).toBeLessThanOrEqual(cardBox.width - 48 + 1)
    expect(btnBox.x + btnBox.width).toBeLessThanOrEqual(cardBox.x + cardBox.width - 16)

    const overflow = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }))
    expect(overflow.scrollWidth).toBeLessThanOrEqual(overflow.clientWidth)
  })

  test('1440：清理卡三列，目标文案与操作区不相互挤压', async ({ page }) => {
    await mockCommon(page)
    await gotoMaintenance(page, 1440, 900)

    const grid = page.locator('.cleanup-section')
    const cols = await grid.evaluate((el) => getComputedStyle(el).gridTemplateColumns)
    expect(cols.split(' ')).toHaveLength(3)

    const cards = page.locator('.cleanup-section .cleanup-card')
    await expect(cards).toHaveCount(3)
    const first = await cards.nth(0).boundingBox()
    const third = await cards.nth(2).boundingBox()
    expect(first.width).toBeGreaterThan(350)
    expect(third.y).toBe(first.y)

    const overflow = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }))
    expect(overflow.scrollWidth).toBeLessThanOrEqual(overflow.clientWidth)
  })
})
