import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 素材录入页 UI 评审回归（2026-11-20）
 *
 * 真实走查确认：
 * - 上传并解析 / COS 导入 / 保存到素材池 / 拉取并入库 / 获取预览 / 转为手动录入
 *   六颗主要动作此前都是 46×32 纯图标，可见文字为空。
 * - 未选频道时，只有「本地文件上传」页签提示；云端/手动/URL/分享页签只看到禁用按钮。
 * - 提示把频道选择器说成「页面右上角」，实际在页面左上；来源类型说明把工单号「C92」露给用户。
 *
 * 本 spec 固定 1440×1000，使用 mock 频道/接口，不写真实素材池。
 */

const ok = (data) => ({ code: 0, message: 'success', data })
const channels = [
  { id: 1, name: '科技频道', channel_type: 'news', is_active: 1 },
  { id: 2, name: '有声书频道', channel_type: 'audiobook', is_active: 1 },
]

async function openPage(page, { selectChannel = true, query = '' } = {}) {
  await setLoginState(page, 'admin')
  await page.route('**/api/health/ready**', (route) =>
    route.fulfill({ json: { code: 0, message: 'ok', data: { ready: true } } })
  )
  await page.route('**/admin/api/v1/about/check-update**', (route) =>
    route.fulfill({ json: { code: 0, message: 'ok', data: { latest: false, current: 'test' } } })
  )
  await page.route('**/admin/api/v1/channels**', (route) => route.fulfill({ json: ok(channels) }))

  await page.goto(`/materials${query}`, { waitUntil: 'networkidle' })
  await expect(page.locator('.course-materials')).toBeVisible({ timeout: 30000 })
  if (selectChannel) {
    await page.locator('.course-materials .el-select').first().click()
    await page.locator('.el-select-dropdown__item').first().click()
    await expect(page.locator('.course-materials .page-header .el-select')).toContainText('科技频道')
  }
}

const channelWarning = (page) =>
  page.locator('.course-materials .el-alert').filter({ hasText: '素材必须归属一个频道' })

test.use({ viewport: { width: 1440, height: 1000 } })

test.describe('素材录入 UI 评审回归', () => {
  test('五个录入页签的主要动作都有可见文字，频道选择有可访问名称', async ({ page }) => {
    await openPage(page)

    // el-select 的可访问名称应落在 combobox 上，而不是只有 placeholder
    await expect(page.getByRole('combobox', { name: '选择目标频道' })).toBeVisible()

    await page.getByRole('tab', { name: '本地文件上传' }).click()
    await page.locator('.el-upload input[type=file]').first().setInputFiles({
      name: '测试素材.txt',
      mimeType: 'text/plain',
      buffer: Buffer.from('第一章 正文', 'utf8'),
    })
    const upload = page.locator('#pane-upload')
    await expect(upload.getByRole('button', { name: '上传并解析' }).locator('.icon-btn__text')).toHaveText('上传并解析')

    await page.getByRole('tab', { name: '云端存储导入' }).click()
    await page.getByPlaceholder('如 materials/book1.txt').fill('materials/测试素材.txt')
    const cos = page.locator('#pane-cos')
    await expect(cos.getByRole('button', { name: '导入' }).locator('.icon-btn__text')).toHaveText('导入')

    await page.getByRole('tab', { name: '手动录入' }).click()
    await page.getByPlaceholder('素材标题').fill('测试标题')
    await page.getByPlaceholder('正文全文').fill('测试正文')
    const manual = page.locator('#pane-manual')
    await expect(manual.getByRole('button', { name: '保存到素材池' }).locator('.icon-btn__text')).toHaveText('保存到素材池')

    await page.getByRole('tab', { name: 'API / URL 拉取' }).click()
    await page.locator('#pane-url').getByPlaceholder('https://...').fill('https://example.com/article')
    const url = page.locator('#pane-url')
    await expect(url.getByRole('button', { name: '拉取并入库' }).locator('.icon-btn__text')).toHaveText('拉取并入库')

    await page.getByRole('tab', { name: '二维码 / 链接分享' }).click()
    await page.locator('#pane-share').getByPlaceholder('https://...').fill('https://example.com/share')
    const share = page.locator('#pane-share')
    await expect(share.getByRole('button', { name: '获取预览' }).locator('.icon-btn__text')).toHaveText('获取预览')
  })

  test('未选频道时五个页签都能看到统一警告；来源类型说明不露出工单号', async ({ page }) => {
    await openPage(page, { selectChannel: false })

    // 原本只有 upload 页签有一条警告；切到任意页签都应看到同一个前置条件
    for (const label of ['本地文件上传', '云端存储导入', '手动录入', 'API / URL 拉取', '二维码 / 链接分享']) {
      await page.getByRole('tab', { name: label }).click()
      await expect(channelWarning(page)).toBeVisible()
      await expect(channelWarning(page)).toContainText('页面顶部')
    }

    await page.getByRole('tab', { name: '手动录入' }).click()
    const hint = page.locator('.source-type-hint')
    await expect(hint).toContainText('该标记决定入库后按素材库「来源类型」筛选的结果')
    await expect(hint).not.toContainText('C92')
  })

  test('非法深链频道不谎称已预填频道；来源预填与警告同时可见', async ({ page }) => {
    await openPage(page, { selectChannel: false, query: '?channelId=99999&source=测试书' })

    await expect(page.locator('.el-message').filter({ hasText: '地址中的频道 #99999 不存在' })).toBeVisible()
    await expect(page.locator('.el-message').filter({ hasText: '请先在页面顶部选择目标频道' })).toBeVisible()
    await expect(page.getByPlaceholder('上传后自动填入文件名')).toHaveValue('测试书')
    await expect(channelWarning(page)).toBeVisible()
  })

  test('分享预览转手动录入：来源类型标记与「改回手动录入」都有可见文字', async ({ page }) => {
    await openPage(page)
    await page.route('**/admin/api/v1/materials/share', (route) =>
      route.fulfill({ json: ok({ available: true, title: '分享稿', content: '正文若干', url: 'https://s/1' }) })
    )

    await page.getByRole('tab', { name: '二维码 / 链接分享' }).click()
    await page.locator('#pane-share').getByPlaceholder('https://...').fill('https://s/1')
    await page.getByRole('button', { name: '获取预览' }).click()
    const toManual = page.getByRole('button', { name: '转为手动录入' })
    await expect(toManual.locator('.icon-btn__text')).toHaveText('转为手动录入')
    await toManual.click()

    await expect(page.locator('#pane-manual .el-tag').filter({ hasText: '二维码 / 链接分享' })).toBeVisible()
    await expect(page.getByRole('button', { name: '改回手动录入' }).locator('.icon-btn__text')).toHaveText('改回手动录入')
  })

  test('operator 访问素材录入被路由拦截，不渲染录入页', async ({ page }) => {
    await setLoginState(page, 'operator')
    await page.goto('/materials')
    await expect(page.getByText('仅管理员可访问')).toBeVisible({ timeout: 10000 })
    await expect(page.locator('.course-materials')).toHaveCount(0)
  })
})
