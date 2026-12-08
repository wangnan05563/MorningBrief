import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * T03439：系统配置 →「用户管理」（后台账号）菜单与页面。
 *
 * 守四件 mock 里可判定的事：
 * 1. 菜单入口真实存在且能进页面，列表复用 ADMIN_ROLE 字典（不出现裸枚举）；
 * 2. 自己的账号不能重置口令/删除，编辑弹窗里角色与状态锁死（后端守卫的前端镜像）；
 * 3. 禁用确认必须说清会话边界（JWT 最长约 2 小时），不能承诺「立即下线」；
 * 4. 页面旁审计块只读 category=admin_user。
 */

const API = '**/admin/api/v1'
const ok = (data) => ({ code: 0, message: 'success', data })

const ACCOUNTS = [
  {
    id: 1,
    username: 'admin',
    nickname: '值班管理员',
    role: 'admin',
    status: 1,
    last_login_at: '2026-10-27T09:30:00',
    created_at: '2026-01-01T08:00:00',
    updated_at: null,
  },
  {
    id: 2,
    username: 'ops01',
    nickname: '夜班运营',
    role: 'operator',
    status: 1,
    last_login_at: null,
    created_at: '2026-05-06T10:00:00',
    updated_at: null,
  },
]

async function mockUsers(page, accounts = ACCOUNTS) {
  const calls = []
  // 用正则而非 glob：glob 的 `*` 不跨 `/`，`/auth/users*` 匹配不到 `/auth/users/2`，
  // PUT/DELETE 会漏到 beforeEach 的兜底路由，导致「提交了但没记录」的假象。
  await page.route(/\/admin\/api\/v1\/auth\/users(\/|\?|$)/, async (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const method = req.method()
    if (method === 'GET') {
      const keyword = url.searchParams.get('keyword') || ''
      const pageNo = Number(url.searchParams.get('page') || 1)
      const size = Number(url.searchParams.get('size') || 20)
      const filtered = accounts.filter(
        (a) => !keyword || a.username.includes(keyword) || (a.nickname || '').includes(keyword),
      )
      const start = (pageNo - 1) * size
      const list = filtered.slice(start, start + size)
      calls.push({ method, query: url.searchParams.toString() })
      return route.fulfill({
        json: ok({ list, total: filtered.length, page: pageNo, size }),
      })
    }
    const body = req.postDataJSON()
    calls.push({ method, path: url.pathname, body })
    return route.fulfill({ json: ok({ ...ACCOUNTS[0], ...body }) })
  })
  return calls
}

async function mockAudit(page) {
  const asked = []
  await page.route(`${API}/audit-logs*`, (route) => {
    asked.push(new URL(route.request().url()).searchParams.get('category'))
    return route.fulfill({
      json: ok({
        items: [
          {
            id: 1,
            category: 'admin_user',
            action: 'create',
            target: 'ops01',
            operator: 'admin',
            detail: { role: 'operator', reason: '新增夜班' },
            created_at: '2026-10-27T10:00:00',
          },
        ],
        total: 1,
        page: 1,
        page_size: 5,
      }),
    })
  })
  return asked
}

// 首次访问 Vite 冷启动可能超过默认 5s；先把壳层等出来再断言业务。
// Windows + 冷缓存下路由编译可能接近 2 分钟，commit 后等壳层，避免 page.goto 卡在 load 直接超时。
async function openUsers(page) {
  await page.goto('/system/users', { waitUntil: 'commit' })
  await expect(page.locator('.sidebar')).toBeVisible({ timeout: 90000 })
}

