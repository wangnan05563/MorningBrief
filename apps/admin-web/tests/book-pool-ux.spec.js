import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 讲书稿素材池 UI 评审回归（T? / 2026-11-20）
 *
 * 真实走查确认：
 * - 预览/重置、从素材库加入、CSV 导入、行内上移/下移/移出、候选弹窗搜索/取消/加入
 *   此前都是纯图标，无可见文字；空态文案却让用户点「从素材库加入」。
 * - 底部说明把 Markdown ** 原样显示出来。
 * - 所有 book-pool 接口均 require_admin，但路由没有 requireRole，operator 能进页面后吃 403。
 *
 * 本 spec 固定 1440×1000，使用与页面真实字段一致的 mock 数据，不碰真实素材池。
 */

const ok = (data) => ({ code: 0, message: 'success', data })

const poolState = {
  enabled: true,
  cursor: 1,
  pool_total: 3,
  interval_days: 2,
  loop: true,
  last_run_date: '2026-11-18',
  last_title: 'A 书',
  channel_type: 'audiobook',
  rss_sources: [],
  book_rss_sources: [],
}

const poolItems = [
  { id: 11, material_id: 101, title: 'A 书：第一章', category: '文学' },
  { id: 12, material_id: 102, title: 'B 书：第二章', category: '历史' },
  { id: 13, material_id: null, title: 'C 书（书稿未上传）', category: '哲学' },
]

const candidates = {
  total: 12,
  items: [
    { book_key: 'A 书', title: 'A 书', chapters: 10, pending_chapters: 2, category: '文学', sample_material_id: 101, in_pool: true, needs_upload: false },
    { book_key: 'B 书', title: 'B 书', chapters: 4, pending_chapters: 4, category: '历史', sample_material_id: 102, in_pool: false, needs_upload: false },
    { book_key: 'C 书', title: 'C 书', chapters: 0, pending_chapters: 0, category: '哲学', sample_material_id: null, in_pool: false, needs_upload: true },
  ],
}

async function mockApi(page, { empty = false } = {}) {
  await page.route('**/admin/api/v1/**', (route) => {
    const url = new URL(route.request().url())
    const p = url.pathname.replace(/^\/news\/admin\/api\/v1/, '')
    const method = route.request().method()

    if (p === '/channels' && method === 'GET') {
      return route.fulfill({ json: ok([{ id: 7, name: '每日听书', channel_type: 'audiobook' }]) })
    }
    if (p === '/channels/7/script-mode' && method === 'GET') {
      return route.fulfill({ json: ok(empty ? { ...poolState, enabled: false, cursor: 0, pool_total: 0, last_title: null, last_run_date: null } : poolState) })
    }
    if (p === '/channels/7/book-pool' && method === 'GET') {
      return route.fulfill({ json: ok(empty
        ? { items: [], total: 0, state: { ...poolState, enabled: false, cursor: 0, pool_total: 0, last_title: null, last_run_date: null } }
        : { items: poolItems, total: 3, state: poolState }) })
    }
    if (p === '/channels/7/book-pool/pick-preview') {
      return route.fulfill({ json: ok({ status: 'ok', item: { title: 'B 书：第二章' }, cursor: 1, total: 3 }) })
    }
    if (p === '/channels/7/book-pool/candidates') {
      return route.fulfill({ json: ok(candidates) })
    }
    return route.fulfill({ json: ok({ items: [], list: [], total: 0 }) })
  })
}

test.describe.configure({ timeout: 120000 })
test.use({ viewport: { width: 1440, height: 1000 } })

