/**
 * 数据库维护页 UI 审计脚本
 *
 * 用法：
 *   node scripts/db-admin-audit.mjs before|after
 *
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261121-db-admin/<tag>-<state>.png / .json
 *
 * 说明：
 * - default / 1024 走真实后端，只发读请求，不点任何写操作。
 * - empty / load-error / many-tables / edit-dialog / import-dialog / delete-dialog 用 route mock。
 * - 每个状态独立 context，避免 localStorage / 滚动 / 弹窗互相污染。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const API = `${BASE}/news/admin/api/v1`
const OUT = path.resolve('../../docs/reviews/assets/20261121-db-admin')
const tag = process.argv[2] || 'before'

const ok = (data) => ({ code: 0, message: 'success', data })

async function login(context) {
  const r = await context.request.post(`${API}/auth/login`, {
    data: { username: 'admin', password: 'admin123' },
  })
  if (!r.ok()) throw new Error(`登录失败 ${r.status()} ${await r.text()}`)
  await context.addInitScript(() => {
    localStorage.setItem('admin_role', 'admin')
    localStorage.setItem('admin_username', 'admin')
  })
}

const schema = {
  columns: [
    { name: 'id', type: 'INTEGER', primary_key: true, sensitive: false, nullable: false },
    { name: 'config_key', type: 'VARCHAR(64)', primary_key: false, sensitive: false, nullable: false },
    { name: 'config_value', type: 'TEXT', primary_key: false, sensitive: true, nullable: true },
    { name: 'enabled', type: 'BOOLEAN', primary_key: false, sensitive: false, nullable: false },
    { name: 'description', type: 'VARCHAR(256)', primary_key: false, sensitive: false, nullable: true },
    { name: 'updated_at', type: 'DATETIME', primary_key: false, sensitive: false, nullable: true, auto_maintained: true },
    { name: 'created_at', type: 'DATETIME', primary_key: false, sensitive: false, nullable: true, auto_maintained: true },
  ],
}
const rows = {
  rows: [
    { id: 1, config_key: 'notify_admin_webhook', config_value: '***', enabled: 1, description: '管理员通知 webhook，用于接收系统告警', updated_at: '2026-11-20T09:00:00', created_at: '2026-10-01T09:00:00' },
    { id: 2, config_key: 'llm_preset_configs', config_value: '***', enabled: 1, description: '大模型预设配置，含供应商与密钥引用', updated_at: '2026-11-20T09:30:00', created_at: '2026-10-01T09:00:00' },
    { id: 3, config_key: 'tts_default_voice', config_value: 'zh_female_01', enabled: 1, description: '默认 TTS 音色', updated_at: '2026-11-20T10:00:00', created_at: '2026-10-01T09:00:00' },
  ],
  total: 3,
}
const tables = {
  ai_config: { name: 'ai_config', label: 'AI 配置', rows: 3 },
  workflow: { name: 'workflow', label: '工作流', rows: 8 },
  review: { name: 'review', label: '审核记录', rows: 128 },
  admin_user: { name: 'admin_user', label: '后台账号', rows: 4 },
  channel: { name: 'channel', label: '频道', rows: 12 },
}
const longTables = Array.from({ length: 24 }, (_, i) => ({
  name: `very_long_table_name_${String(i + 1).padStart(2, '0')}_with_suffix`,
  label: `非常长的数据表名称 ${String(i + 1).padStart(2, '0')} · 用于观察侧栏是否挤压`,
  rows: 1000 + i,
}))
const auditRows = [
  { created_at: '2026-11-20T10:00:00', action: 'update_row', target: 'ai_config', operator: 'admin', detail: { id: 1, changed: ['description'] } },
  { created_at: '2026-11-20T09:30:00', action: 'import_rows', target: 'ai_config', operator: 'admin', detail: { inserted: 2, skipped: 1 } },
]

async function mockCommon(page, { tablesData, selected = 'ai_config', schemaData = schema, rowsData = rows, importPreview, auditData = [] } = {}) {
  await page.route('**/admin/api/v1/db-admin/tables', (route) => {
    if (route.request().method() !== 'GET') return route.continue()
    return route.fulfill({ json: ok(tablesData || Object.values(tables)) })
  })
  await page.route(/\/db-admin\/tables\/[^/]+\/schema$/, (route) =>
    route.fulfill({ json: ok(schemaData) }))
  await page.route(/\/db-admin\/tables\/[^/]+\/rows(\?|$)/, (route) => {
    const method = route.request().method()
    if (method === 'GET') return route.fulfill({ json: ok(rowsData) })
    return route.continue()
  })
  await page.route(/\/db-admin\/tables\/[^/]+\/cascade-preview$/, (route) =>
    route.fulfill({
      json: ok({
        relations: [
          { table: 'workflow', action: 'cascade', description: '工作流会随频道删除', count: 2 },
          { table: 'review', action: 'keep', description: '审核记录保留但会解除频道归属', count: 5 },
        ],
        total_affected: 7,
        undeclared_downstream: '未声明下游表：play_log，删除后可能留下孤儿行',
      }),
    }))
  await page.route(/\/db-admin\/tables\/[^/]+\/import\/preview$/, (route) =>
    route.fulfill({ json: ok(importPreview || {
      mode: 'insert', total: 3, to_insert: 2, to_update: 0, error_rows: 1, conflicts: 1,
      errors: [{ row: 3, error: '缺少必填列 config_key' }],
      notices: [{ row: 2, message: '敏感列 config_value 会被忽略' }],
    }) }))
  await page.route('**/admin/api/v1/db-admin/audit-log*', (route) =>
    route.fulfill({ json: ok(auditData) }))
  await page.route('**/admin/api/v1/about/check-update', (route) =>
    route.fulfill({ json: ok({ has_update: false, latest_version: '', download_url: '' }) }))
}

