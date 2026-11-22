/**
 * 排期日历真实数据与日详情抽屉复核（2026-11-22）
 *
 * 用法：node scripts/schedule-p2-audit.mjs
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261120-ad-schedule/schedule-p2-*.png / schedule-p2-audit.json
 * 真实后端 + 真实登录；只查询和打开日详情，不新建/编辑/删除投放。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261120-ad-schedule')
await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
const login = await context.request.post(`${BASE}/news/admin/api/v1/auth/login`, {
  data: { username: 'admin', password: 'admin123' },
})
if (!login.ok()) throw new Error(`login failed: ${login.status()}`)

const placementsRes = await context.request.get(`${BASE}/news/admin/api/v1/ads/placements?page=1&size=100`)
const placements = await placementsRes.json()

const page = await context.newPage()
await page.addInitScript(() => {
  localStorage.setItem('admin_role', 'admin')
  localStorage.setItem('admin_username', 'admin')
})
const consoleErrors = []
page.on('console', (msg) => {
  if (msg.type() === 'error') consoleErrors.push(msg.text())
})
page.on('pageerror', (err) => consoleErrors.push(err.message))

const safe = (v) => JSON.parse(JSON.stringify(v))
const currentMonth = '2026-11'
const sampleDay = '2026-11-22'

async function collect() {
  return safe(await page.evaluate(() => {
    const r = (el) => {
      if (!el) return null
      const b = el.getBoundingClientRect()
      return { x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height) }
    }
    const drawer = document.querySelector('.day-drawer')
    return {
      viewport: { w: window.innerWidth, h: window.innerHeight },
      document: { scrollWidth: document.documentElement.scrollWidth, clientWidth: document.documentElement.clientWidth },
      monthEmpty: (document.querySelector('[data-guide="ads-month-empty"]')?.innerText || '').replace(/\s+/g, ' ').trim(),
      calendar: r(document.querySelector('[data-guide="ads-schedule-calendar"]')),
      drawer: r(drawer),
      drawerTitle: (drawer?.querySelector('.el-drawer__title')?.innerText || '').trim(),
      drawerText: (drawer?.querySelector('.day-drawer__empty')?.innerText || '').replace(/\s+/g, ' ').trim(),
      groupCount: drawer?.querySelectorAll('.day-drawer__group').length || 0,
    }
  }))
}

try {
  await page.goto(`${BASE}/news/ads/schedule`, { waitUntil: 'domcontentloaded' })
  await page.locator('[data-guide="ads-schedule-calendar"]').waitFor({ timeout: 30_000 })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  await page.waitForTimeout(500)
  const initial = await collect()
  await page.screenshot({ path: path.join(OUT, 'schedule-p2-empty-month.png'), fullPage: false })

  const dayCell = page.locator(`[data-day="${sampleDay}"]`)
  if (await dayCell.count()) {
    await dayCell.click()
    await page.locator('.el-drawer').waitFor({ timeout: 10_000 })
    await page.waitForTimeout(300)
  }
  const drawer = await collect()
  await page.screenshot({ path: path.join(OUT, 'schedule-p2-empty-drawer.png'), fullPage: false })

  const audit = {
    placements: {
      status: placementsRes.status(),
      total: placements?.data?.total ?? null,
      listCount: placements?.data?.list?.length ?? null,
    },
    currentMonth,
    sampleDay,
    initial,
    drawer,
    consoleErrors,
  }
  await fs.writeFile(path.join(OUT, 'schedule-p2-audit.json'), JSON.stringify(audit, null, 2))
  console.log(JSON.stringify(audit, null, 2))
} finally {
  await browser.close()
  await context.close().catch(() => {})
}
