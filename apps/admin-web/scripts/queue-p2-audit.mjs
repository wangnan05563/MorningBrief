/**
 * 队列管理页真实任务详情复核（2026-11-22）
 *
 * 用法：node scripts/queue-p2-audit.mjs
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261120-queue/queue-p2-timeline.png / queue-p2-audit.json
 * 真实后端 + 真实登录；只打开详情，不取消/改优先级/重试/删除任务。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261120-queue')
await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } })
const login = await context.request.post(`${BASE}/news/admin/api/v1/auth/login`, {
  data: { username: 'admin', password: 'admin123' },
})
if (!login.ok()) throw new Error(`login failed: ${login.status()}`)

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

async function collect() {
  return safe(await page.evaluate(() => {
    const r = (el) => {
      if (!el) return null
      const b = el.getBoundingClientRect()
      return { x: Math.round(b.x), y: Math.round(b.y), w: Math.round(b.width), h: Math.round(b.height) }
    }
    const drawer = document.querySelector('.el-drawer')
    const items = [...(drawer?.querySelectorAll('.el-timeline-item') || [])]
    return {
      viewport: { w: window.innerWidth, h: window.innerHeight },
      document: { scrollWidth: document.documentElement.scrollWidth, clientWidth: document.documentElement.clientWidth },
      drawer: r(drawer),
      drawerTitle: (drawer?.querySelector('.el-drawer__title')?.innerText || '').trim(),
      taskText: (drawer?.querySelector('.task-detail')?.innerText || '').replace(/\s+/g, ' ').slice(0, 500),
      timelineItems: items.length,
      visibleTimestamps: [...(drawer?.querySelectorAll('.el-timeline-item__timestamp') || [])]
        .map((el) => (el.innerText || '').trim())
        .filter(Boolean),
      stepTimes: [...(drawer?.querySelectorAll('.step-time') || [])].map((el) => (el.innerText || '').replace(/\s+/g, ' ').trim()),
      stepNames: [...(drawer?.querySelectorAll('.step-name') || [])].map((el) => (el.innerText || '').trim()),
    }
  }))
}

try {
  await page.goto(`${BASE}/news/queue`, { waitUntil: 'domcontentloaded' })
  await page.locator('[data-guide="queue-table"]').waitFor({ timeout: 30_000 })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  await page.locator('[data-guide="queue-table"] .el-table__body-wrapper .el-table__row').first().waitFor({ timeout: 30_000 })
  await page.waitForTimeout(500)

  const rows = page.locator('[data-guide="queue-table"] .el-table__body-wrapper .el-table__row')
  const rowCount = await rows.count()
  let audit = null
  let usedRow = -1
  for (let i = 0; i < Math.min(rowCount, 6); i += 1) {
    await rows.nth(i).locator('button[aria-label="详情"]').click()
    await page.locator('.el-drawer').waitFor({ timeout: 10_000 })
    await page.waitForTimeout(1_000)
    const data = await collect()
    if (data.stepTimes.length) {
      audit = data
      usedRow = i
      break
    }
    await page.locator('.el-drawer__close-btn').click()
    await page.waitForTimeout(300)
  }
  if (!audit) throw new Error('前 6 条任务都没有已开始步骤，无法复核时间线')

  await page.screenshot({ path: path.join(OUT, 'queue-p2-timeline.png'), fullPage: false })
  const result = { rowCount, usedRow, rowTexts: await rows.allInnerTexts(), ...audit, consoleErrors }
  await fs.writeFile(path.join(OUT, 'queue-p2-audit.json'), JSON.stringify(result, null, 2))
  console.log(JSON.stringify(result, null, 2))
} finally {
  await browser.close()
  await context.close().catch(() => {})
}
