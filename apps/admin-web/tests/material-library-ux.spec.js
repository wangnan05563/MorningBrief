import { test, expect } from '@playwright/test'
import { setLoginState, channelsListResponse } from './helpers/mock'

/**
 * 素材库管理页 UI 评审回归（2026-11-20）
 *
 * 覆盖真实走查确认的四类问题：
 * 1) 1440 下 10 列总宽超过内容区，固定操作列覆盖「类型 / 预览」；
 * 2) 顶部/筛选/弹窗/批量操作全部是纯图标，新用户无法判断用途；
 * 3) 后端 CRUD 明确要求 admin，operator 仍能看到新增/编辑/删除/勾选入口；
 * 4) 手工新增的频道/标题/正文是必填项，但界面没有必填标记，频道为空时仍会发 POST。
 */

test.use({ viewport: { width: 1440, height: 1000 } })

const BOOK = '百年孤独'
const RAW_MATERIALS = [
  {
    id: 1,
    channel_id: 7,
    source: BOOK,
    source_type: 'book_plan',
    title: `《${BOOK}》`,
    category: '文学',
    status: 'pending',
    crawled_at: '2026-11-13T09:00:00',
    url: 'https://pan.example.com/bl',
    media_type: 'text',
    media_url: null,
  },
  {
    id: 2,
    channel_id: 7,
    source: '活着',
    source_type: 'list',
    title: '活着 · 第一章',
    category: '文学',
    status: 'pending',
    crawled_at: '2026-11-13T08:00:00',
    url: null,
    media_type: 'text',
    media_url: null,
  },
  {
    id: 3,
    channel_id: 7,
    source: '人民网-文化',
    source_type: 'rss',
    title: '一条文化资讯',
    category: '娱乐',
    status: 'pending',
    crawled_at: '2026-11-13T07:00:00',
    url: 'https://example.com/rss/3',
    media_type: 'text',
    media_url: null,
  },
]

const ok = (data) => ({ code: 0, message: 'success', data })

async function mockApi(page, { channels = channelsListResponse.data, posts = [] } = {}) {
  await page.route('**/api/health/ready**', (route) =>
    route.fulfill({ json: ok({ ready: true }) }),
  )
  await page.route('**/admin/api/v1/**', (route) => {
    const req = route.request()
    const url = new URL(req.url())
    const p = url.pathname.replace(/^\/news\/admin\/api\/v1/, '')
    if (p === '/channels' && req.method() === 'GET') return route.fulfill({ json: ok(channels) })
    if (p === '/materials/aggregate') {
      return route.fulfill({
        json: ok({
          total: 2,
          list: [
            { source: BOOK, category: '文学', chapters: 1, pending_chapters: 1, sample_material_id: 1, latest_at: '2026-11-13T09:00:00', channel_id: 7, all_placeholder: true },
            { source: '活着', category: '文学', chapters: 3, pending_chapters: 3, sample_material_id: 2, latest_at: '2026-11-13T08:00:00', channel_id: 7, all_placeholder: false },
          ],
        }),
      })
    }
    if (p === '/materials' && req.method() === 'GET') {
      return route.fulfill({ json: ok({ total: RAW_MATERIALS.length, list: RAW_MATERIALS }) })
    }
    if (p === '/materials' && req.method() === 'POST') {
      posts.push(JSON.parse(req.postData() || '{}'))
      return route.fulfill({ json: ok({ id: 9 }) })
    }
    if (p.startsWith('/materials/') && req.method() === 'GET') {
      const id = Number(p.split('/').pop())
      const row = RAW_MATERIALS.find((m) => m.id === id) || RAW_MATERIALS[0]
      return route.fulfill({ json: ok({ ...row, content: '正文内容' }) })
    }
    return route.fulfill({ json: ok({}) })
  })
}

async function openPage(page, role = 'admin') {
  await setLoginState(page, role)
  await mockApi(page)
  await page.goto('/news/channels/material-library')
  await expect(page.getByText(`《${BOOK}》`)).toBeVisible({ timeout: 30000 })
}

