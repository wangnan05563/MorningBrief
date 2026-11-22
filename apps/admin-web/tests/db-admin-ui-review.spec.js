import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 数据库维护页 UI 质量门禁
 *
 * 覆盖本轮真实评审里确认的问题：纯图标工具栏、危险色对比度、表项键盘不可达、
 * 页面标题/搜索框名称缺失、1024 宽表横向滚动条不可见、空态文案矛盾、
 * 切表时 rows 失败导致旧数据配新列、布尔列 1/0 显示成关闭，以及导入/删除确认门禁。
 *
 * 所有写操作只打 route mock，不碰本机真实 news.db。
 */

const NAV_TIMEOUT = 30000
const ok = (data) => ({ code: 0, message: 'success', data })

const baseSchema = {
  columns: [
    { name: 'id', type: 'INTEGER', primary_key: true, sensitive: false, nullable: false },
    { name: 'config_key', type: 'VARCHAR(64)', primary_key: false, sensitive: false, nullable: false },
    { name: 'config_value', type: 'TEXT', primary_key: false, sensitive: true, nullable: true },
    { name: 'enabled', type: 'BOOLEAN', primary_key: false, sensitive: false, nullable: false },
    { name: 'description', type: 'VARCHAR(256)', primary_key: false, sensitive: false, nullable: true },
    { name: 'updated_at', type: 'DATETIME', primary_key: false, sensitive: false, nullable: true, auto_maintained: true },
  ],
}

const baseRows = {
  rows: [
    { id: 1, config_key: 'notify_admin_webhook', config_value: '***', enabled: 1, description: '管理员通知', updated_at: '2026-11-20T09:00:00' },
    { id: 2, config_key: 'llm_preset_configs', config_value: '***', enabled: 1, description: '大模型预设', updated_at: '2026-11-20T09:30:00' },
  ],
  total: 2,
}

const tables = [
  { name: 'ai_config', label: 'AI 配置', rows: 2 },
  { name: 'workflow', label: '工作流', rows: 8 },
]

async function installCommonRoutes(page) {
  // 先注册兜底，后注册的具体 route 优先；未列出的后台接口一律成功，避免穿透到真实后端。
  await page.route('**/admin/api/v1/**', (route) => route.fulfill({ json: ok({}) }))
  await page.route('**/admin/api/v1/about/check-update', (route) =>
    route.fulfill({ json: ok({ has_update: false, latest_version: '', download_url: '' }) }))
  await page.route('**/admin/api/v1/db-admin/audit-log*', (route) =>
    route.fulfill({ json: ok({ items: [], total: 0 }) }))
}

async function openDbAdmin(page, { routeTables = tables } = {}) {
  await installCommonRoutes(page)
  await page.route('**/admin/api/v1/db-admin/tables', (route) =>
    route.fulfill({ json: ok(routeTables) }))
  await page.route(/\/db-admin\/tables\/[^/]+\/schema$/, (route) =>
    route.fulfill({ json: ok(baseSchema) }))
  await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) =>
    route.fulfill({ json: ok(baseRows) }))
  await setLoginState(page, 'admin')
  await page.goto('/db-admin')
  await expect(page.locator('[data-guide="db-admin-page"]')).toBeVisible({ timeout: NAV_TIMEOUT })
  if (routeTables.length) {
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(2, { timeout: NAV_TIMEOUT })
  }
}

function contrastRatio(fg, bg) {
  const rgb = (s) => (String(s).match(/\d+/g) || []).slice(0, 3).map(Number)
  const a = rgb(fg)
  const b = rgb(bg)
  if (a.length < 3 || b.length < 3) return 0
  const lum = (v) => {
    const c = v.map((x) => {
      const y = x / 255
      return y <= 0.03928 ? y / 12.92 : ((y + 0.055) / 1.055) ** 2.4
    })
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]
  }
  const l1 = lum(a)
  const l2 = lum(b)
  return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)
}

