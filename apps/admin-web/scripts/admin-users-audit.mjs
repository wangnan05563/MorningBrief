/**
 * 后台账号（用户管理）页 UI 审计脚本
 *
 * 用法：
 *   node scripts/admin-users-audit.mjs before
 *   node scripts/admin-users-audit.mjs after
 *
 * 前置：Vite 5181、后端 8000（本地临时库或开发库）、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261121-admin-users/<tag>-<state>.png / .json
 *
 * 说明：
 * - populated 状态走真实后端；empty / error / audit-empty 用 Playwright route mock 注入。
 * - 每个状态独立 context，避免 localStorage / 页面滚动互相污染。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const API = `${BASE}/news/admin/api/v1`
const OUT = path.resolve('../../docs/reviews/assets/20261121-admin-users')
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

async function newPage(browser, { width = 1440, height = 900, mockUsers, mockAudit } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, locale: 'zh-CN' })
  await login(context)
  const page = await context.newPage()
  if (mockUsers) {
    await page.route(/\/admin\/api\/v1\/auth\/users(\/|\?|$)/, async (route) => {
      if (route.request().method() !== 'GET') return route.continue()
      if (mockUsers === 'error') {
        return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 500, message: '账号列表读取失败（模拟）' }) })
      }
      if (mockUsers === 'many') {
        const url = new URL(route.request().url())
        const pageNo = Math.max(1, Number(url.searchParams.get('page') || 1) || 1)
        const size = Math.max(1, Number(url.searchParams.get('size') || 20) || 20)
        const keyword = (url.searchParams.get('keyword') || '').trim().toLowerCase()
        const rows = Array.from({ length: 120 }, (_, i) => ({
          id: i + 10,
          username: `pager_user_${String(i + 1).padStart(3, '0')}`,
          nickname: `分页测试 ${i + 1}`,
          role: i % 7 === 0 ? 'admin' : 'operator',
          status: i % 9 === 0 ? 0 : 1,
          last_login_at: '2026-11-20T10:00:00+08:00',
          created_at: '2026-10-01T09:00:00+08:00',
        })).filter((row) => !keyword || row.username.includes(keyword) || row.nickname.includes(keyword))
        const start = (pageNo - 1) * size
        return route.fulfill({ json: ok({ list: rows.slice(start, start + size), total: rows.length, page: pageNo, size }) })
      }
      return route.fulfill({ json: ok({ list: [], total: 0, page: 1, size: 20 }) })
    })
  }
  if (mockAudit) {
    await page.route(`${API}/audit-logs*`, (route) => route.fulfill({ json: ok({ items: [], total: 0, page: 1, page_size: 5 }) }))
  }
  await page.goto(`${BASE}/news/system/users`, { waitUntil: 'domcontentloaded' })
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
      const a = parse(fg)
      const b = parse(bg)
      if (!a || !b) return null
      const l1 = lum(a)
      const l2 = lum(b)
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
      return { text: (el.innerText || '').trim().slice(0, 80), color: s.color, bg: bgOf(el), ratio: ratio(s.color, bgOf(el)), ...rect(el) }
    }
    const table = document.querySelector('[data-guide="admin-users-table"]')
    const actionButtons = [...document.querySelectorAll('.el-table__body-wrapper button, .el-table__fixed-right button')]
      .map((b) => ({ ...textInfo(b), aria: b.getAttribute('aria-label'), disabled: b.disabled }))
    const primary = [...document.querySelectorAll('.top-bar .el-button')].map(textInfo)
    const inputs = [...document.querySelectorAll('.top-bar input, .el-dialog input')].map((i) => ({
      placeholder: i.placeholder,
      aria: i.getAttribute('aria-label'),
      labels: [...(i.labels || [])].map((l) => l.innerText.trim()),
      type: i.type,
      ...rect(i),
    }))
    const headings = [...document.querySelectorAll('h1,h2,h3,h4,h5,h6,[role="heading"]')].map((h) => ({
      tag: h.tagName,
      text: h.innerText.trim().slice(0, 40),
      cls: h.className,
    }))
    const regions = [...document.querySelectorAll('[role="region"]')].map((r) => ({ name: r.getAttribute('aria-label'), cls: r.className }))
    const tags = [...document.querySelectorAll('.el-table__body .el-tag')].slice(0, 8).map(textInfo)
    const audit = document.querySelector('[data-guide="admin-user-audit"]')
    const auditHead = audit?.querySelector('.audit-trail__title')
    const auditRefresh = audit?.querySelector('.audit-trail__refresh')
    const dialogs = [...document.querySelectorAll('.el-overlay-dialog[role="dialog"]')].map((d) => ({
      title: d.querySelector('.el-dialog__title')?.innerText.trim() || '',
      aria: d.getAttribute('aria-label'),
      labelledby: d.getAttribute('aria-labelledby'),
      modal: d.getAttribute('aria-modal'),
      ...rect(d),
    }))
    const tableWrap = table?.querySelector('.el-scrollbar__wrap, .el-table__body-wrapper')
    const pager = document.querySelector('.pager .el-pagination')
    const hint = document.querySelector('.table-scroll-hint')
    return {
      url: location.href,
      viewport: { w: innerWidth, h: innerHeight },
      overflow: { docScrollWidth: document.documentElement.scrollWidth, docClientWidth: document.documentElement.clientWidth },
      pager: pager ? {
        ...rect(pager),
        text: pager.innerText.replace(/\s+/g, ' ').trim(),
        current: pager.querySelector('.el-pager li.is-active')?.innerText.trim() || null,
      } : null,
      hint: hint ? { text: hint.innerText.trim(), display: getComputedStyle(hint).display, ...rect(hint) } : null,
      primary,
      inputs,
      headings,
      regions,
      dialogs,
      table: table ? {
        aria: table.querySelector('table')?.getAttribute('aria-label') || null,
        ...rect(table),
        innerWidth: Math.round(table.querySelector('.el-table__body')?.getBoundingClientRect().width || 0),
        bodyScrollWidth: table.querySelector('.el-table__body')?.scrollWidth || 0,
        wrapClientWidth: tableWrap?.clientWidth || 0,
        wrapScrollWidth: tableWrap?.scrollWidth || 0,
        headers: [...table.querySelectorAll('th')].map((th) => th.innerText.trim()),
      } : null,
      actionButtons,
      tags,
      audit: audit ? {
        aria: audit.getAttribute('aria-label'),
        title: textInfo(auditHead),
        refresh: auditRefresh ? { text: auditRefresh.innerText, ...rect(auditRefresh) } : null,
      } : null,
      rows: [...document.querySelectorAll('.el-table__body-wrapper tbody tr')].map((tr) => tr.innerText.replace(/\s+/g, ' ').trim().slice(0, 100)),
      bodyText: document.body.innerText.slice(0, 1200),
    }
  })
}

async function shot(page, name, { fullPage = false } = {}) {
  await fs.mkdir(OUT, { recursive: true })
  await page.screenshot({ path: path.join(OUT, `${tag}-${name}.png`), fullPage })
  const data = await metrics(page)
  await fs.writeFile(path.join(OUT, `${tag}-${name}.json`), JSON.stringify(data, null, 2))
  return data
}

async function state(browser, name, opts, fn) {
  const { context, page } = await newPage(browser, opts)
  try {
    await fn(page)
    await page.waitForTimeout(250)
    return await shot(page, name, { fullPage: opts.fullPage })
  } finally {
    await context.close()
  }
}

async function staleErrorState(browser) {
  const { context, page } = await newPage(browser, {})
  try {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().waitFor()
    await page.route(/\/admin\/api\/v1\/auth\/users(\/|\?|$)/, (route) => {
      if (route.request().method() !== 'GET') return route.continue()
      return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: 500, message: '刷新失败（模拟）' }) })
    })
    await page.getByRole('button', { name: '查询' }).click()
    await page.getByText(/加载失败/).first().waitFor({ timeout: 5000 }).catch(() => {})
    await page.waitForTimeout(500)
    return await shot(page, '1440-stale-error')
  } finally {
    await context.close()
  }
}

const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  await state(browser, '1440-populated', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().waitFor()
  })

  await state(browser, '1440-search-empty', {}, async (page) => {
    await page.getByPlaceholder('搜索用户名 / 昵称').fill('no_such_user_zz')
    await page.getByRole('button', { name: '查询' }).click()
    await page.waitForTimeout(1200)
  })

  await state(browser, '1440-empty', { mockUsers: 'empty' }, async (page) => {
    await page.getByText('暂无数据').waitFor({ timeout: 5000 }).catch(() => {})
  })

  await state(browser, '1440-error', { mockUsers: 'error' }, async (page) => {
    await page.getByText(/加载失败/).first().waitFor({ timeout: 5000 }).catch(() => {})
  })

  await state(browser, '1440-audit-empty', { mockAudit: true }, async (page) => {
    await page.getByText('该模块暂无审计记录').waitFor({ timeout: 5000 }).catch(() => {})
  })

  await state(browser, '1440-create', {}, async (page) => {
    await page.getByRole('button', { name: '新增账号' }).click()
    await page.locator('.el-dialog').filter({ hasText: '新增后台账号' }).waitFor()
  })

  await state(browser, '1440-edit-self', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'admin' }).first().getByRole('button', { name: '编辑' }).click()
    await page.locator('.el-dialog').filter({ hasText: '编辑账号' }).waitFor()
  })

  await state(browser, '1440-edit-other', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().getByRole('button', { name: '编辑' }).click()
    await page.locator('.el-dialog').filter({ hasText: '编辑账号' }).waitFor()
  })

  await state(browser, '1440-reset', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().getByRole('button', { name: '重置口令' }).click()
    await page.locator('.el-dialog').filter({ hasText: '重置口令' }).waitFor()
  })

  await state(browser, '1440-toggle-confirm', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().getByRole('button', { name: '禁用' }).click()
    await page.locator('.el-message-box').waitFor()
  })

  await state(browser, '1440-toggle-self', {}, async (page) => {
    const button = page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'admin' }).first().getByRole('button', { name: '禁用' })
    if (!(await button.isDisabled())) {
      await button.click()
      await page.locator('.el-message-box').waitFor({ timeout: 3000 }).catch(() => {})
    }
  })

  await state(browser, '1440-delete-confirm', {}, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().getByRole('button', { name: '删除' }).click()
    await page.locator('.el-message-box').waitFor()
  })

  await staleErrorState(browser)

  await state(browser, '1024-populated', { width: 1024, height: 900 }, async (page) => {
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'ops01' }).first().waitFor()
  })

  await state(browser, '1440-pagination', { mockUsers: 'many' }, async (page) => {
    await page.locator('.pager .el-pagination').waitFor()
    await page.getByText('共 120 条').waitFor({ timeout: 5000 })
    await page.locator('.el-table__body-wrapper tbody tr').filter({ hasText: 'pager_user_001' }).first().waitFor()
    await page.locator('.pager .el-pagination').scrollIntoViewIfNeeded()
  })

  await state(browser, '1440-pagination-page2', { mockUsers: 'many' }, async (page) => {
    await page.locator('.pager .el-pagination').waitFor()
    await page.locator('.el-pager li.number').filter({ hasText: /^2$/ }).click()
    await page.getByText('分页测试 21').first().waitFor({ timeout: 5000 })
    await page.locator('.pager .el-pagination').scrollIntoViewIfNeeded()
  })

  await state(browser, '1440-pagination-size50', { mockUsers: 'many' }, async (page) => {
    await page.locator('.pager .el-pagination').waitFor()
    await page.locator('.el-pagination .el-select').click()
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: '50' }).click()
    await page.getByText('共 120 条').waitFor({ timeout: 5000 })
    await page.getByText('分页测试 50').first().waitFor({ timeout: 5000 })
    await page.locator('.pager .el-pagination').scrollIntoViewIfNeeded()
  })
} finally {
  await browser.close()
}

console.log(`[audit] ${tag} done -> ${OUT}`)