test.describe('后台账号管理（T03439）', () => {
  test.describe.configure({ timeout: 180000 })
  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
    // 兜底：Layout 挂载时的版本检查等旁路请求若落到真后端并拿到 401，
    // 拦截器会清本地态把人踢回登录页，页面用例就测不到本页。具体接口随后覆盖。
    await page.route(`${API}/**`, (route) => route.fulfill({ json: ok({}) }))
  })

  test('菜单入口可达，列表用字典文案而非裸枚举', async ({ page }) => {
    await mockUsers(page)
    await mockAudit(page)

    await openUsers(page)
    await expect(page.locator('.sidebar').getByText('用户管理')).toBeVisible()

    const adminRow = page.locator('tr', { hasText: 'admin' })
    const opsRow = page.locator('tr', { hasText: 'ops01' })
    await expect(adminRow).toContainText('管理员')
    await expect(adminRow).toContainText('当前登录')
    await expect(opsRow).toContainText('运营')
    await expect(opsRow).toContainText('启用')
    await expect(page.locator('body')).not.toContainText('role=')
  })

  test('新增账号提交用户名/角色/初始口令与原因', async ({ page }) => {
    const calls = await mockUsers(page)
    await mockAudit(page)

    await openUsers(page)
    await page.getByRole('button', { name: '新增账号' }).click()
    const dialog = page.locator('.el-dialog', { hasText: '新增后台账号' })
    await dialog.getByPlaceholder('3-32 位字母、数字或下划线').fill('reviewer_1')
    await dialog.getByPlaceholder('用于列表与审计展示（可选）').fill('审核一号')
    await dialog.locator('input[autocomplete="new-password"]').fill('Init-Pass-123')
    await dialog.getByLabel('备注 / 原因（可选，会写入审计）').fill('新增夜班审核')
    await dialog.getByRole('button', { name: '创建' }).click()

    await expect.poll(() => calls.filter((c) => c.method === 'POST').length).toBe(1)
    const posted = calls.find((c) => c.method === 'POST')
    expect(posted.body).toEqual({
      username: 'reviewer_1',
      nickname: '审核一号',
      role: 'operator',
      password: 'Init-Pass-123',
      reason: '新增夜班审核',
    })
  })

  test('自己的账号：重置/禁用/删除不可点，编辑弹窗锁死角色与状态', async ({ page }) => {
    await mockUsers(page)
    await mockAudit(page)

    await openUsers(page)
    const adminRow = page.locator('tr', { hasText: 'admin' })
    await expect(adminRow.getByRole('button', { name: '重置口令' })).toBeDisabled()
    await expect(adminRow.getByRole('button', { name: '禁用' })).toBeDisabled()
    await expect(adminRow.getByRole('button', { name: '删除' })).toBeDisabled()

    await adminRow.getByRole('button', { name: '编辑' }).click()
    const dialog = page.locator('.el-dialog', { hasText: '编辑账号「admin」' })
    // EP 2.14 把 is-disabled 放在 el-select 的 wrapper 上，不是根节点
    await expect(dialog.locator('.el-select__wrapper')).toHaveClass(/is-disabled/)
    await expect(dialog.locator('.el-switch')).toHaveClass(/is-disabled/)
    await expect(dialog.getByText('不能修改自己的角色')).toBeVisible()
    await expect(dialog.getByText('不能禁用当前登录的账号')).toBeVisible()
  })

  test('禁用确认说清会话边界，并提交 status=0，同页审计自动刷新', async ({ page }) => {
    const calls = await mockUsers(page)
    const asked = await mockAudit(page)

    await openUsers(page)
    await page.locator('tr', { hasText: 'ops01' }).getByRole('button', { name: '禁用' }).click()

    const box = page.locator('.el-message-box')
    await expect(box).toContainText('约 2 小时')
    await expect(box).not.toContainText('立即下线')
    await box.getByRole('button', { name: '确认禁用' }).click()

    await expect.poll(() => calls.filter((c) => c.method === 'PUT').length).toBe(1)
    const put = calls.find((c) => c.method === 'PUT')
    expect(put.path).toMatch(/\/auth\/users\/2$/)
    expect(put.body).toMatchObject({ status: 0 })
    // 操作完成后同页审计块要自动重新拉取，不能等用户手动点刷新
    await expect.poll(() => asked.length).toBeGreaterThanOrEqual(2)
  })

  test('搜索框与表格有可访问名称，行内按钮带账号上下文', async ({ page }) => {
    await mockUsers(page)
    await mockAudit(page)

    await openUsers(page)
    await expect(page.locator('.el-table__body-wrapper tbody tr').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByLabel('搜索用户名或昵称')).toBeVisible()
    expect(await page.locator('table[aria-label="后台账号列表"]').count()).toBeGreaterThan(0)
    expect(await page.locator('section[role="region"][aria-labelledby="admin-users-list-title"]').count()).toBe(1)
    expect(await page.locator('section[role="region"][aria-label="最近账号变更审计"]').count()).toBe(1)

    const adminRow = page.locator('tr', { hasText: 'admin' })
    const opsRow = page.locator('tr', { hasText: 'ops01' })
    await expect(adminRow.getByRole('button', { name: '禁用账号 admin' })).toBeDisabled()
    await expect(opsRow.getByRole('button', { name: '禁用账号 ops01' })).toBeEnabled()
    await expect(opsRow.getByRole('button', { name: '删除账号 ops01' })).toBeEnabled()
  })

  test('空列表给出新增入口', async ({ page }) => {
    await mockUsers(page, [])
    await mockAudit(page)

    await openUsers(page)
    const empty = page.locator('[data-guide="admin-users-empty"]')
    await expect(empty).toContainText('还没有后台账号')
    await empty.getByRole('button', { name: '新增账号' }).click()
    await expect(page.locator('.el-dialog')).toContainText('新增后台账号')
  })

  test('搜索无结果说清是筛选结果，并能清空恢复列表', async ({ page }) => {
    await mockUsers(page)
    await mockAudit(page)

    await openUsers(page)
    await page.getByPlaceholder('搜索用户名 / 昵称').fill('no_such_user')
    await page.getByRole('button', { name: '查询' }).click()

    const empty = page.locator('[data-guide="admin-users-empty"]')
    await expect(empty).toContainText('没有找到匹配的账号')
    await empty.getByRole('button', { name: '清空搜索' }).click()
    await expect(page.locator('tr', { hasText: 'ops01' })).toBeVisible()
  })

  test('刷新失败保留旧表并锁操作，错误条不再承诺不存在的「下方数据」', async ({ page }) => {
    let getCount = 0
    await page.route(/\/admin\/api\/v1\/auth\/users(\/|\?|$)/, (route) => {
      if (route.request().method() !== 'GET') return route.fulfill({ json: ok(ACCOUNTS[0]) })
      getCount += 1
      if (getCount === 1) {
        return route.fulfill({ json: ok({ list: ACCOUNTS, total: ACCOUNTS.length, page: 1, size: 20 }) })
      }
      return route.fulfill({
        status: 500,
        json: { code: 500, message: '刷新失败（模拟）' },
      })
    })
    await mockAudit(page)

    await openUsers(page)
    await expect(page.locator('tr', { hasText: 'ops01' })).toBeVisible()
    await page.getByRole('button', { name: '查询' }).click()

    await expect(page.locator('.list-load-error')).toContainText('账号列表加载失败')
    await expect(page.getByText('下方为上次成功加载的数据，可能已过期。')).toBeVisible()
    await expect(page.locator('tr', { hasText: 'ops01' })).toBeVisible()
    await expect(
      page.locator('tr', { hasText: 'ops01' }).getByRole('button', { name: '编辑' }),
    ).toBeDisabled()
  })

  test('超过一页时显示分页并按 page/size 拉取，不再静默截断', async ({ page }) => {
    const many = Array.from({ length: 120 }, (_, i) => ({
      ...ACCOUNTS[1],
      id: i + 1,
      username: `team_${String(i + 1).padStart(3, '0')}`,
      nickname: `成员 ${i + 1}`,
    }))
    const calls = await mockUsers(page, many)
    await mockAudit(page)

    await openUsers(page)
    await expect(page.getByText('共 120 个账号')).toBeVisible()
    await expect(page.locator('.el-table__body-wrapper tbody tr')).toHaveCount(20)
    await expect(page.locator('.el-pager li.number')).toHaveCount(6)

    await page.locator('.el-pager li.number').filter({ hasText: '2' }).click()
    await expect(page.locator('tr', { hasText: 'team_021' })).toBeVisible()

    const lastGet = calls.filter((c) => c.method === 'GET').at(-1)
    expect(lastGet.query).toContain('page=2')
    expect(lastGet.query).toContain('size=20')

    // 分页尺寸可选：切到 50 条/页后回到第 1 页，不能再截断在 20 条
    await page.locator('.el-pagination .el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '50' }).click()
    await expect(page.locator('.el-table__body-wrapper tbody tr')).toHaveCount(50)
    await expect(page.locator('.el-pager li.number')).toHaveCount(3)
    await expect(page.locator('tr', { hasText: 'team_001' })).toBeVisible()

    const sized = calls.filter((c) => c.method === 'GET').at(-1)
    expect(sized.query).toContain('page=1')
    expect(sized.query).toContain('size=50')
  })

  test('审计块只读 category=admin_user', async ({ page }) => {
    await mockUsers(page)
    const asked = await mockAudit(page)

    await openUsers(page)
    const block = page.locator('[data-guide="admin-user-audit"]')
    await expect(block).toContainText('create · ops01')
    await expect(block).toContainText('reason=新增夜班')
    expect(asked.length).toBeGreaterThanOrEqual(1)
    expect(asked.every((c) => c === 'admin_user')).toBe(true)
  })
})