test.describe('数据库维护 · UI 质量门禁', () => {
  test('页面结构、搜索框名称与工具栏动作文字可见', async ({ page }) => {
    await openDbAdmin(page)

    await expect(page.locator('h1')).toHaveText('数据库维护')
    await expect(page.locator('h2')).toHaveText('AI 配置')
    await expect(page.getByRole('region', { name: '数据库维护' })).toBeVisible()

    await expect(page.locator('.table-search input')).toHaveAttribute('aria-label', '搜索数据表')
    await expect(page.locator('.search-input input')).toHaveAttribute('aria-label', '搜索当前表数据')

    const toolbar = page.locator('.toolbar-right')
    for (const name of ['新增', '导出', '导入', '表结构', '审计日志', '刷新']) {
      await expect(toolbar.getByRole('button', { name, exact: true })).toContainText(name === '审计日志' ? '审计' : name)
    }
    await expect(toolbar.getByRole('button').first()).toHaveText('新增')
    await expect(toolbar.getByRole('button', { name: /批量删除 \(0\)/ })).toContainText('批量删除')
  })

  test('行操作文字可见、点击目标不小于 24px 且删除色达到正文对比度', async ({ page }) => {
    await openDbAdmin(page)
    const row = page.locator('.data-table .el-table__row').first()
    const edit = row.getByRole('button', { name: '编辑' })
    const del = row.getByRole('button', { name: '删除' })

    await expect(edit).toContainText('编辑')
    await expect(del).toContainText('删除')
    for (const btn of [edit, del]) {
      const box = await btn.boundingBox()
      expect(box.width).toBeGreaterThanOrEqual(24)
      expect(box.height).toBeGreaterThanOrEqual(24)
    }

    const colors = await del.evaluate((el) => {
      const style = getComputedStyle(el)
      let node = el
      let bg = 'rgb(255,255,255)'
      while (node) {
        const c = getComputedStyle(node).backgroundColor
        if (c && c !== 'rgba(0, 0, 0, 0)' && c !== 'transparent') { bg = c; break }
        node = node.parentElement
      }
      return { fg: style.color, bg }
    })
    expect(contrastRatio(colors.fg, colors.bg)).toBeGreaterThanOrEqual(4.5)
  })

  test('表清单是原生按钮，键盘 Enter 可切换并更新 aria-current', async ({ page }) => {
    await openDbAdmin(page)
    const ai = page.locator('.table-item').filter({ hasText: 'AI 配置' })
    const wf = page.locator('.table-item').filter({ hasText: '工作流' })

    await expect(ai).toHaveJSProperty('tagName', 'BUTTON')
    await expect(ai).toHaveAttribute('aria-current', 'true')

    await page.route('**/admin/api/v1/db-admin/tables/workflow/schema', (route) =>
      route.fulfill({ json: ok(baseSchema) }))
    await page.route('**/admin/api/v1/db-admin/tables/workflow/rows*', (route) =>
      route.fulfill({ json: ok({ rows: [{ id: 9, config_key: 'wf_key', config_value: '***', enabled: 1, description: '工作流', updated_at: '2026-11-20T10:00:00' }], total: 1 }) }))

    await wf.focus()
    await wf.press('Enter')
    await expect(page.locator('h2')).toHaveText('工作流')
    await expect(wf).toHaveAttribute('aria-current', 'true')
    await expect(ai).not.toHaveAttribute('aria-current', 'true')
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(1, { timeout: NAV_TIMEOUT })
  })

  test('1024 宽表显示可用横向滚动条，滚动后固定操作列仍可操作', async ({ page }) => {
    const wideSchema = {
      columns: Array.from({ length: 12 }, (_, i) => ({
        name: i === 0 ? 'id' : `column_${i}`,
        type: i === 0 ? 'INTEGER' : 'VARCHAR(128)',
        primary_key: i === 0,
        sensitive: false,
        nullable: i === 0 ? false : true,
      })),
    }
    await page.setViewportSize({ width: 1024, height: 900 })
    await installCommonRoutes(page)
    await page.route('**/admin/api/v1/db-admin/tables', (route) => route.fulfill({ json: ok([tables[0]]) }))
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/schema', (route) => route.fulfill({ json: ok(wideSchema) }))
    await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) =>
      route.fulfill({ json: ok({ rows: [{ id: 1 }], total: 1 }) }))
    await setLoginState(page, 'admin')
    await page.goto('/db-admin')
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(1, { timeout: NAV_TIMEOUT })
    await page.waitForTimeout(500)

    const scroller = page.locator('.data-table .el-scrollbar__wrap').first()
    const bar = page.locator('.data-table .el-scrollbar__bar.is-horizontal')
    await expect(bar).toBeVisible()
    const sizes = await scroller.evaluate((el) => ({ sw: el.scrollWidth, cw: el.clientWidth }))
    expect(sizes.sw).toBeGreaterThan(sizes.cw)

    await scroller.evaluate((el) => { el.scrollLeft = 500 })
    await expect.poll(() => scroller.evaluate((el) => el.scrollLeft)).toBeGreaterThan(0)
    await expect(page.locator('.data-table .el-table__row').first().getByRole('button', { name: '编辑' })).toBeVisible()
  })

  test('行搜索携带 search 参数，翻页从 offset=50 取下一页', async ({ page }) => {
    const seen = []
    await installCommonRoutes(page)
    await page.route('**/admin/api/v1/db-admin/tables', (route) =>
      route.fulfill({ json: ok([tables[0]]) }))
    await page.route(/\/db-admin\/tables\/[^/]+\/schema$/, (route) =>
      route.fulfill({ json: ok(baseSchema) }))
    await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) => {
      const url = new URL(route.request().url())
      seen.push(url.search)
      const search = url.searchParams.get('search')
      const offset = Number(url.searchParams.get('offset') || 0)
      if (search === 'beta') {
        return route.fulfill({ json: ok({ rows: [{ id: 2, config_key: 'beta', enabled: 0 }], total: 1 }) })
      }
      if (offset === 50) {
        return route.fulfill({ json: ok({ rows: [{ id: 51, config_key: 'page-two', enabled: 1 }], total: 60 }) })
      }
      return route.fulfill({ json: ok({ rows: [{ id: 1, config_key: 'alpha', enabled: 1 }], total: 60 }) })
    })
    await setLoginState(page, 'admin')
    await page.goto('/db-admin')
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(1, { timeout: NAV_TIMEOUT })
    await expect(page.locator('.pagination')).toContainText('共 60 条')

    const search = page.locator('.search-input input')
    await search.fill('beta')
    await expect(page.locator('.data-table .el-table__row').first()).toContainText('beta')
    await expect(page.locator('.pagination')).toContainText('共 1 条')
    expect(seen.some((q) => q.includes('search=beta'))).toBe(true)

    await search.fill('')
    await expect(page.locator('.pagination')).toContainText('共 60 条')
    const nextPageRequest = page.waitForRequest((req) =>
      req.url().includes('/rows') && req.url().includes('offset=50'))
    await page.locator('.el-pager li.number').filter({ hasText: '2' }).click()
    await nextPageRequest
    await expect(page.locator('.data-table .el-table__row').first()).toContainText('page-two')
  })

  test('空表清单不再出现「无匹配表 / 请从左侧选择」的互相矛盾文案', async ({ page }) => {
    await openDbAdmin(page, { routeTables: [] })
    await expect(page.locator('.table-list .el-empty__description')).toHaveText('暂无可维护的数据表')
    await expect(page.locator('.content-area .el-empty__description')).toHaveText('暂无可用数据表')
    await expect(page.getByText('无匹配表')).toHaveCount(0)
    await expect(page.getByText('请从左侧选择一张表')).toHaveCount(0)
    await expect(page.getByText('请确认后端已配置可维护的数据表白名单')).toBeVisible()
    await expect(page.getByText('请检查后端表白名单配置')).toHaveCount(0)
  })

  test('表结构失败时写操作禁用、读操作仍可用', async ({ page }) => {
    await installCommonRoutes(page)
    await page.route('**/admin/api/v1/db-admin/tables', (route) => route.fulfill({ json: ok([tables[0]]) }))
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/schema', (route) =>
      route.fulfill({ status: 500, json: { code: 500, message: 'schema failed', data: null } }))
    await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) => route.fulfill({ json: ok(baseRows) }))
    await setLoginState(page, 'admin')
    await page.goto('/db-admin')

    await expect(page.locator('[data-guide="db-admin-content"] .list-load-error')).toBeVisible({ timeout: NAV_TIMEOUT })
    await expect(page.getByRole('button', { name: '新增', exact: true })).toBeDisabled()
    await expect(page.getByRole('button', { name: '导入', exact: true })).toBeDisabled()
    await expect(page.getByRole('button', { name: /批量删除/ })).toBeDisabled()
    await expect(page.getByRole('button', { name: '导出', exact: true })).toBeEnabled()
    await expect(page.locator('.toolbar-right').getByRole('button', { name: '刷新', exact: true })).toBeEnabled()
  })

  test('切表时新表 rows 失败不会把旧表数据留在新表列下', async ({ page }) => {
    await installCommonRoutes(page)
    await page.route('**/admin/api/v1/db-admin/tables', (route) => route.fulfill({ json: ok(tables) }))
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/schema', (route) => route.fulfill({ json: ok(baseSchema) }))
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/rows*', (route) => route.fulfill({ json: ok(baseRows) }))
    await page.route('**/admin/api/v1/db-admin/tables/workflow/schema', (route) => route.fulfill({ json: ok(baseSchema) }))
    await page.route('**/admin/api/v1/db-admin/tables/workflow/rows*', (route) =>
      route.fulfill({ status: 500, json: { code: 500, message: 'rows failed', data: null } }))
    await setLoginState(page, 'admin')
    await page.goto('/db-admin')
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(2, { timeout: NAV_TIMEOUT })

    await page.locator('.table-item').filter({ hasText: '工作流' }).click()
    await expect(page.locator('h2')).toHaveText('工作流')
    await expect(page.locator('[data-guide="db-admin-content"] .list-load-error')).toBeVisible({ timeout: NAV_TIMEOUT })
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(0)
    await expect(page.getByText('notify_admin_webhook')).toHaveCount(0)
  })

  test('布尔列 1/0 正确显示为启用，且编辑弹窗出现文字按钮', async ({ page }) => {
    const boolSchema = {
      columns: [
        { name: 'id', type: 'INTEGER', primary_key: true, sensitive: false, nullable: false },
        { name: 'config_key', type: 'VARCHAR(64)', primary_key: false, sensitive: false, nullable: false },
        { name: 'enabled', type: 'BOOLEAN', primary_key: false, sensitive: false, nullable: false },
      ],
    }
    await installCommonRoutes(page)
    await page.route('**/admin/api/v1/db-admin/tables', (route) => route.fulfill({ json: ok([tables[0]]) }))
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/schema', (route) => route.fulfill({ json: ok(boolSchema) }))
    await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) =>
      route.fulfill({ json: ok({ rows: [{ id: 1, config_key: 'notify_admin_webhook', enabled: 1 }], total: 1 }) }))
    await setLoginState(page, 'admin')

    const warnings = []
    page.on('console', (msg) => { if (msg.type() === 'warning') warnings.push(msg.text()) })
    await page.goto('/db-admin')
    await expect(page.locator('.data-table .el-table__row')).toHaveCount(1, { timeout: NAV_TIMEOUT })
    await page.locator('.data-table .el-table__row').first().getByRole('button', { name: '编辑' }).click()

    const dialog = page.locator('.el-dialog').filter({ hasText: '编辑行' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('switch')).toBeChecked()
    await expect(dialog.getByRole('button', { name: '取消' })).toContainText('取消')
    await expect(dialog.getByRole('button', { name: '确认', exact: true })).toContainText('确认')
    expect(warnings.some((text) => text.includes('[ElSwitch]'))).toBe(false)
  })

  test('新增行弹窗字段有可访问名称，布尔列默认关闭且文案按钮齐全', async ({ page }) => {
    await openDbAdmin(page)

    await page.getByRole('button', { name: '新增', exact: true }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '新增行' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('spinbutton', { name: 'id' })).toBeVisible()
    await expect(dialog.getByRole('textbox', { name: 'config_key' })).toBeVisible()
    await expect(dialog.getByRole('switch', { name: 'enabled' })).not.toBeChecked()
    await expect(dialog.getByRole('button', { name: '取消' })).toContainText('取消')
    await expect(dialog.getByRole('button', { name: '确认', exact: true })).toContainText('确认')
  })

  test('审计日志弹窗展示时间、操作、目标与详情', async ({ page }) => {
    await openDbAdmin(page)
    await page.route('**/admin/api/v1/db-admin/audit-log*', (route) =>
      route.fulfill({
        json: ok([{
          created_at: '2026-11-20T10:00:00',
          action: 'update_row',
          target: 'ai_config',
          operator: 'admin',
          detail: { id: 1, changed: ['description'] },
        }]),
      }))

    await page.getByRole('button', { name: '审计日志', exact: true }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '审计日志' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('update_row')).toBeVisible()
    await expect(dialog.getByText('ai_config')).toBeVisible()
    await expect(dialog.getByText('admin', { exact: true })).toBeVisible()
    await expect(dialog.getByText(/changed/)).toBeVisible()
    await expect(dialog.getByText('仅展示最近 100 条')).toBeVisible()
    await expect(dialog.getByRole('button', { name: '关闭', exact: true })).toBeVisible()
  })

  test('审计日志读取失败给出错误提示，不打开空弹窗', async ({ page }) => {
    await openDbAdmin(page)
    await page.route('**/admin/api/v1/db-admin/audit-log*', (route) =>
      route.fulfill({ status: 500, json: { code: 500, message: '审计日志服务不可用' } }))

    await page.getByRole('button', { name: '审计日志', exact: true }).click()
    await expect(page.locator('.el-message--error')).toContainText('审计日志服务不可用')
    await expect(page.locator('.el-dialog').filter({ hasText: '审计日志' })).toHaveCount(0)
  })

  test('导入必须先预览才允许确认，输入框有可访问名称', async ({ page }) => {
    await openDbAdmin(page)
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/import/preview', (route) =>
      route.fulfill({
        json: ok({
          mode: 'insert', total: 3, to_insert: 2, to_update: 0, error_rows: 1, conflicts: 1,
          errors: [{ row: 3, error: '缺少必填列 config_key' }],
          notices: [{ row: 2, message: '敏感列 config_value 会被忽略' }],
        }),
      }))

    await page.getByRole('button', { name: '导入', exact: true }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '导入数据' })
    await expect(dialog).toBeVisible()
    await expect(dialog.getByRole('button', { name: '确认导入' })).toBeDisabled()
    const csv = dialog.locator('textarea[aria-label="CSV 导入内容"]')
    await expect(csv).toBeVisible()

    await csv.fill('id,config_key,config_value\n4,new_key,new_value')
    const preview = dialog.getByRole('button', { name: '预览' })
    await expect(preview).toBeEnabled()
    await preview.click()
    await expect(dialog.getByText(/共 3 行：预计新增 2/)).toBeVisible()
    await expect(dialog.getByText('第 3 行：缺少必填列 config_key')).toBeVisible()
    await expect(dialog.getByText('第 2 行：敏感列 config_value 会被忽略')).toBeVisible()
    await expect(dialog.getByRole('button', { name: '确认导入' })).toBeEnabled()
  })

  test('删除确认词输入有名称，未匹配前确认按钮禁用', async ({ page }) => {
    await openDbAdmin(page)
    await page.route('**/admin/api/v1/db-admin/tables/ai_config/cascade-preview', (route) =>
      route.fulfill({ json: ok({ relations: [], total_affected: 0 }) }))

    await page.locator('.data-table .el-table__row').first().getByRole('button', { name: '删除' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '确认删除' })
    await expect(dialog).toBeVisible()
    const input = dialog.locator('input')
    await expect(input).toHaveAttribute('aria-label', '删除确认表名')
    const confirm = dialog.getByRole('button', { name: '确认删除' })
    await expect(confirm).toBeDisabled()
    await input.fill('ai_config')
    await expect(confirm).toBeEnabled()
    await expect(dialog.getByRole('button', { name: '取消' })).toContainText('取消')
  })
})
