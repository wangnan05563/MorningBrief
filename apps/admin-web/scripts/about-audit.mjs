/**
 * 关于页 UI 审计脚本（2026-11-22）
 *
 * 用法：node scripts/about-audit.mjs before|after
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261122-about/<tag>-<state>.png / .json
 * 真实默认态与开源声明走真实后端；检查更新/升级态只 mock 只读接口，不发升级请求。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261122-about')
const tag = process.argv[2] || 'before'

await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })

const ok = (data) => ({ code: 0, message: 'ok', data })
const REPO = 'https://github.com/wangnan05563/MorningBrief'
const checkLatest = {
  current: 'v1.0.20260921.003',
  latest: 'v1.0.20260921.003',
  has_update: false,
  release_url: `${REPO}/releases`,
  checked_at: '2026-11-22T10:00:00',
  source: 'remote',
  published_at: '2026-09-21T00:00:00',
}
const checkNewer = {
  current: 'v1.0.20260921.003',
  latest: 'v1.0.20261101.001',
  has_update: true,
  release_url: `${REPO}/releases/tag/v1.0.20261101.001`,
  checked_at: '2026-11-22T10:00:00',
  source: 'remote',
  published_at: '2026-11-01T00:00:00',
}
const checkUnavailable = {
  current: 'v1.0.20260921.003',
  latest: 'v1.0.20260921.003',
  has_update: false,
  release_url: `${REPO}/releases`,
  checked_at: '2026-11-22T10:00:00',
  source: 'local',
  reason: 'rate_limited',
  error: '更新服务访问受限（GitHub 频率限制），请稍后重试',
}

function jsonSafe(value) {
  return JSON.parse(JSON.stringify(value))
}

async function collect(page) {
  return jsonSafe(await page.evaluate(() => {
    const rect = (el) => {
      if (!el) return null
      const r = el.getBoundingClientRect()
      return {
        x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
        right: Math.round(r.right), bottom: Math.round(r.bottom),
      }
    }
    const pageEl = document.querySelector('.about-page')
    const brand = document.querySelector('.brand-card')
    const meta = document.querySelector('.meta-card')
    const menu = document.querySelector('.menu-card')
    const update = document.querySelector('.update-btn-wrap')
    const headings = [...document.querySelectorAll('.about-page h1, .about-page h2, .about-page h3, .about-page h4')]
      .map((el) => ({ tag: el.tagName, text: (el.innerText || '').trim(), ...rect(el) }))
    const buttons = [...document.querySelectorAll('.about-page button')].map((el) => ({
      text: (el.innerText || '').trim(),
      ariaLabel: el.getAttribute('aria-label'),
      color: getComputedStyle(el).color,
      backgroundColor: getComputedStyle(el).backgroundColor,
      borderColor: getComputedStyle(el).borderColor,
      w: Math.round(el.getBoundingClientRect().width),
      h: Math.round(el.getBoundingClientRect().height),
      x: Math.round(el.getBoundingClientRect().x),
      y: Math.round(el.getBoundingClientRect().y),
    }))
    const menuItems = [...document.querySelectorAll('.menu-item')].map((el) => ({
      tag: el.tagName,
      text: (el.innerText || '').trim(),
      role: el.getAttribute('role'),
      tabIndex: el.tabIndex,
      href: el.getAttribute('href'),
      ...rect(el),
    }))
    const metaItems = [...document.querySelectorAll('.meta-item')].map((el) => ({
      label: el.querySelector('.meta-label')?.innerText?.trim() || '',
      value: el.querySelector('.meta-value')?.innerText?.trim() || '',
    }))
    const dialog = document.querySelector('.el-dialog')
    // Element Plus 把 role=dialog / aria-modal / aria-label 挂在 .el-overlay-dialog，
    // 只查 .el-dialog 会误判成「无对话框语义」；两处都记录，便于复核。
    const dialogOverlay = document.querySelector('.el-overlay-dialog')
    const licenseInput = dialog?.querySelector('input') || null
    const licenseItems = [...document.querySelectorAll('.license-item')]
    const licenseList = document.querySelector('.license-list')
    const statusRegions = [...document.querySelectorAll('.about-page [role="status"], .about-page [role="alert"]')]
      .map((el) => ({ role: el.getAttribute('role'), text: (el.innerText || '').trim(), ...rect(el) }))
    return {
      headings,
      buttons,
      menuItems,
      metaItems,
      page: rect(pageEl),
      brand: rect(brand),
      meta: rect(meta),
      menu: rect(menu),
      update: update ? {
        ...rect(update),
        text: (update.innerText || '').trim(),
        buttons: [...update.querySelectorAll('button')].map((el) => ({
          text: (el.innerText || '').trim(),
          ariaLabel: el.getAttribute('aria-label'),
          color: getComputedStyle(el).color,
          backgroundColor: getComputedStyle(el).backgroundColor,
          w: Math.round(el.getBoundingClientRect().width),
          h: Math.round(el.getBoundingClientRect().height),
        })),
      } : null,
      version: document.querySelector('.version-label')?.innerText?.trim() || '',
      metaRow: document.querySelector('.meta-row')?.innerText?.trim() || '',
      dialog: dialog ? {
        role: dialogOverlay?.getAttribute('role') || dialog.getAttribute('role'),
        ariaModal: dialogOverlay?.getAttribute('aria-modal') || dialog.getAttribute('aria-modal'),
        ariaLabel: dialogOverlay?.getAttribute('aria-label') || dialog.getAttribute('aria-label'),
        ...rect(dialog),
        inputPlaceholder: licenseInput?.placeholder || '',
        inputAriaLabel: licenseInput?.getAttribute('aria-label') || '',
        itemCount: licenseItems.length,
        emptyText: document.querySelector('.license-empty')?.innerText?.trim() || '',
        lastEmptyHasRole: document.querySelector('.license-empty')?.getAttribute('role') || null,
        listClientHeight: licenseList?.clientHeight || 0,
        listScrollHeight: licenseList?.scrollHeight || 0,
      } : null,
      statusRegions,
      overflow: {
        docScrollWidth: document.documentElement.scrollWidth,
        docClientWidth: document.documentElement.clientWidth,
      },
    }
  }))
}

async function capture(state, options = {}, hooks = {}) {
  const width = options.width || 1440
  const height = options.height || 900
  const context = await browser.newContext({ viewport: { width, height } })
  const login = await context.request.post(`${BASE}/news/admin/api/v1/auth/login`, {
    data: { username: 'admin', password: 'admin123' },
  })
  if (!login.ok()) throw new Error(`login failed: ${login.status()}`)
  const page = await context.newPage()
  await page.addInitScript(() => {
    localStorage.setItem('admin_role', 'admin')
    localStorage.setItem('admin_username', 'admin')
  })
  const errors = []
  page.on('console', (msg) => {
    if (msg.type() === 'warning' || msg.type() === 'error') errors.push({ type: msg.type(), text: msg.text() })
  })
  page.on('pageerror', (err) => errors.push({ type: 'pageerror', text: err.message }))
  if (hooks.routes) await hooks.routes(page)
  await page.goto(`${BASE}/news/about`, { waitUntil: 'domcontentloaded' })
  await page.locator('[data-guide="about-page"]').waitFor({ timeout: 30_000 })
  await page.locator('.menu-card').waitFor({ timeout: 30_000 })
  // 首屏 splash 的淡出层会在截图里留下半透明大字残影；等它真正 detach 再采样
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  if (options.waitVersion !== false) {
    await page.waitForFunction(
      () => !(document.querySelector('.version-label')?.textContent || '').includes('--'),
      { timeout: 5_000 },
    ).catch(() => {})
  }
  await page.waitForTimeout(options.settle ?? 300)
  if (hooks.action) await hooks.action(page)
  if (options.waitAfterAction) await page.waitForTimeout(options.waitAfterAction)
  const metrics = await collect(page)
  metrics.console = errors
  await page.screenshot({ path: path.join(OUT, `${tag}-${state}.png`), fullPage: false })
  await fs.writeFile(path.join(OUT, `${tag}-${state}.json`), JSON.stringify(metrics, null, 2))
  console.log(`[audit] ${tag}-${state} ok`)
  await context.close()
}

const mockCheck = (payload, delay = 0) => async (page) => {
  await page.route('**/admin/api/v1/about/check-update**', async (route) => {
    if (delay) await new Promise((resolve) => setTimeout(resolve, delay))
    await route.fulfill({ status: 200, json: ok(payload) })
  })
}