async function waitForVisibleDialog(page, expectedTitle) {
  const overlay = page.locator('.el-overlay-dialog:visible').last()
  await overlay.waitFor({ state: 'visible', timeout: 5000 })
  await page.waitForFunction(
    (title) => {
      const dialogs = [...document.querySelectorAll('.el-overlay-dialog[role="dialog"]')]
      return dialogs.some((d) => {
        const visible = getComputedStyle(d.parentElement).display !== 'none'
        return visible && (d.querySelector('.el-dialog__title')?.innerText || '').includes(title)
      })
    },
    expectedTitle,
    { timeout: 5000 },
  )
}

async function open(browser, { width = 1440, height = 900, setup } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, locale: 'zh-CN' })
  await login(context)
  const page = await context.newPage()
  if (setup) {
    await setup(page)
  }
  await page.goto(`${BASE}/news/db-admin`, { waitUntil: 'domcontentloaded' })
  // T00827 启动画面会遮住页面，且首屏要等后端 readiness；先等它移除再断言页面可见。
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 90000 }).catch(() => {})
  await page.waitForSelector('[data-guide="db-admin-page"]', { timeout: 90000 })
  await page.waitForTimeout(1200)
  return { context, page }
}

async function metrics(page) {
  return page.evaluate(() => {
    const parse = (s) => {
      const m = String(s || '').match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/)
      return m ? [+m[1], +m[2], +m[3]] : null
    }
    const lum = (c) => {
      const v = c.map((x) => {
        const y = x / 255
        return y <= 0.03928 ? y / 12.92 : ((y + 0.055) / 1.055) ** 2.4
      })
      return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2]
    }
    const ratio = (fg, bg) => {
      const a = parse(fg); const b = parse(bg)
      if (!a || !b) return null
      const l1 = lum(a); const l2 = lum(b)
      return Math.round(((Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)) * 100) / 100
    }
    const bgOf = (el) => {
      let n = el
      while (n) {
        const s = getComputedStyle(n)
        const c = s.backgroundColor
        if (c && c !== 'rgba(0, 0, 0, 0)' && c !== 'transparent') return c
        n = n.parentElement
      }
      return 'rgb(255,255,255)'
    }
    const rect = (el) => {
      if (!el) return null
      const r = el.getBoundingClientRect()
      return { x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bottom: Math.round(r.bottom) }
    }
    const textInfo = (el) => {
      if (!el) return null
      const s = getComputedStyle(el)
      return { text: (el.innerText || '').trim().slice(0, 120), color: s.color, bg: bgOf(el), ratio: ratio(s.color, bgOf(el)), ...rect(el) }
    }
    const buttons = [...document.querySelectorAll('button')].map((b) => ({
      ...textInfo(b),
      aria: b.getAttribute('aria-label'),
      title: b.getAttribute('title'),
      disabled: b.disabled,
      iconOnly: !b.innerText.trim(),
      cls: b.className,
    }))
    const sidebar = document.querySelector('.sidebar')
    const tableItems = [...document.querySelectorAll('.table-item')].map((el) => ({
      ...textInfo(el),
      role: el.getAttribute('role'),
      tabindex: el.getAttribute('tabindex'),
      active: el.classList.contains('active'),
      label: el.querySelector('.table-label')?.innerText.trim() || '',
    }))
    const inputs = [...document.querySelectorAll('input, textarea')].map((i) => ({
      type: i.type || i.tagName.toLowerCase(),
      placeholder: i.placeholder || '',
      aria: i.getAttribute('aria-label'),
      labels: [...(i.labels || [])].map((l) => l.innerText.trim()),
      value: i.value,
      disabled: i.disabled,
      ...rect(i),
    }))
    const headings = [...document.querySelectorAll('h1,h2,h3,h4,h5,h6,[role="heading"]')].map((h) => ({ tag: h.tagName, text: h.innerText.trim().slice(0, 60), cls: h.className }))
    const regions = [...document.querySelectorAll('[role="region"]')].map((r) => ({ name: r.getAttribute('aria-label'), labelledby: r.getAttribute('aria-labelledby'), cls: r.className }))
    const current = document.querySelector('.current-table')
    const table = document.querySelector('.data-table')
    const tableWrap = table?.querySelector('.el-scrollbar__wrap') || table?.querySelector('.el-table__body-wrapper')
    const headers = [...document.querySelectorAll('.data-table th')].map((th) => ({ text: th.innerText.replace(/\s+/g, ' ').trim().slice(0, 50), ...rect(th) }))
    const cells = [...document.querySelectorAll('.data-table .el-table__body-wrapper td')].slice(0, 18).map((td) => ({ text: (td.innerText || '').trim().slice(0, 80), ...rect(td) }))
    const dialogs = [...document.querySelectorAll('.el-overlay-dialog[role="dialog"]')].map((d) => ({
      visible: getComputedStyle(d.parentElement).display !== 'none',
      title: d.querySelector('.el-dialog__title')?.innerText.trim() || '',
      aria: d.getAttribute('aria-label'),
      labelledby: d.getAttribute('aria-labelledby'),
      modal: d.getAttribute('aria-modal'),
      ...rect(d),
      text: (d.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 300),
    }))
    const formItems = [...document.querySelectorAll('.el-dialog .el-form-item')].map((f) => ({
      label: f.querySelector('.el-form-item__label')?.innerText.trim() || '',
      inputAria: f.querySelector('input')?.getAttribute('aria-label') || '',
      hint: f.querySelector('.field-hint')?.innerText.replace(/\s+/g, ' ').trim().slice(0, 100) || '',
      ...rect(f),
    }))
    const pagination = document.querySelector('.pagination .el-pagination')
    const audit = document.querySelector('[data-guide="backup-audit"]') || document.querySelector('.audit-trail')
    const loadError = document.querySelector('.list-load-error')
    const emptyText = [...document.querySelectorAll('.el-empty__description')].map((e) => e.innerText.trim())
    return {
      url: location.href,
      viewport: { w: innerWidth, h: innerHeight },
      overflow: { docScrollWidth: document.documentElement.scrollWidth, docClientWidth: document.documentElement.clientWidth },
      sidebar: sidebar ? rect(sidebar) : null,
      content: document.querySelector('.content-area') ? rect(document.querySelector('.content-area')) : null,
      current: current ? { ...textInfo(current) } : null,
      buttons,
      tableItems,
      inputs,
      headings,
      regions,
      headers,
      cells,
      table: table ? {
        ...rect(table),
        wrap: tableWrap ? { ...rect(tableWrap), scrollWidth: tableWrap.scrollWidth, clientWidth: tableWrap.clientWidth } : null,
      } : null,
      pagination: pagination ? { ...rect(pagination), text: pagination.innerText.replace(/\s+/g, ' ').trim() } : null,
      dialogs,
      formItems,
      audit: audit ? { ...textInfo(audit), text: audit.innerText.replace(/\s+/g, ' ').trim().slice(0, 200) } : null,
      loadError: loadError ? { ...textInfo(loadError), text: loadError.innerText.replace(/\s+/g, ' ').trim().slice(0, 200) } : null,
      emptyText,
    }
  })
}

