/**
 * 频道管理页 1280 宽真实数据复核（2026-11-22）
 *
 * 用法：node scripts/channel-p2-audit.mjs
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261119-channel/channel-p2-1280-*.png / channel-p2-audit.json
 * 真实后端 + 真实登录，不做 mock；只读，不新增/编辑/删除频道。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261119-channel')
await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1280, height: 1000 } })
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
    const table = document.querySelector('[data-guide="channels-table"]')
    const wrap = table?.querySelector('.el-scrollbar__wrap')
    const rows = [...(table?.querySelectorAll('.el-table__body-wrapper .el-table__row') || [])]
    const actions = rows[0] ? [...rows[0].querySelectorAll('.row-actions .icon-btn')] : []
    return {
      viewport: { w: window.innerWidth, h: window.innerHeight },
      document: {
        scrollWidth: document.documentElement.scrollWidth,
        clientWidth: document.documentElement.clientWidth,
      },
      table: wrap ? { clientWidth: wrap.clientWidth, scrollWidth: wrap.scrollWidth } : null,
      headers: [...(table?.querySelectorAll('.el-table__header th') || [])]
        .filter((th) => th.offsetParent !== null)
        .map((th) => (th.innerText || '').trim()),
      rows: rows.length,
      firstRowName: (rows[0]?.querySelector('td .cell')?.innerText || '').trim(),
      total: (document.querySelector('.list-total')?.innerText || '').trim(),
      page: Number(document.querySelector('.el-pager .is-active')?.innerText || 1),
      paginationVisible: !!document.querySelector('.el-pagination'),
      actions: actions.map((b) => ({ text: (b.innerText || '').trim(), ...r(b) })),
    }
  }))
}

try {
  await page.goto(`${BASE}/news/channels`, { waitUntil: 'domcontentloaded' })
  await page.locator('[data-guide="channels-table"]').waitFor({ timeout: 30_000 })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  await page.locator('[data-guide="channels-table"] .el-table__row').first().waitFor({ timeout: 30_000 })
  await page.waitForTimeout(300)

  const initial = await collect()
  await page.screenshot({ path: path.join(OUT, 'channel-p2-1280-default.png'), fullPage: false })

  const keyword = initial.firstRowName
  const search = page.locator('.list-filters input').first()
  await search.fill(keyword)
  await page.waitForTimeout(300)
  const filtered = await collect()
  await page.screenshot({ path: path.join(OUT, 'channel-p2-1280-filter.png'), fullPage: false })

  await search.fill('')
  await page.waitForTimeout(300)
  const pager2 = page.locator('.el-pager li').filter({ hasText: /^2$/ })
  if (await pager2.count()) {
    await pager2.click()
    await page.waitForTimeout(300)
  }
  const page2 = await collect()
  await page.screenshot({ path: path.join(OUT, 'channel-p2-1280-page2.png'), fullPage: false })

  const audit = { initial, filtered: { keyword, ...filtered }, page2, consoleErrors }
  await fs.writeFile(path.join(OUT, 'channel-p2-audit.json'), JSON.stringify(audit, null, 2))
  console.log(JSON.stringify(audit, null, 2))
} finally {
  await browser.close()
  await context.close().catch(() => {})
}