const mockCheckError = (status = 500) => async (page) => {
  await page.route('**/admin/api/v1/about/check-update**', (route) =>
    route.fulfill({ status, json: { code: status, message: '更新服务暂不可用' } }),
  )
}

try {
  await capture('1440-default')
  await capture('1024-default', { width: 1024, height: 900 })
  await capture('1440-check-loading', {}, {
    routes: mockCheck(checkLatest, 3000),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.waitForTimeout(250)
    },
  })
  await capture('1440-latest', {}, {
    routes: mockCheck(checkLatest),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.getByRole('button', { name: '已是最新', exact: true }).waitFor({ timeout: 5_000 })
    },
  })
  await capture('1440-newer', {}, {
    routes: mockCheck(checkNewer),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.getByRole('button', { name: /立即更新/ }).waitFor({ timeout: 5_000 })
    },
  })
  await capture('1024-newer', { width: 1024, height: 900 }, {
    routes: mockCheck(checkNewer),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.getByRole('button', { name: /立即更新/ }).waitFor({ timeout: 5_000 })
    },
  })
  await capture('1440-unavailable', {}, {
    routes: mockCheck(checkUnavailable),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.getByRole('button', { name: '无法确认，点击重试', exact: true }).waitFor({ timeout: 5_000 })
    },
  })
  await capture('1440-check-error', {}, {
    routes: mockCheckError(500),
    action: async (page) => {
      await page.getByRole('button', { name: '检查更新', exact: true }).click()
      await page.getByRole('button', { name: '服务异常，点击重试', exact: true }).waitFor({ timeout: 5_000 })
    },
  })
  await capture('1440-about-error', { waitVersion: false, settle: 800 }, {
    routes: async (page) => {
      await page.route('**/admin/api/v1/about', (route) => route.abort())
    },
  })
  await capture('1440-licenses', { waitAfterAction: 600 }, {
    action: async (page) => {
      await page.locator('.menu-item', { hasText: '开源软件声明' }).click()
      await page.locator('.el-dialog').waitFor({ timeout: 5_000 })
    },
  })
  await capture('1440-licenses-empty', { waitAfterAction: 600 }, {
    action: async (page) => {
      await page.locator('.menu-item', { hasText: '开源软件声明' }).click()
      await page.locator('.el-dialog').waitFor({ timeout: 5_000 })
      const input = page.locator('.el-dialog input')
      await input.fill('zzzz-no-license')
      await page.waitForTimeout(200)
    },
  })
  await capture('1024-licenses', { width: 1024, height: 900, waitAfterAction: 600 }, {
    action: async (page) => {
      await page.locator('.menu-item', { hasText: '开源软件声明' }).click()
      await page.locator('.el-dialog').waitFor({ timeout: 5_000 })
    },
  })
} finally {
  await browser.close()
}
