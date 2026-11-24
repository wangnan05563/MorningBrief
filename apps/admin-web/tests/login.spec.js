import { test, expect } from '@playwright/test'
import {
  loginSuccessResponse,
  loginFailResponse,
  reviewListResponse,
} from './helpers/mock'

/**
 * 登录流程 E2E 测试
 *
 * 覆盖：
 * - 页面元素展示
 * - 表单校验
 * - 成功跳转
 * - 失败提示
 */
test.describe('登录流程', () => {
  // vite 首次按需编译路由组件可能耗时 15-25s：真要放宽就写在具体断言上（{ timeout: N }）；
  // test.use({ expect: { timeout } }) 在 Playwright 1.61 是空选项，会被静默忽略（T02778）

  test.beforeEach(async ({ page }) => {
    // 覆盖 document.hidden/visibilityState，确保 axios 拦截器不会跳过 ElMessage
    // axios 拦截器在页面不可见时静默丢弃 ElMessage，headless 下可能被判定为 hidden
    await page.addInitScript(() => {
      Object.defineProperty(document, 'hidden', { get: () => false, configurable: true })
      Object.defineProperty(document, 'visibilityState', { get: () => 'visible', configurable: true })
    })
    // 本文件只验证登录页 UI 契约，登录响应由 mock 提供；但生产构建预览会真实请求
    // 8000（本地后端在跑时 401 会把页面踢回登录页）。先兜一层 admin API 空响应，
    // 后面注册的 login/reviews 精确 mock 优先级更高，仍由它们决定业务数据。
    await page.route('**/admin/api/v1/**', async (route) => {
      await route.fulfill({ json: {} })
    })
    // mock 登录成功响应：默认返回成功，单条用例可覆盖为失败
    await page.route('**/admin/api/v1/auth/login', async (route) => {
      await route.fulfill({ json: loginSuccessResponse })
    })
    // mock 审核列表：登录成功后跳转 /review，需要列表数据避免空页面
    await page.route('**/admin/api/v1/reviews*', async (route) => {
      await route.fulfill({ json: reviewListResponse })
    })
  })

  test('登录页显示标题和表单', async ({ page }) => {
    await page.goto('/login')

    // 标题（显式超时避免 vite 首次编译延迟导致 flaky）
    // Login.vue 标题为 "MorningBrief"，副标题为 "智能新闻播客运营平台"
    await expect(page.locator('.login-title')).toHaveText('MorningBrief', { timeout: 30000 })
    // 用户名/密码输入框存在
    await expect(page.getByPlaceholder('请输入用户名')).toBeVisible({ timeout: 30000 })
    await expect(page.getByPlaceholder('请输入密码')).toBeVisible({ timeout: 30000 })
    // 登录按钮存在
    await expect(page.getByRole('button', { name: '登录' })).toBeVisible({ timeout: 30000 })
  })

  test('空表单提交显示校验错误', async ({ page }) => {
    await page.goto('/login')

    // 直接点击登录，触发 required 校验
    await page.getByRole('button', { name: '登录' }).click()

    // Element Plus 表单校验提示在 DOM 中渲染
    await expect(page.getByText('请输入用户名')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('请输入密码')).toBeVisible({ timeout: 30000 })
  })

  test('正确凭据登录跳转审核页', async ({ page }) => {
    await page.goto('/login')

    await page.getByPlaceholder('请输入用户名').fill('admin')
    await page.getByPlaceholder('请输入密码').fill('admin123')
    await page.getByRole('button', { name: '登录' }).click()

    // SPA 导航：等待审核页 tab 出现表示页面已渲染完成
    // 不使用 waitForURL，避免 vite 首次编译期间 socket 连接问题
    await expect(page.getByRole('tab', { name: '待审核' })).toBeVisible({ timeout: 30000 })
    await expect(page).toHaveURL(/\/review$/)
    // 登录态断言：NFR-M103 起 token 存 HttpOnly Cookie（JS 不可读），localStorage 仅存
    // role/username 作为已登录代理态（路由守卫即按此判定），不再断言 admin_token
    const loginState = await page.evaluate(() => ({
      role: window.localStorage.getItem('admin_role'),
      username: window.localStorage.getItem('admin_username'),
    }))
    expect(loginState.role).toBe('admin')
    expect(loginState.username).toBe('admin')
  })

  test('错误凭据在页面上常驻显示原因并聚焦密码框', async ({ page }) => {
    // 覆盖默认 mock：本次返回业务错误
    await page.route('**/admin/api/v1/auth/login', async (route) => {
      await route.fulfill({ json: loginFailResponse })
    })

    await page.goto('/login')

    await page.getByPlaceholder('请输入用户名').fill('wrong')
    await page.getByPlaceholder('请输入密码').fill('wrong')
    await page.getByRole('button', { name: '登录' }).click()

    // T02498（FR-UX-304）：登录请求改为 silent，原因由登录页常驻横幅给出而非三秒即散的 toast
    const banner = page.locator('[data-testid="login-error"]')
    await expect(banner).toBeVisible({ timeout: 30000 })
    await expect(banner).toContainText('用户名或密码错误')
    await expect(page.locator('.el-message')).toHaveCount(0)
    // 仍停留在登录页，且输入内容未被清空（否则用户要重新敲一遍账号）
    await expect(page).toHaveURL(/\/login/)
    await expect(page.getByPlaceholder('请输入用户名')).toHaveValue('wrong')
    await expect(page.getByPlaceholder('请输入密码')).toHaveValue('wrong')
    // 焦点落在密码框：错的通常是密码，直接改即可回车重试
    await expect(page.getByPlaceholder('请输入密码')).toBeFocused()
  })
})