test.describe('素材库管理页 UI 评审回归', () => {
  // 本机冷启动 + validate-nav 前置可能接近 60s，页面 fixture 会被误判超时
  test.describe.configure({ timeout: 120000 })

  test('工具栏有可见文字，1440 下预览列不被固定操作列覆盖', async ({ page }) => {
    await openPage(page)

    for (const [name, text] of [
      ['库内手工新增素材', '手工新增'],
      ['搜索', '搜索'],
      ['刷新', '刷新'],
      ['重置', '重置'],
      ['导出 CSV', '导出 CSV'],
    ]) {
      await expect(page.getByRole('button', { name }).locator('.icon-btn__text')).toHaveText(text)
    }
    // 「来源类型」的占位曾是「全部渠道」，与左侧「频道」筛选撞词
    await expect(page.locator('.filter-form .el-select').filter({ hasText: '全部来源' })).toHaveCount(1)

    const metrics = await page.evaluate(() => {
      const table = document.querySelector('[data-guide="material-library-table"]')
      const header = table.querySelector('.el-table__header-wrapper')
      const body = table.querySelector('.el-table__body-wrapper')
      const ths = [...table.querySelectorAll('.el-table__header th')]
      const preview = ths.find((th) => th.innerText.trim() === '预览')
      const operation = ths.find((th) => th.innerText.trim() === '操作')
      const actionCell = table.querySelector('.el-table__body tbody tr td:last-child')
      const firstRow = table.querySelector('.el-table__body tbody tr')
      const createdCell = firstRow?.querySelectorAll('td')[6]
      const r = (el) => {
        const box = el.getBoundingClientRect()
        return { left: Math.round(box.left), right: Math.round(box.right), width: Math.round(box.width), height: Math.round(box.height) }
      }
      return {
        tableWidth: table.clientWidth,
        headerScrollWidth: header.scrollWidth,
        bodyClientWidth: body.clientWidth,
        bodyScrollWidth: body.scrollWidth,
        headerTexts: ths.map((th) => th.innerText.trim()),
        preview: preview ? r(preview) : null,
        operation: operation ? r(operation) : null,
        rowHeight: firstRow ? r(firstRow).height : 0,
        createdCellClientHeight: createdCell?.clientHeight || 0,
        createdCellScrollHeight: createdCell?.scrollHeight || 0,
        actionCellClientWidth: actionCell?.clientWidth || 0,
        actionCellScrollWidth: actionCell?.scrollWidth || 0,
      }
    })

    expect(metrics.headerTexts).toContain('类型')
    expect(metrics.headerTexts).toContain('预览')
    expect(metrics.headerScrollWidth).toBeLessThanOrEqual(metrics.tableWidth)
    expect(metrics.bodyScrollWidth).toBeLessThanOrEqual(metrics.bodyClientWidth)
    expect(metrics.preview.right).toBeLessThanOrEqual(metrics.operation.left)
    // 创建时间曾被压到 160px 导致换行、整表行高从 42 涨到 63
    expect(metrics.rowHeight).toBeLessThanOrEqual(50)
    expect(metrics.createdCellScrollHeight).toBeLessThanOrEqual(metrics.createdCellClientHeight)
    // book_plan 行有 4 颗图标按钮，操作列也不能自己溢出
    expect(metrics.actionCellScrollWidth).toBeLessThanOrEqual(metrics.actionCellClientWidth + 1)

    // 勾选后批量操作也要有可见文字
    await page.locator('.el-table__body tbody tr').first().locator('.el-checkbox__inner').click()
    const batch = page.locator('.batch-bar')
    await expect(batch).toBeVisible()
    await expect(batch.getByRole('button', { name: '批量删除' }).locator('.icon-btn__text')).toHaveText('批量删除')
    await expect(batch.getByRole('button', { name: '取消选择' }).locator('.icon-btn__text')).toHaveText('取消选择')
  })

  test('新增弹窗标记必填项，底部按钮有可见文字', async ({ page }) => {
    await openPage(page)
    await page.getByRole('button', { name: '库内手工新增素材' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '库内手工新增素材' })
    await expect(dialog).toBeVisible()

    await expect(dialog.locator('.el-form-item.is-required')).toHaveCount(3)
    await expect(dialog.getByPlaceholder('素材标题（必填）')).toBeVisible()
    await expect(dialog.locator('.el-dialog__footer .icon-btn__text')).toHaveText(['取消', '保存'])
    // 填了内容后点遮罩不应关闭弹窗、丢掉输入（close-on-click-modal=false）
    await dialog.getByPlaceholder('素材标题（必填）').fill('未保存的标题')
    await page.mouse.click(20, 500)
    await expect(dialog).toBeVisible()
  })

  test('编辑弹窗标题必填，底部按钮有可见文字', async ({ page }) => {
    await openPage(page)
    await page.locator('.el-table__body tbody tr').first().getByRole('button', { name: '编辑' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '编辑素材' })
    await expect(dialog).toBeVisible()
    await expect(dialog.locator('.el-form-item.is-required')).toHaveCount(1)
    await expect(dialog.locator('.el-dialog__footer .icon-btn__text')).toHaveText(['取消', '保存'])
  })

  test('operator 只保留只读入口：没有新增、勾选、编辑、删除、上传', async ({ page }) => {
    await openPage(page, 'operator')

    await expect(page.getByRole('button', { name: '库内手工新增素材' })).toHaveCount(0)
    await expect(page.locator('.el-table__body .el-checkbox')).toHaveCount(0)
    await expect(page.getByRole('button', { name: '编辑' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '删除' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '上传书稿' })).toHaveCount(0)
    await expect(page.locator('.el-table__body tbody tr').first().getByRole('button', { name: '下载' })).toBeVisible()

    await page.locator('.el-radio-button', { hasText: '按书聚合' }).click()
    await expect(page.getByRole('button', { name: '查看章节' }).first()).toBeVisible()
    await expect(page.getByRole('button', { name: '上传书稿' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: '删除' })).toHaveCount(0)
  })

  test('频道为空时手工新增被拦下，不发 POST', async ({ page }) => {
    const posts = []
    await setLoginState(page, 'admin')
    await mockApi(page, { channels: [], posts })
    await page.goto('/news/channels/material-library')
    await page.getByRole('button', { name: '库内手工新增素材' }).click()
    const dialog = page.locator('.el-dialog').filter({ hasText: '库内手工新增素材' })
    await dialog.getByPlaceholder('素材标题（必填）').fill('没有频道的素材')
    await dialog.locator('textarea').fill('正文内容')
    await dialog.getByRole('button', { name: '保存' }).click()

    await expect(page.locator('.el-message').filter({ hasText: '请选择频道' })).toBeVisible()
    expect(posts).toEqual([])
    await expect(dialog).toBeVisible()
  })
})