test.describe('讲书稿素材池 UI 评审回归', () => {
  test('主要动作有可见文字，书单表不溢出，底部说明不显示 Markdown 星号', async ({ page }) => {
    await setLoginState(page, 'admin')
    await mockApi(page)
    await page.goto('/news/channels/book-pool?channelId=7')
    await expect(page.locator('.book-pool-panel')).toBeVisible({ timeout: 30000 })

    // 预览/重置 + 从素材库加入/CSV 导入：可见文字，不能只靠 aria-label
    for (const [name, text] of [
      ['预览下次生成', '预览下次生成'],
      ['重置进度', '重置进度'],
      ['从素材库加入', '从素材库加入'],
      ['CSV 导入书单', 'CSV 导入'],
    ]) {
      await expect(page.getByRole('button', { name }).locator('.icon-btn__text')).toHaveText(text)
    }

    // 行内上移/下移/移出也要有可见文字；首行上移、末行下移的禁用态仍应有文字
    for (const name of ['上移', '下移', '移出']) {
      const buttons = page.getByRole('button', { name })
      await expect(buttons.first().locator('.icon-btn__text')).toHaveText(name)
    }

    const table = page.locator('.book-pool-panel .el-table')
    const header = page.locator('.book-pool-panel .el-table__header-wrapper')
    const body = page.locator('.book-pool-panel .el-table__body-wrapper')
    const [tableBox, headerMetrics, bodyMetrics] = await Promise.all([
      table.boundingBox(),
      header.evaluate((el) => ({ clientWidth: el.clientWidth, scrollWidth: el.scrollWidth })),
      body.evaluate((el) => ({ clientWidth: el.clientWidth, scrollWidth: el.scrollWidth })),
    ])
    expect(headerMetrics.scrollWidth).toBe(headerMetrics.clientWidth)
    expect(bodyMetrics.scrollWidth).toBe(bodyMetrics.clientWidth)

    // 3 个带文字的行内按钮必须在固定操作列内，且同一行不换行
    const firstRow = page.locator('.book-pool-panel .el-table__body tbody tr').first()
    const operationCell = firstRow.locator('td').last()
    const [operationBox, firstRowBox] = await Promise.all([operationCell.boundingBox(), firstRow.boundingBox()])
    const actionBoxes = []
    for (const name of ['上移', '下移', '移出']) {
      const box = await page.getByRole('button', { name }).first().boundingBox()
      actionBoxes.push(box)
      expect(box.x + box.width).toBeLessThanOrEqual(operationBox.x + operationBox.width + 1)
    }
    expect(new Set(actionBoxes.map((b) => b.y)).size).toBe(1)
    expect(firstRowBox.height).toBeLessThanOrEqual(46)
    expect(tableBox.width).toBeLessThanOrEqual(1172)

    const tips = await page.locator('.tips').innerText()
    expect(tips).not.toContain('**')
    await expect(page.locator('.tips strong')).toHaveText('在节目发布成功后')
  })

  test('候选弹窗：搜索/取消/加入书单有可见文字，候选分页与总数可读', async ({ page }) => {
    await setLoginState(page, 'admin')
    await mockApi(page)
    await page.goto('/news/channels/book-pool?channelId=7')
    await page.getByRole('button', { name: '从素材库加入' }).click()
    const dialog = page.locator('.el-dialog:visible').last()
    await expect(dialog).toBeVisible({ timeout: 30000 })

    for (const [name, text] of [
      ['搜索', '搜索'],
      ['取消', '取消'],
      ['加入书单', '加入书单'],
    ]) {
      await expect(dialog.getByRole('button', { name }).locator('.icon-btn__text')).toHaveText(text)
    }
    await expect(dialog.getByText(/本频道共 12 本候选书/)).toBeVisible()
    const chapter = dialog.locator('.chapter-cell').first()
    await expect(chapter).toHaveText('10 章 · 待讲 2')
    await expect(chapter).toHaveCSS('white-space', 'nowrap')
    await expect(dialog.getByText('待上传书稿', { exact: true })).toBeVisible()
    await expect(dialog.getByText('管理素材 ↗')).toBeVisible()
  })

  test('空书单空态指向的按钮确实有可见文字', async ({ page }) => {
    await setLoginState(page, 'admin')
    await mockApi(page, { empty: true })
    await page.goto('/news/channels/book-pool?channelId=7')
    await expect(page.locator('.book-pool-panel .el-empty')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.book-pool-panel .el-empty').getByText(/从素材库加入/)).toBeVisible()
    await expect(page.getByRole('button', { name: '从素材库加入' }).locator('.icon-btn__text')).toHaveText('从素材库加入')
    // 空池没有进度可重置，按钮应禁用，避免点开确认框后「重置了 0 本」
    await expect(page.getByRole('button', { name: '重置进度' })).toBeDisabled()
  })

  test('operator 访问讲书稿素材池被路由拦截', async ({ page }) => {
    await setLoginState(page, 'operator')
    await page.goto('/news/channels/book-pool?channelId=7')
    await expect(page.getByText('仅管理员可访问')).toBeVisible({ timeout: 10000 })
    await expect(page.locator('.book-pool-panel')).toHaveCount(0)
  })
})
