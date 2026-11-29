import { test, expect } from '@playwright/test'
import {
  setLoginState,
  channelsListResponse,
  channelCreateSuccessResponse,
  queueActionSuccessResponse,
} from './helpers/mock'

/**
 * 频道管理页 E2E 测试
 *
 * 覆盖 SRS 10.2 要求：
 * - 列表加载
 * - 新增频道（含表单校验）
 * - 编辑频道
 * - 删除频道（含二次确认）
 * - 启用/停用切换
 * - RBAC：operator 无增删改按钮
 */
test.describe('频道管理', () => {
  // vite 首次按需编译路由组件可能耗时 15-25s：真要放宽就写在具体断言上（{ timeout: N }）；
  // test.use({ expect: { timeout } }) 在 Playwright 1.61 是空选项，会被静默忽略（T02778）

  test.beforeEach(async ({ page }) => {
    // 路由 history base 是 /news/，且认证已迁移到 HttpOnly Cookie；先用兜底路由挡住其它 API 的 401 跳登录
    await page.route('**/admin/api/v1/**', (route) =>
      route.fulfill({ json: { code: 0, message: 'success', data: { total: 0, list: [], items: [] } } }),
    )
    // 频道列表 + 单频道操作：glob 的 * 不匹配 /，需用 ** 覆盖子路径
    // GET /channels          → 列表
    // POST /channels         → 新增
    // PUT /channels/{id}     → 编辑/切换
    // DELETE /channels/{id}  → 删除
    await page.route('**/admin/api/v1/channels**', async (route) => {
      const method = route.request().method()
      if (method === 'GET') {
        await route.fulfill({ json: channelsListResponse })
      } else {
        await route.fulfill({ json: channelCreateSuccessResponse })
      }
    })
  })

  test('列表加载显示频道', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    await expect(page.getByText('频道管理').first()).toBeVisible({ timeout: 30000 })
    // 表格应展示 mock 数据
    await expect(page.getByText('科技频道')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('财经频道')).toBeVisible({ timeout: 30000 })
  })

  test('admin 显示新增按钮', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    await expect(page.getByRole('button', { name: '新增频道' })).toBeVisible({ timeout: 30000 })
  })

  test('operator 无新增与操作按钮', async ({ page }) => {
    await setLoginState(page, 'operator')
    await page.goto('/news/channels')

    // operator 不应看到新增按钮
    await expect(page.getByRole('button', { name: '新增频道' })).toHaveCount(0, { timeout: 30000 })
    // 也不应看到编辑/删除按钮
    await expect(page.getByRole('button', { name: '编辑' })).toHaveCount(0, { timeout: 30000 })
    await expect(page.getByRole('button', { name: '删除' })).toHaveCount(0, { timeout: 30000 })
  })

  test('新增频道表单校验', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    await page.getByRole('button', { name: '新增频道' }).click()

    // 弹窗显示
    await expect(page.locator('.el-dialog').filter({ hasText: '新增频道' })).toBeVisible({ timeout: 30000 })

    // 直接点确认，触发 required 校验
    await page.getByRole('button', { name: '确认' }).click()
    // Element Plus 表单校验提示
    await expect(page.getByText('请输入频道名称')).toBeVisible({ timeout: 30000 })
  })

  test('新增频道成功', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    await page.getByRole('button', { name: '新增频道' }).click()
    await expect(page.locator('.el-dialog').filter({ hasText: '新增频道' })).toBeVisible({ timeout: 30000 })

    // 填写表单
    await page.getByPlaceholder('请输入频道名称').fill('体育频道')
    await page.getByPlaceholder('频道描述（选填）').fill('体育赛事')

    // 捕获 POST 请求
    const createRequest = page.waitForRequest(
      (req) => req.url().includes('/channels') && req.method() === 'POST'
    )
    await page.getByRole('button', { name: '确认' }).click()
    const request = await createRequest
    const body = JSON.parse(request.postData())
    expect(body.name).toBe('体育频道')
    expect(body.description).toBe('体育赛事')

    // 成功提示（后端代码实际消息为"已创建"）
    await expect(page.locator('.el-message').getByText('已创建')).toBeVisible({ timeout: 30000 })
  })

  test('编辑频道预填数据', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    // 点击第一行的编辑按钮
    await page.getByRole('button', { name: '编辑' }).first().click()

    // 弹窗标题应为"编辑频道"
    await expect(page.locator('.el-dialog').filter({ hasText: '编辑频道' })).toBeVisible({ timeout: 30000 })
    // 名称应预填"科技频道"
    await expect(page.getByPlaceholder('请输入频道名称')).toHaveValue('科技频道', { timeout: 30000 })
  })

  test('删除频道二次确认', async ({ page }) => {
    // T02490 后删除要先取影响面预览，且必须逐字输入频道名才放行
    await page.route('**/admin/api/v1/channels/1/delete-preview', (route) =>
      route.fulfill({
        json: {
          code: 0,
          message: 'success',
          data: { channel_id: 1, channel_name: '科技频道', book_pool_items: 3, materials: 10, workflows: 1 },
        },
      })
    )
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    // 等待表格加载完成
    await expect(page.getByText('科技频道')).toBeVisible({ timeout: 30000 })

    // 点击删除
    await page.getByRole('button', { name: '删除' }).first().click()

    // ElMessageBox 危险操作确认：正文含动作+对象+影响条数
    const box = page.locator('.el-message-box')
    await expect(box.getByText('删除频道：频道「科技频道」')).toBeVisible({ timeout: 30000 })
    await expect(box.getByText('书单 3 本 / 素材 10 条 / 工作流 1 条')).toBeVisible()
    await box.locator('input').fill('科技频道')
    // 确认按钮文本为"确认删除"（handleDelete 中 confirmLabel 指定）
    await box.getByRole('button', { name: '确认删除' }).click()

    // 成功提示（前端固定文案）
    await expect(page.locator('.el-message').getByText('已删除').first()).toBeVisible({ timeout: 30000 })
  })

  test('快速切换期间该行开关禁用，不会并发写两次状态', async ({ page }) => {
    await setLoginState(page, 'admin')

    let putCount = 0
    let releaseFirst
    const firstPutHeld = new Promise((resolve) => {
      releaseFirst = resolve
    })
    // 后注册的路由优先：把 id=1 的 PUT 挂起，观察 pending 期间 UI。
    await page.route('**/admin/api/v1/channels/1', async (route) => {
      if (route.request().method() !== 'PUT') return route.fallback()
      putCount += 1
      await firstPutHeld
      return route.fulfill({
        json: { code: 0, message: 'success', data: { id: 1, is_active: 0 } },
      })
    })

    await page.goto('/news/channels')
    await expect(page.getByText('科技频道')).toBeVisible({ timeout: 30000 })
    const rowSwitch = page.locator('.el-switch').first()
    await expect(rowSwitch).toBeEnabled()
    await rowSwitch.click()

    // 请求在途：开关立即禁用（行级 pending），不允许第二次状态写。
    // Element Plus 用 .is-disabled 表达禁用，不写原生 disabled 属性。
    await expect(rowSwitch).toHaveClass(/is-disabled/)
    await page.waitForTimeout(300)
    expect(putCount).toBe(1)

    releaseFirst()
    await expect(rowSwitch).not.toHaveClass(/is-disabled/)
    await expect(page.locator('.el-message').getByText('已禁用').first()).toBeVisible({ timeout: 30000 })
    expect(putCount).toBe(1)
  })

  test('启用/停用切换', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    // 等待表格加载完成
    await expect(page.getByText('科技频道')).toBeVisible({ timeout: 30000 })

    // 捕获 PUT 请求验证切换被触发（比消息提示更稳定）
    const toggleRequest = page.waitForRequest(
      (req) => req.url().includes('/channels/') && req.method() === 'PUT'
    )

    // 点击第一个 switch
    await page.locator('.el-switch').first().click()

    const request = await toggleRequest
    const body = JSON.parse(request.postData())
    // 验证请求体含 is_active 字段
    expect(body).toHaveProperty('is_active')

    // 成功提示（用 first 避免匹配到前序测试残留的 el-message）
    await expect(page.locator('.el-message').getByText(/已禁用|已启用/).first()).toBeVisible({ timeout: 30000 })
  })

  // T00732 编辑弹窗布局重构：20+ 字段按语义拆 4 页签，防止回退为单页长滚动
  test('编辑弹窗按 4 页签分组展示', async ({ page }) => {
    await setLoginState(page, 'admin')
    await page.goto('/news/channels')

    await expect(page.getByText('科技频道')).toBeVisible({ timeout: 30000 })
    await page.getByRole('button', { name: '编辑' }).first().click()
    const dlg = page.locator('.el-dialog').filter({ hasText: '编辑频道' })
    await expect(dlg).toBeVisible({ timeout: 30000 })

    // 4 个页签齐备
    for (const t of ['基础信息', '采集与选题', '提示词与合规', '音频与 BGM']) {
      await expect(dlg.locator('.el-tabs__item').filter({ hasText: t })).toBeVisible()
    }

    // 默认页签=基础信息：核心字段可见，其他页签字段隐藏（el-tabs 非懒渲染，display:none）
    await expect(dlg.getByText('频道类型', { exact: true })).toBeVisible()
    await expect(dlg.getByText('BGM 文件', { exact: true })).toBeHidden()
    await expect(dlg.getByText('RSS 源', { exact: true })).toBeHidden()

    // 切「音频与 BGM」：BGM 字段可见、基础字段隐藏
    await dlg.locator('.el-tabs__item').filter({ hasText: '音频与 BGM' }).click()
    await expect(dlg.getByText('BGM 文件', { exact: true })).toBeVisible()
    await expect(dlg.getByText('频道类型', { exact: true })).toBeHidden()

    // 切「提示词与合规」：提示词折叠面板与合规字段同页签
    await dlg.locator('.el-tabs__item').filter({ hasText: '提示词与合规' }).click()
    await expect(dlg.getByText('敏感词约束（constraint）')).toBeVisible()
    await expect(dlg.getByText('风险提示', { exact: true })).toBeVisible()

    // 切「采集与选题」：数据源分区在
    await dlg.locator('.el-tabs__item').filter({ hasText: '采集与选题' }).click()
    await expect(dlg.getByText('RSS 源', { exact: true })).toBeVisible()
    await expect(dlg.getByText('讲书稿模式', { exact: true })).toBeVisible()
  })
})
