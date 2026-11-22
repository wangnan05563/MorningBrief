import { test, expect } from '@playwright/test'
import { setLoginState, channelsListResponse } from './helpers/mock'

/**
 * 频道管理页 UI 评审回归（2026-11-19）
 *
 * 三条都是真实 UI 走查确认过的问题：
 * 1. 顶部新增按钮此前只有加号，空态却告诉用户点「新增频道」；表格 12 列在 1440 下把创建时间挤出视野。
 * 2. 弹窗底部取消/确认只有图标；新增态图标操作被禁用但没有解释。
 * 3. 右上角 X 关闭绕过 onCancelDialog，编辑内容既不提示也不留草稿；只有底部「取消」才保存草稿。
 */
test.describe('频道管理页 UI 评审回归', () => {
  // 主验收视口与真实走查一致；默认 1280 内容区只有 986，不足以判断 1440 下的列宽回归
  test.use({ viewport: { width: 1440, height: 1000 } })
  const expectLong = expect.configure({ timeout: 30_000 })

  test.beforeEach(async ({ page }) => {
    await setLoginState(page, 'admin')
    // 兜底先注册（后注册的路由优先），避免布局页请求真实后端 401 后跳登录
    await page.route('**/admin/api/v1/**', (route) =>
      route.fulfill({ json: { code: 0, message: 'success', data: { total: 0, list: [], items: [] } } }),
    )
    await page.route('**/admin/api/v1/channels**', (route) => {
      if (route.request().method() === 'GET') return route.fulfill({ json: channelsListResponse })
      return route.fulfill({ json: { code: 0, message: 'success', data: { id: 3 } } })
    })
    await page.route('**/admin/api/v1/ai-config**', (route) =>
      route.fulfill({ json: { code: 0, message: 'success', data: {} } }),
    )
    await page.route('**/book-pool**', (route) =>
      route.fulfill({ json: { code: 0, message: 'success', data: { enabled: false, exists: false } } }),
    )
  })

  test('顶部新增按钮有可见文字，1440 下表格不再把创建时间挤出视野', async ({ page }) => {
    await page.goto('/news/channels')
    const addBtn = page.getByRole('button', { name: '新增频道' })
    await expectLong(addBtn).toBeVisible()
    await expectLong(addBtn.locator('.icon-btn__text')).toHaveText('新增频道')

    const table = page.locator('[data-guide="channels-table"]')
    await expectLong(table.locator('.el-table__row')).toHaveCount(2)
    await expectLong(table.locator('.el-table__header-wrapper th').filter({ hasText: '创建时间' })).toBeVisible()

    // 10 列合并后应在 1440 内容区一行放下，不再需要横向滚动找创建时间
    const metrics = await table.evaluate((el) => {
      const wrap = el.querySelector('.el-scrollbar__wrap') || el.querySelector('.el-table__body-wrapper')
      return { clientWidth: wrap?.clientWidth || 0, scrollWidth: wrap?.scrollWidth || 0 }
    })
    expect(metrics.scrollWidth).toBeLessThanOrEqual(metrics.clientWidth + 1)

    const createdHeader = await table.locator('.el-table__header-wrapper th').filter({ hasText: '创建时间' }).boundingBox()
    const tableBox = await table.boundingBox()
    expect(createdHeader.x + createdHeader.width).toBeLessThanOrEqual(tableBox.x + tableBox.width + 1)
  })

  test('搜索、状态筛选与分页可用，1280 视口不再横向滚动', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 1000 })
    await page.goto('/news/channels')

    const search = page.locator('.list-filters input').first()
    await expectLong(search).toBeVisible()
    await search.fill('科技')
    await expectLong(page.locator('[data-guide="channels-table"] .el-table__row')).toHaveCount(1)
    await expectLong(page.locator('[data-guide="channels-table"] .el-table__row').first()).toContainText('科技频道')

    await search.fill('不存在的频道')
    await expectLong(page.getByText('没有匹配的频道，试试清空搜索或切换状态')).toBeVisible()
    await search.fill('')

    await page.locator('.list-filters .el-select').click()
    await page.locator('.el-select-dropdown__item:visible').filter({ hasText: '停用' }).click()
    await expectLong(page.getByText('没有匹配的频道，试试清空搜索或切换状态')).toBeVisible()
    await page.locator('.list-filters .el-select').click()
    await page.locator('.el-select-dropdown__item:visible').filter({ hasText: '全部状态' }).click()

    await expectLong(page.locator('.list-total')).toHaveText('共 2 个频道')
    await expectLong(page.locator('.el-pagination')).toBeVisible()

    const metrics = await page.locator('[data-guide="channels-table"]').evaluate((el) => {
      const wrap = el.querySelector('.el-scrollbar__wrap') || el.querySelector('.el-table__body-wrapper')
      return { clientWidth: wrap?.clientWidth || 0, scrollWidth: wrap?.scrollWidth || 0 }
    })
    expect(metrics.scrollWidth).toBeLessThanOrEqual(metrics.clientWidth + 1)
  })

  test('弹窗底部按钮有文字，新增态图标操作有先保存解释', async ({ page }) => {
    await page.goto('/news/channels')
    await page.getByRole('button', { name: '新增频道' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '新增频道' })
    await expectLong(dialog).toBeVisible()

    const footerTexts = await dialog.locator('.el-dialog__footer .icon-btn__text').allInnerTexts()
    expect(footerTexts).toEqual(['取消', '创建'])
    const hint = dialog.getByText('新频道保存后才能上传或 AI 生成图标')
    await expectLong(hint).toBeVisible()
    // 说明曾被 56vh 的页签内容区裁在折叠线下方：只断言可见不够，必须在弹窗内容区内
    const hintBox = await hint.boundingBox()
    const bodyBox = await dialog.locator('.el-dialog__body').boundingBox()
    expect(hintBox.y + hintBox.height).toBeLessThanOrEqual(bodyBox.y + bodyBox.height + 1)
    const iconActions = dialog.locator('.icon-actions')
    await expectLong(iconActions.getByText('上传', { exact: true })).toBeVisible()
    await expectLong(iconActions.getByText('AI 生成', { exact: true })).toBeVisible()
    await expectLong(dialog.locator('button.el-button[aria-label="上传图标"]')).toBeDisabled()
  })

  test('右上角 X 关闭编辑弹窗会保留本地草稿，重开有恢复提示', async ({ page }) => {
    await page.goto('/news/channels')
    await page.locator('[data-guide="channels-table"] .el-table__row').first().getByRole('button', { name: '编辑' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '编辑频道' })
    await expectLong(dialog).toBeVisible()

    const desc = dialog.getByPlaceholder('频道描述（选填）')
    await desc.fill('X 关闭也应保留的草稿')
    await dialog.locator('.el-dialog__headerbtn').click()
    await expectLong(dialog).toBeHidden()

    const draft = await page.evaluate(() => localStorage.getItem('mb_channel_draft'))
    expect(draft).toContain('X 关闭也应保留的草稿')

    await page.locator('[data-guide="channels-table"] .el-table__row').first().getByRole('button', { name: '编辑' }).click()
    await expectLong(dialog).toBeVisible()
    await expectLong(dialog.locator('.draft-restored')).toBeVisible()
    await expectLong(desc).toHaveValue('X 关闭也应保留的草稿')
  })
})
