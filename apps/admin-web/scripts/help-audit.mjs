/**
 * 帮助文档页 UI 审计脚本（2026-11-22）
 *
 * 用法：
 *   node scripts/help-audit.mjs before|after
 *
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261122-help/<tag>-<state>.png / .json
 *
 * 口径：默认 / 搜索 / 空态 / 1024 / 第二屏都走真实后端，不发任何写请求；
 * 引导重放和 API 文档只捕获默认入口，不点真实导航。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261122-help')
const tag = process.argv[2] || 'before'

await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })

function jsonSafe(value) {
  return JSON.parse(JSON.stringify(value))
}

async function collect(page) {
  return jsonSafe(await page.evaluate(() => {
    const rect = (el) => {
      if (!el) return null
      const r = el.getBoundingClientRect()
      return {
        x: Math.round(r.x), y: Math.round(r.y),
        w: Math.round(r.width), h: Math.round(r.height),
        right: Math.round(r.right), bottom: Math.round(r.bottom),
      }
    }
    const heading = (el) => ({ tag: el.tagName, text: (el.innerText || '').trim(), ...rect(el) })
    const headings = [...document.querySelectorAll('.help-page h1, .help-page h2, .help-page h3, .help-page h4')].map(heading)
    const inputs = [...document.querySelectorAll('.help-page input')].map((el) => ({
      type: el.type,
      placeholder: el.placeholder,
      ariaLabel: el.getAttribute('aria-label'),
      ...rect(el),
    }))
    const anchors = [...document.querySelectorAll('.anchor-item')].map((el) => ({
      text: (el.innerText || '').trim(),
      href: el.getAttribute('href'),
      active: el.classList.contains('active'),
      ariaCurrent: el.getAttribute('aria-current'),
      ...rect(el),
    }))
    const replay = [...document.querySelectorAll('.replay-chip')].map((el) => ({
      text: (el.innerText || '').trim(),
      ariaLabel: el.getAttribute('aria-label'),
      ...rect(el),
    }))
    const sections = [...document.querySelectorAll('.section-card')].map((el) => ({
      id: el.id,
      title: (el.querySelector('.section-title')?.innerText || '').trim(),
      blocks: el.querySelectorAll('.block').length,
      tables: el.querySelectorAll('.config-table').length,
      ...rect(el),
    }))
    const page = document.querySelector('.help-page')
    const layout = document.querySelector('.layout-row')
    const sidebar = document.querySelector('.sidebar-card')
    const content = document.querySelector('.content-area')
    const header = document.querySelector('.header-card')
    const empty = document.querySelector('.empty-state')
    const main = document.querySelector('.el-main')
    const apiButton = [...document.querySelectorAll('.header-card button')].find((el) => {
      const label = el.getAttribute('aria-label') || el.innerText || ''
      return label.includes('API 文档')
    })
    const searchInput = document.querySelector('.sidebar-card input')
    return {
      headings,
      inputs,
      anchors,
      replay,
      sections,
      sectionCount: sections.length,
      empty: empty ? { text: (empty.innerText || '').trim(), ...rect(empty) } : null,
      page: rect(page),
      layout: rect(layout),
      sidebar: rect(sidebar),
      content: rect(content),
      header: rect(header),
      apiButton: apiButton ? {
        text: (apiButton.innerText || '').trim(),
        ariaLabel: apiButton.getAttribute('aria-label'),
        w: Math.round(apiButton.getBoundingClientRect().width),
        h: Math.round(apiButton.getBoundingClientRect().height),
      } : null,
      searchInput: searchInput ? {
        placeholder: searchInput.placeholder,
        ariaLabel: searchInput.getAttribute('aria-label'),
      } : null,
      searchMeta: document.querySelector('.search-meta')?.innerText?.trim() || '',
      overflow: {
        docScrollWidth: document.documentElement.scrollWidth,
        docClientWidth: document.documentElement.clientWidth,
      },
      scroll: main ? {
        top: Math.round(main.scrollTop),
        clientHeight: main.clientHeight,
        scrollHeight: main.scrollHeight,
      } : null,
      sidebarScroll: sidebar ? {
        top: Math.round(sidebar.scrollTop),
        clientHeight: sidebar.clientHeight,
        scrollHeight: sidebar.scrollHeight,
      } : null,
      tocCount: document.querySelectorAll('.anchor-item').length,
    }
  }))
}

async function capture(browser, state, options = {}, action) {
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
  await page.goto(`${BASE}/news/help`, { waitUntil: 'domcontentloaded' })
  await page.locator('[data-guide="help-page"]').waitFor({ timeout: 30_000 })
  await page.locator('#quickstart').waitFor({ timeout: 30_000 })
  await page.waitForTimeout(options.settle ?? 500)
  if (action) await action(page)
  if (options.waitAfterAction) await page.waitForTimeout(options.waitAfterAction)
  const metrics = await collect(page)
  metrics.console = errors
  await page.screenshot({ path: path.join(OUT, `${tag}-${state}.png`), fullPage: false })
  await fs.writeFile(path.join(OUT, `${tag}-${state}.json`), JSON.stringify(metrics, null, 2))
  console.log(`[audit] ${tag}-${state} ok`)
  await context.close()
}

try {
  await capture(browser, '1440-default')
  await capture(browser, '1024-default', { width: 1024, height: 900 })
  await capture(browser, '1440-lower', {}, async (page) => {
    await page.locator('#about').scrollIntoViewIfNeeded()
    await page.waitForTimeout(800)
  })
  await capture(browser, '1024-lower', { width: 1024, height: 900 }, async (page) => {
    await page.locator('#about').scrollIntoViewIfNeeded()
    await page.waitForTimeout(800)
  })
  await capture(browser, '1440-search', {}, async (page) => {
    const input = page.getByPlaceholder('搜索章节...')
    await input.fill('COS')
    await page.waitForTimeout(300)
  })
  await capture(browser, '1440-empty-search', {}, async (page) => {
    const input = page.getByPlaceholder('搜索章节...')
    await input.fill('zzzz-no-match')
    await page.waitForTimeout(300)
  })
  await capture(browser, '1440-search-from-bottom', {}, async (page) => {
    await page.locator('#about').scrollIntoViewIfNeeded()
    await page.waitForTimeout(500)
    const input = page.getByPlaceholder('搜索章节...')
    await input.fill('COS')
    await page.waitForTimeout(500)
  })
  await capture(browser, '1024-empty-search', { width: 1024, height: 900 }, async (page) => {
    const input = page.getByPlaceholder('搜索章节...')
    await input.fill('zzzz-no-match')
    await page.waitForTimeout(300)
  })
  await capture(browser, '1440-active-about', {}, async (page) => {
    await page.locator('.anchor-item').filter({ hasText: '关于 / 版本信息' }).click()
    await page.waitForFunction(() => {
      const el = document.querySelector('.el-main')
      return !!el && el.scrollTop + el.clientHeight >= el.scrollHeight - 2
    }, { timeout: 10_000 })
    await page.waitForTimeout(400)
  })
} finally {
  await browser.close()
}
