/**
 * 系统清理页 UI 审计脚本（2026-11-22）
 *
 * 用法：
 *   node scripts/system-cleanup-audit.mjs before|after
 *
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261122-system-cleanup/<tag>-<state>.png / .json
 *
 * 口径：
 * - default / lower / preview-cache-real 走真实后端，只发 GET 与 dry_run 预览，不执行任何真实清理。
 * - 其余状态用受控 mock，覆盖失败、目标切换、确认框、后台任务与窄屏危险按钮。
 * - 每个状态独立 context，避免 localStorage / 滚动 / 弹窗互相污染。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const API = `${BASE}/news/admin/api/v1`
const OUT = path.resolve('../../docs/reviews/assets/20261122-system-cleanup')
const tag = process.argv[2] || 'before'

const ok = (data) => ({ code: 0, message: 'success', data })

const statusPayload = {
  db: {
    db_size_mb: 12.5,
    playlog_count: 8121,
    workflow_count: 30,
    review_count: 44,
    blacklist_count: 2,
    dedup_count: 188,
    ai_usage_count: 900,
    inbox_count: 21,
  },
  logs: { total_size_mb: 3.2, file_count: 7, oldest: '2026-10-01' },
  cache: { ttlcache_count: 5, pycache_count: 3, pycache_mb: 0.42, temp_files: 2 },
  retention: { admin_inbox_days: 90 },
}

const auditItems = [
  {
    id: 1,
    category: 'maintenance',
    action: 'cleanup_database',
    target: 'old_playlogs',
    operator: 'admin',
    detail: { days: 30, cleaned_count: 8, reason: '磁盘告警，清理过期播放日志' },
    created_at: '2026-11-21T09:30:00',
  },
  {
    id: 2,
    category: 'maintenance',
    action: 'cleanup_cache',
    target: 'pycache',
    operator: 'ops01',
    detail: { cleaned_count: 3 },
    created_at: '2026-11-20T18:05:00',
  },
]

const taskSubmitted = (state = 'running') => ok({
  task_id: 'task-audit-1',
  category: 'database',
  target: 'old_playlogs',
  state,
  merged: false,
  elapsed_ms: 800,
  result: null,
  error: null,
})

const taskSucceeded = ok({
  task_id: 'task-audit-1',
  category: 'database',
  target: 'old_playlogs',
  state: 'succeeded',
  merged: false,
  elapsed_ms: 1800,
  result: {
    target: 'old_playlogs',
    days: 30,
    dry_run: false,
    cleaned: ['播放日志 已删除 8 条（30 天前）'],
    errors: [],
    total_deleted: 8,
  },
  error: null,
})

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

async function mockBase(page, { statusDelay = 0, audit = true } = {}) {
  await page.route(`${API}/maintenance/status*`, async (route) => {
    if (statusDelay) await new Promise((r) => setTimeout(r, statusDelay))
    return route.fulfill({ json: ok(statusPayload) })
  })
  if (audit) {
    await page.route(`${API}/audit-logs*`, (route) =>
      route.fulfill({ json: ok({ items: auditItems, total: auditItems.length, page: 1, page_size: 5 }) }))
  }
  await page.route(`${API}/m/maintenance-status`, (route) =>
    route.fulfill({ json: ok({ enabled: false, reason: null, by: null, at: null }) }))
  await page.route(`${API}/m/emergency/audit*`, (route) =>
    route.fulfill({ json: ok({ items: [] }) }))
}

async function open(browser, { width = 1440, height = 900, setup, settle = 1000 } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, locale: 'zh-CN' })
  await login(context)
  const page = await context.newPage()
  if (setup) await setup(page)
  await page.goto(`${BASE}/news/maintenance`, { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 90_000 }).catch(() => {})
  await page.waitForSelector('[data-guide="maintenance-page"]', { timeout: 90_000 })
  return { context, page, settle }
}

async function controlNames(page) {
  const out = []
  for (const role of ['combobox', 'switch', 'spinbutton', 'button']) {
    const loc = page.getByRole(role)
    const count = await loc.count()
    for (let i = 0; i < count; i += 1) {
      const node = loc.nth(i)
      const snap = await node.ariaSnapshot().catch(() => '')
      const first = snap.split('\n')[0].trim()
      out.push({ role, aria: await node.getAttribute('aria-label').catch(() => null), snapshot: first })
    }
  }
  return out
}

async function metrics(page) {
  const controls = await controlNames(page)
  return page.evaluate((controlsArg) => {
    const rect = (el) => {
      if (!el) return null
      const r = el.getBoundingClientRect()
      return {
        x: Math.round(r.x),
        y: Math.round(r.y),
        w: Math.round(r.width),
        h: Math.round(r.height),
        right: Math.round(r.right),
        bottom: Math.round(r.bottom),
      }
    }
    const text = (el) => (el?.innerText || '').replace(/\s+/g, ' ').trim()
    const pageEl = document.querySelector('[data-guide="maintenance-page"]')
    const main = document.querySelector('.main-content')
    const cards = [...document.querySelectorAll('.cleanup-card')].map((el) => ({
      cls: el.className,
      ...rect(el),
      text: text(el).slice(0, 180),
    }))
    const cleanupCards = [...document.querySelectorAll('.cleanup-section .cleanup-card')].map((el) => ({
      title: el.querySelector('.card-header')?.innerText.trim() || '',
      ...rect(el),
      contentWidth: rect(el)?.w ? rect(el).w - 48 : null,
    }))
    const buttons = [...document.querySelectorAll('button')].map((el) => ({
      text: text(el),
      aria: el.getAttribute('aria-label'),
      title: el.getAttribute('title'),
      iconOnly: !el.innerText.trim(),
      disabled: el.disabled,
      ...rect(el),
    }))
    const dialogs = [...document.querySelectorAll('.el-message-box')].map((el) => ({
      visible: getComputedStyle(el).display !== 'none',
      text: text(el),
      ...rect(el),
    }))
    const toasts = [...document.querySelectorAll('.el-message')].map((el) => text(el))
    const headings = [...document.querySelectorAll('h1,h2,h3,h4,h5,h6')].map((el) => ({
      tag: el.tagName,
      text: text(el),
      cls: el.className,
    }))
    const regions = [...document.querySelectorAll('[role="region"],[role="status"],[role="alert"]')].map((el) => ({
      role: el.getAttribute('role'),
      label: el.getAttribute('aria-label'),
      cls: el.className,
      text: text(el).slice(0, 100),
    }))
    return {
      url: location.href,
      viewport: { w: innerWidth, h: innerHeight },
      page: rect(pageEl),
      main: main ? { ...rect(main), scrollTop: main.scrollTop, scrollHeight: main.scrollHeight, clientHeight: main.clientHeight } : null,
      overflow: {
        docScrollWidth: document.documentElement.scrollWidth,
        docClientWidth: document.documentElement.clientWidth,
      },
      headings,
      buttons,
      cards,
      cleanupCards,
      statusCards: [...document.querySelectorAll('.stat-card')].map((el) => ({
        ...rect(el),
        text: text(el),
      })),
      selects: [...document.querySelectorAll('.el-select')].map((el) => ({ ...rect(el), text: text(el) })),
      statusSection: document.querySelector('.status-section') ? rect(document.querySelector('.status-section')) : null,
      statusLoading: document.querySelector('[data-guide="status-loading"]') ? text(document.querySelector('[data-guide="status-loading"]')) : null,
      results: [...document.querySelectorAll('.cleanup-result')].map((el) => ({ ...rect(el), text: text(el) })),
      taskProgress: document.querySelector('[data-guide="maintenance-task-progress"]')
        ? {
            ...rect(document.querySelector('[data-guide="maintenance-task-progress"]')),
            text: text(document.querySelector('[data-guide="maintenance-task-progress"]')),
            role: document.querySelector('[data-guide="maintenance-task-progress"]').getAttribute('role'),
          }
        : null,
      dialogs,
      toasts,
      loadError: document.querySelector('[data-guide="maintenance-page"] > .list-load-error')
        ? text(document.querySelector('[data-guide="maintenance-page"] > .list-load-error')).slice(0, 240)
        : null,
      statusStamp: document.querySelector('.status-stamp') ? text(document.querySelector('.status-stamp')) : null,
      audit: document.querySelector('[data-guide="maintenance-audit"]') ? text(document.querySelector('[data-guide="maintenance-audit"]')).slice(0, 300) : null,
      emergency: document.querySelector('[data-guide="emergency-stop"]') ? text(document.querySelector('[data-guide="emergency-stop"]')).slice(0, 220) : null,
      alert: document.querySelector('.alert-block') ? text(document.querySelector('.alert-block')).slice(0, 220) : null,
      controls: controlsArg,
    }
  }, controls)
}

async function capture(browser, name, opts = {}, action) {
  const only = process.env.AUDIT_ONLY?.split(',').filter(Boolean)
  if (only?.length && !only.includes(name)) return
  const actionFn = action || opts.action
  const { context, page, settle } = await open(browser, opts)
  try {
    await page.waitForTimeout(opts.settle ?? settle)
    if (opts.waitStatus) {
      await page.locator('.status-section').waitFor({ state: 'visible', timeout: 10_000 }).catch(() => {})
    }
    if (actionFn) await actionFn(page)
    await page.waitForTimeout(300)
    // 动作后的鼠标常停在触发按钮上，Element Plus 的 tooltip 会盖住结果块；
    // 把指针移回标题栏再截图，证据只保留页面状态。
    await page.mouse.move(1300, 80).catch(() => {})
    await page.waitForTimeout(500)
    await page.screenshot({ path: path.join(OUT, `${tag}-${name}.png`), fullPage: false })
    const data = await metrics(page)
    await fs.writeFile(path.join(OUT, `${tag}-${name}.json`), JSON.stringify(data, null, 2))
    console.log(`[audit] ${tag}-${name} ok`)
  } finally {
    await context.close()
  }
}

async function pickDbTarget(page, label) {
  const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
  await dbCard.locator('.el-select').first().click()
  await page.locator('.el-select-dropdown__item').filter({ hasText: label }).first().click()
  return dbCard
}

async function scrollLower(page) {
  await page.locator('.main-content').evaluate((el) => {
    el.scrollTop = 900
  })
  await page.waitForTimeout(400)
}

await fs.mkdir(OUT, { recursive: true })
const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  await capture(browser, '1440-default', { waitStatus: true })
  await capture(browser, '1024-default', { width: 1024, height: 900, waitStatus: true })
  await capture(browser, '1440-lower', { waitStatus: true }, async (page) => { await scrollLower(page) })
  await capture(browser, '1024-lower', { width: 1024, height: 900, waitStatus: true }, async (page) => { await scrollLower(page) })

  await capture(browser, '1440-loading', {
    setup: (page) => mockBase(page, { statusDelay: 3000 }),
    settle: 250,
  })

  await capture(browser, '1440-status-error', {
    setup: async (page) => {
      await mockBase(page)
      await page.route(`${API}/maintenance/status*`, (route) => route.abort())
    },
    settle: 700,
  })

  await capture(browser, '1440-stale-confirm', {
    setup: async (page) => {
      await mockBase(page)
      await page.route(`${API}/maintenance/database`, async (route) => {
        const body = JSON.parse(route.request().postData() || '{}')
        if (body.dry_run) {
          return route.fulfill({
            json: ok({
              target: 'old_playlogs',
              days: 30,
              dry_run: true,
              cleaned: ['旧播放日志：将删除 999 条（30 天前）'],
              errors: [],
            }),
          })
        }
        return route.fulfill({ json: taskSubmitted() })
      })
      await page.route(`${API}/maintenance/tasks/**`, (route) => route.fulfill({ json: taskSucceeded }))
    },
    action: async (page) => {
      const dbCard = await pickDbTarget(page, '旧播放日志')
      await dbCard.getByRole('button', { name: '预览清理' }).click()
      await dbCard.locator('.cleanup-result').waitFor({ state: 'visible', timeout: 5000 })
      // 换成完全不同口径的目标：旧预览必须随之失效
      await dbCard.locator('.el-select').first().click()
      await page.locator('.el-select-dropdown__item').filter({ hasText: '无主素材删除' }).first().click()
      await page.waitForTimeout(300)
      await dbCard.locator('.el-switch').click()
      await dbCard.getByRole('button', { name: /立即执行清理/ }).click()
      await page.locator('.el-message-box').waitFor({ state: 'visible', timeout: 5000 })
    },
  })

  await capture(browser, '1440-preview-cache-real', { waitStatus: true }, async (page) => {
    const card = page.locator('.cleanup-card').filter({ hasText: '缓存清理' })
    await card.getByRole('button', { name: '预览清理' }).click()
    await card.locator('.cleanup-result').waitFor({ state: 'visible', timeout: 10_000 })
  })

  await capture(browser, '1440-preview-db-real', { waitStatus: true }, async (page) => {
    const card = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
    await card.locator('.el-select').first().click()
    await page.locator('.el-select-dropdown__item').filter({ hasText: '旧播放日志' }).first().click()
    await card.getByRole('button', { name: '预览清理' }).click()
    await card.locator('.cleanup-result').waitFor({ state: 'visible', timeout: 10_000 })
  })

  await capture(browser, '1440-preview-log-real', { waitStatus: true }, async (page) => {
    const card = page.locator('.cleanup-card').filter({ hasText: '日志清理' })
    await card.getByRole('button', { name: '预览清理' }).click()
    await card.locator('.cleanup-result').waitFor({ state: 'visible', timeout: 10_000 })
  })

  await capture(browser, '1024-danger', {
    width: 1024,
    height: 900,
    setup: (page) => mockBase(page),
    action: async (page) => {
      const dbCard = page.locator('.cleanup-card').filter({ hasText: '数据库清理' })
      await dbCard.locator('.el-switch').click()
    },
  })

  await capture(browser, '1440-task-running', {
    setup: async (page) => {
      await mockBase(page)
      await page.route(`${API}/maintenance/database`, async (route) => {
        const body = JSON.parse(route.request().postData() || '{}')
        if (body.dry_run) {
          return route.fulfill({
            json: ok({
              target: body.target,
              days: body.days,
              dry_run: true,
              cleaned: ['播放日志：将删除 7 条（30 天前）'],
              errors: [],
            }),
          })
        }
        return route.fulfill({ json: taskSubmitted() })
      })
      await page.route(`${API}/maintenance/tasks/**`, (route) => route.fulfill({
        json: ok({
          task_id: 'task-audit-1',
          category: 'database',
          target: 'old_playlogs',
          state: 'running',
          merged: false,
          elapsed_ms: 2400,
          result: null,
          error: null,
        }),
      }))
    },
    action: async (page) => {
      const dbCard = await pickDbTarget(page, '旧播放日志')
      await dbCard.getByRole('button', { name: '预览清理' }).click()
      await dbCard.locator('.cleanup-result').waitFor({ state: 'visible', timeout: 5000 })
      await dbCard.locator('.el-switch').click()
      await dbCard.getByRole('button', { name: /立即执行清理/ }).click()
      await page.locator('.el-message-box').getByRole('button', { name: '确认执行' }).click()
      await page.locator('[data-guide="maintenance-task-progress"]').waitFor({ state: 'visible', timeout: 5000 })
      await page.waitForTimeout(2500)
    },
  })
} finally {
  await browser.close()
}
