/**
 * 参数计算器页 UI 审计脚本
 *
 * 用法：
 *   node scripts/param-calculator-audit.mjs before
 *   node scripts/param-calculator-audit.mjs after
 *
 * 前置：Vite 5181、后端 8000（临时库或开发库）、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261121-param-calculator/<tag>-<state>.png / .json
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const API = `${BASE}/news/admin/api/v1`
const OUT = path.resolve('../../docs/reviews/assets/20261121-param-calculator')
const tag = process.argv[2] || 'before'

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

async function newPage(browser, { width = 1440, height = 900 } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, locale: 'zh-CN' })
  await login(context)
  const page = await context.newPage()
  const logs = []
  page.on('console', (msg) => {
    if (msg.type() === 'error') logs.push(`console: ${msg.text()}`)
  })
  page.on('pageerror', (err) => logs.push(`pageerror: ${err.message}`))
  await page.goto(`${BASE}/news/tools/calculator`, { waitUntil: 'commit' })
  await page.locator('[data-guide="calculator-page"]').waitFor({ timeout: 60000 })
  await page.waitForTimeout(500)
  return { context, page, logs }
}

async function metrics(page, logs = []) {
  return page.evaluate((consoleLogs) => {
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
      return {
        x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
        right: Math.round(r.right), bottom: Math.round(r.bottom),
      }
    }
    const textInfo = (el) => {
      if (!el) return null
      const s = getComputedStyle(el)
      const bg = bgOf(el)
      return {
        text: (el.innerText || '').trim().slice(0, 80),
        aria: el.getAttribute('aria-label'),
        color: s.color,
        bg,
        ratio: ratio(s.color, bg),
        ...rect(el),
      }
    }
    const pageRoot = document.querySelector('[data-guide="calculator-page"]')
    const cards = [...document.querySelectorAll('.param-card')]
    const headerButtons = cards.map((card) => ({
      card: card.querySelector('.card-title')?.innerText.trim(),
      lock: textInfo(card.querySelector('.card-header button')),
      tag: card.querySelector('.el-tag')?.innerText.trim() || null,
    }))
    const inputs = [...document.querySelectorAll('.param-card input')].map((i) => ({
      value: i.value,
      type: i.type,
      role: i.getAttribute('role'),
      aria: i.getAttribute('aria-label'),
      labels: [...(i.labels || [])].map((l) => l.innerText.trim()),
      min: i.getAttribute('min'),
      max: i.getAttribute('max'),
      disabled: i.disabled,
      ...rect(i),
    }))
    const topButtons = [...document.querySelectorAll('.top-bar button')].map(textInfo)
    const presets = [...document.querySelectorAll('.preset-card button')].map(textInfo)
    const alerts = [...document.querySelectorAll('.el-alert')].map((a) => ({
      text: a.innerText.replace(/\s+/g, ' ').trim().slice(0, 300),
      title: textInfo(a.querySelector('.el-alert__title')),
      desc: textInfo(a.querySelector('.el-alert__description')),
      ...rect(a),
    }))
    const alert = document.querySelector('.intro-alert')
    const sliders = [...document.querySelectorAll('.param-card .el-slider')].map((s) => ({
      aria: s.getAttribute('aria-label'),
      buttons: [...s.querySelectorAll('[role="slider"]')].map((b) => ({
        aria: b.getAttribute('aria-label'),
        value: b.getAttribute('aria-valuenow'),
        ...rect(b),
      })),
      ...rect(s),
    }))
    const results = [...document.querySelectorAll('.result-line')].map((r) => ({
      text: r.innerText.replace(/\s+/g, ' ').trim(),
      ...rect(r),
    }))
    return {
      url: location.href,
      viewport: { w: innerWidth, h: innerHeight },
      overflow: { docScrollWidth: document.documentElement.scrollWidth, docClientWidth: document.documentElement.clientWidth },
      page: pageRoot ? { ...rect(pageRoot), text: pageRoot.innerText.slice(0, 2200) } : null,
      topButtons,
      headerButtons,
      inputs,
      results,
      presets,
      sliders,
      alerts,
      alert: alert ? {
        text: alert.innerText.replace(/\s+/g, ' ').trim().slice(0, 300),
        title: textInfo(alert.querySelector('.el-alert__title')),
        desc: textInfo(alert.querySelector('.el-alert__description')),
      } : null,
      cards: cards.map((c) => ({
        cls: c.className,
        ...rect(c),
      })),
      headings: [...document.querySelectorAll('h1,h2,h3,h4,h5,h6,[role="heading"]')].map((h) => ({
        tag: h.tagName, text: h.innerText.trim().slice(0, 80),
      })),
      regions: [...document.querySelectorAll('[role="region"]')].map((r) => r.getAttribute('aria-label') || r.getAttribute('aria-labelledby')),
      consoleErrors: consoleLogs,
    }
  }, logs)
}

async function shot(page, name, logs) {
  await fs.mkdir(OUT, { recursive: true })
  await page.screenshot({ path: path.join(OUT, `${tag}-${name}.png`) })
  const data = await metrics(page, logs)
  await fs.writeFile(path.join(OUT, `${tag}-${name}.json`), JSON.stringify(data, null, 2))
  return data
}

async function state(browser, name, opts, fn) {
  const { context, page, logs } = await newPage(browser, opts)
  try {
    await fn(page)
    await page.waitForTimeout(350)
    return await shot(page, name, logs)
  } finally {
    await context.close()
  }
}

async function setNumber(page, cardIndex, value) {
  const input = page.locator('.param-card').nth(cardIndex).locator('.el-input-number input').first()
  await input.fill(String(value))
  await input.press('Enter')
  await page.waitForTimeout(350)
}

const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  await state(browser, '1440-default', {}, async () => {})

  await state(browser, '1440-lock-duration', {}, async (page) => {
    await page.locator('.param-card').nth(0).getByRole('button', { name: '锁定时长' }).click()
    await page.waitForTimeout(250)
  })

  await state(browser, '1440-lock-words', {}, async (page) => {
    await page.locator('.param-card').nth(1).getByRole('button', { name: '锁定字数' }).click()
    await page.waitForTimeout(250)
  })

  await state(browser, '1440-preset-express', {}, async (page) => {
    await page.locator('.preset-card button').filter({ hasText: '新闻速递' }).click()
    await page.waitForTimeout(250)
  })

  await state(browser, '1440-preset-fast', {}, async (page) => {
    await page.locator('.preset-card button').filter({ hasText: '快节奏精华' }).click()
    await page.waitForTimeout(250)
  })

  await state(browser, '1440-clamp-inconsistent', {}, async (page) => {
    await setNumber(page, 0, 60)
    await setNumber(page, 1, 10000)
  })

  await state(browser, '1024-default', { width: 1024, height: 900 }, async () => {})

  await state(browser, '1440-apply-ai', {}, async (page) => {
    await page.getByRole('button', { name: '应用到 AI 配置' }).click()
    await page.waitForURL(/\/news\/ai-config/, { timeout: 30000 })
    await page.locator('.ai-config').waitFor({ timeout: 30000 }).catch(() => {})
    await page.getByText(/已从参数计算器同步/).first().waitFor({ timeout: 10000 }).catch(() => {})
    await page.waitForTimeout(500)
  })

  await state(browser, '1440-apply-ai-clamped', {}, async (page) => {
    await setNumber(page, 0, 60)
    await setNumber(page, 1, 525)
    await page.getByRole('button', { name: '应用到 AI 配置' }).click()
    await page.waitForURL(/\/news\/ai-config/, { timeout: 30000 })
    await page.getByText(/落在本页面可设范围之外/).first().waitFor({ timeout: 10000 })
    await page.waitForTimeout(300)
  })
} finally {
  await browser.close()
}

console.log(`[audit] ${tag} done -> ${OUT}`)