async function capture(browser, name, opts = {}, action) {
  const only = process.env.AUDIT_ONLY?.split(',').filter(Boolean)
  if (only?.length && !only.includes(name)) return
  const actionFn = action || opts.action
  const { context, page } = await open(browser, { ...opts, action: undefined })
  try {
    if (actionFn) {
      console.log(`[audit] action ${name} start`)
      await actionFn(page)
      console.log(`[audit] action ${name} done`)
    }
    await page.waitForTimeout(300)
    await page.screenshot({ path: path.join(OUT, `${tag}-${name}.png`), fullPage: false })
    const data = await metrics(page)
    await fs.writeFile(path.join(OUT, `${tag}-${name}.json`), JSON.stringify(data, null, 2))
    console.log(`[audit] ${tag}-${name} ok`)
  } finally {
    await context.close()
  }
}

await fs.mkdir(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  await capture(browser, '1440-default', {})
  await capture(browser, '1024-default', { width: 1024, height: 900 })

  await capture(browser, '1440-empty', { setup: (page) => mockCommon(page, { tablesData: [] }) })

  await capture(browser, '1440-load-error', {
    setup: async (page) => {
      await mockCommon(page, {})
      await page.route('**/admin/api/v1/db-admin/tables', (route) =>
        route.fulfill({ status: 500, json: { code: 500, message: '数据表清单读取失败（模拟）' } }))
    },
  })

  await capture(browser, '1440-many-tables', {
    setup: (page) => mockCommon(page, {
      tablesData: longTables,
      schemaData: schema,
      rowsData: { rows: [], total: 0 },
    }),
  })

  await capture(browser, '1440-search-empty', {
    setup: (page) => mockCommon(page, {}),
    action: async (page) => {
      await page.locator('.table-item').first().waitFor({ state: 'visible', timeout: 5000 })
      const input = page.locator('.table-search input')
      await input.fill('zzz-不存在')
      await page.waitForFunction(() => document.querySelectorAll('.table-item').length === 0, { timeout: 5000 })
      await page.waitForTimeout(300)
    },
  })

  await capture(browser, '1440-edit-dialog', {
    setup: (page) => mockCommon(page, {}),
    action: async (page) => {
      const edit = page.locator('.data-table .el-table__body-wrapper').getByRole('button', { name: '编辑' }).first()
      await edit.waitFor({ state: 'visible', timeout: 5000 })
      await edit.click()
      await waitForVisibleDialog(page, '编辑行')
      await page.waitForTimeout(600)
    },
  })

  await capture(browser, '1440-import-dialog', {
    setup: (page) => mockCommon(page, {}),
    action: async (page) => {
      await page.getByRole('button', { name: '导入' }).click()
      await waitForVisibleDialog(page, '导入数据')
      const dialog = page.locator('.el-overlay-dialog:visible')
      await dialog.getByPlaceholder(/粘贴 CSV 内容/).fill('id,config_key,config_value\n4,new_key,new_value')
      await dialog.getByRole('button', { name: '预览' }).click()
      await dialog.locator('.import-preview').waitFor({ state: 'visible', timeout: 5000 })
      await page.waitForTimeout(300)
    },
  })

  await capture(browser, '1440-delete-dialog', {
    setup: (page) => mockCommon(page, {}),
    action: async (page) => {
      const del = page.locator('.data-table .el-table__body-wrapper').getByRole('button', { name: '删除' }).first()
      await del.waitFor({ state: 'visible', timeout: 5000 })
      await del.click()
      await waitForVisibleDialog(page, '确认删除')
      await page.locator('.el-overlay-dialog:visible .cascade-preview').waitFor({ state: 'visible', timeout: 5000 })
      await page.waitForTimeout(300)
    },
  })

  await capture(browser, '1440-audit-dialog', {
    setup: (page) => mockCommon(page, { auditData: auditRows }),
    action: async (page) => {
      await page.getByRole('button', { name: '审计日志', exact: true }).click()
      await waitForVisibleDialog(page, '审计日志')
      await page.waitForTimeout(300)
    },
  })
} finally {
  await browser.close()
}
