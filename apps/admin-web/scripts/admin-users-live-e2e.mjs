/**
 * 用户管理页真实 CRUD 验收（本地临时后端专用）
 *
 * 用法：node scripts/admin-users-live-e2e.mjs
 * 前置：Vite 5181、后端 8000（必须是隔离库，不要指向用户真实库）。
 *
 * 覆盖：新增 → 改昵称/角色 → 重置口令 → 禁用 → 启用 → 删除 → 审计断言。
 * 证据：docs/reviews/assets/20261121-admin-users/live-e2e.json / live-e2e-final.png
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const API = `${BASE}/news/admin/api/v1`
const OUT = path.resolve('../../docs/reviews/assets/20261121-admin-users')
const stamp = Date.now().toString(36)
const username = `uiqa_${stamp}`
const nickname = `UI 验收 ${stamp}`
const renamed = `UI 验收改名 ${stamp}`
const password = 'Probe-Pass-123'
const steps = []

function mark(name, detail = {}) {
  steps.push({ name, ok: true, ...detail })
}

async function expectToast(page, text) {
  await page.locator('.el-message--success').filter({ hasText: text }).last().waitFor({ timeout: 8000 })
}

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
let page
let failure = null

try {
  const login = await context.request.post(`${API}/auth/login`, {
    data: { username: 'admin', password: 'admin123' },
  })
  if (!login.ok()) throw new Error(`登录失败 ${login.status()} ${await login.text()}`)
  await context.addInitScript(() => {
    localStorage.setItem('admin_role', 'admin')
    localStorage.setItem('admin_username', 'admin')
  })
  page = await context.newPage()
  await page.goto(`${BASE}/news/system/users`, { waitUntil: 'domcontentloaded' })
  await page.locator('.el-table__body-wrapper tbody tr').first().waitFor({ timeout: 30000 })
  mark('打开用户管理页', { url: page.url() })

  // 服务端自我禁用守卫（前端按钮禁用之外的第二道门）
  const selfGuard = await context.request.put(`${API}/auth/users/1`, {
    data: { status: 0, reason: 'UI 验收：自我禁用守卫' },
  })
  const selfGuardBody = await selfGuard.json()
  if (selfGuardBody?.code !== 400) {
    throw new Error(
      `自我禁用没有被后端拒绝：HTTP ${selfGuard.status()} ${JSON.stringify(selfGuardBody)}`,
    )
  }
  mark('后端拒绝禁用当前登录账号', {
    httpStatus: selfGuard.status(),
    businessCode: selfGuardBody.code,
    message: selfGuardBody.message,
  })

  const adminRow = page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'admin' }).first()
  if (!(await adminRow.getByRole('button', { name: '禁用' }).isDisabled())) {
    throw new Error('当前登录账号的「禁用」按钮没有置灰')
  }
  mark('当前登录账号的禁用按钮不可点')

  // 新增
  await page.locator('.top-bar').getByRole('button', { name: '新增账号' }).click()
  const createDialog = page.locator('.el-dialog').filter({ hasText: '新增后台账号' })
  await createDialog.getByPlaceholder('3-32 位字母、数字或下划线').fill(username)
  await createDialog.getByPlaceholder('用于列表与审计展示（可选）').fill(nickname)
  await createDialog.getByPlaceholder('8-64 位').fill(password)
  await createDialog.getByLabel('备注 / 原因（可选，会写入审计）').fill('UI 验收：创建')
  await createDialog.getByRole('button', { name: '创建' }).click()
  await expectToast(page, '账号已创建')
  const row = page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: username }).first()
  await row.waitFor({ timeout: 8000 })
  mark('新增账号', { username })

  // 编辑昵称与角色（角色变更走危险确认）
  await row.getByRole('button', { name: '编辑' }).click()
  const editDialog = page.locator('.el-dialog').filter({ hasText: '编辑账号' })
  await editDialog.getByPlaceholder('留空表示不设置昵称').fill(renamed)
  await editDialog.locator('.el-select').click()
  await page.locator('.el-select-dropdown__item').filter({ hasText: '管理员' }).last().click()
  await editDialog.getByRole('button', { name: '保存' }).click()
  const editConfirm = page.locator('.el-message-box')
  await editConfirm.waitFor({ timeout: 5000 })
  await editConfirm.locator('textarea').fill('UI 验收：改昵称与角色')
  await editConfirm.getByRole('button', { name: '确认修改' }).click()
  await expectToast(page, '账号已更新')
  await row.getByText(renamed).waitFor({ timeout: 5000 })
  await row.getByText('管理员').waitFor({ timeout: 5000 })
  mark('编辑昵称与角色', { nickname: renamed, role: 'admin' })

  // 重置口令
  await row.getByRole('button', { name: '重置口令' }).click()
  const resetDialog = page.locator('.el-dialog').filter({ hasText: '重置口令' })
  await resetDialog.getByPlaceholder('8-64 位').fill('Probe-Pass-456')
  await resetDialog.getByPlaceholder('请再次输入新口令').fill('Probe-Pass-456')
  await resetDialog.getByLabel('操作原因（可选，会写入审计）').fill('UI 验收：重置口令')
  await resetDialog.getByRole('button', { name: '确认重置' }).click()
  await expectToast(page, '口令已重置')
  mark('重置口令')

  // 禁用 → 启用
  await row.getByRole('button', { name: '禁用' }).click()
  const disableBox = page.locator('.el-message-box')
  await disableBox.waitFor({ timeout: 5000 })
  await disableBox.locator('textarea').fill('UI 验收：禁用')
  await disableBox.getByRole('button', { name: '确认禁用' }).click()
  await expectToast(page, '已禁用')
  await row.getByText('禁用', { exact: true }).waitFor({ timeout: 5000 })
  mark('禁用账号')

  await row.getByRole('button', { name: '启用' }).click()
  const enableBox = page.locator('.el-message-box')
  await enableBox.waitFor({ timeout: 5000 })
  await enableBox.locator('textarea').fill('UI 验收：启用')
  await enableBox.getByRole('button', { name: '确认启用' }).click()
  await expectToast(page, '已启用')
  await row.getByText('启用', { exact: true }).waitFor({ timeout: 5000 })
  mark('启用账号')

  // 删除
  await row.getByRole('button', { name: '删除' }).click()
  const deleteBox = page.locator('.el-message-box')
  await deleteBox.waitFor({ timeout: 5000 })
  await deleteBox.locator('textarea').fill('UI 验收：删除')
  await deleteBox.getByRole('button', { name: '确认删除' }).click()
  await expectToast(page, '账号已删除')
  await row.waitFor({ state: 'detached', timeout: 8000 })
  mark('删除账号')

  // 审计块留在同页：至少能看到 delete/update/create 三类中的最新动作
  const audit = page.locator('[data-guide="admin-user-audit"]')
  await audit.getByText(`delete · ${username}`).waitFor({ timeout: 5000 })
  const auditText = await audit.innerText()
  const auditSignals = ['create', 'update', 'delete'].filter((action) => auditText.includes(`${action} · ${username}`))
  if (!auditSignals.includes('delete')) throw new Error(`审计块没有 delete · ${username}`)
  mark('审计块记录本次账号变更', { signals: auditSignals })

  // 列表已无该账号
  const finalList = await context.request.get(`${API}/auth/users`, {
    params: { keyword: username, page: 1, size: 20 },
  })
  const finalData = await finalList.json()
  if (finalData?.data?.total !== 0) throw new Error(`删除后仍能查到 ${username}，total=${finalData?.data?.total}`)
  mark('删除后后端列表已清空')

  await page.screenshot({ path: path.join(OUT, 'live-e2e-final.png') })
} catch (error) {
  failure = error
  if (page) {
    await page.screenshot({ path: path.join(OUT, 'live-e2e-failed.png') }).catch(() => {})
  }
  steps.push({ name: '失败', ok: false, error: String(error?.stack || error) })
} finally {
  // 清理中途失败留下的验收账号（只按本轮唯一 username 精确删）
  try {
    const r = await context.request.get(`${API}/auth/users`, {
      params: { keyword: username, page: 1, size: 20 },
    })
    const body = await r.json()
    for (const item of body?.data?.list || []) {
      await context.request.delete(`${API}/auth/users/${item.id}`, { params: { reason: 'UI 验收清理' } })
    }
  } catch {
    // 清理失败不覆盖主结果
  }
  await fs.mkdir(OUT, { recursive: true })
  await fs.writeFile(
    path.join(OUT, 'live-e2e.json'),
    JSON.stringify({ username, steps, failure: failure ? String(failure) : null }, null, 2),
  )
  await context.close()
  await browser.close()
}

if (failure) {
  console.error(`[live-e2e] FAILED: ${failure}`)
  process.exit(1)
}
console.log(`[live-e2e] PASS -> ${OUT}/live-e2e.json`)
