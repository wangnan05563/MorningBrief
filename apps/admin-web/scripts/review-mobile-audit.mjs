/**
 * 内容审核页 375 宽移动端视觉走查（2026-11-22）
 *
 * 用法：node scripts/review-mobile-audit.mjs
 * 前置：Vite 5181、后端 8000、管理员 admin/admin123。
 * 输出：docs/reviews/assets/20261119-review/mobile-*.png / mobile-audit.json
 * 真实后端 + 真实登录，不做 mock。
 *
 * 说明：375 宽访问 /news/review 会被跨端守卫自动切换到 /news/m/review，
 * 因此这里审计的是真实的移动端审核页（卡片列表 + 展开详情），
 * 不再用桌面 el-table 选择器等待一个永远不会出现的表格。
 */
import { chromium } from 'playwright'
import fs from 'node:fs/promises'
import path from 'node:path'

const BASE = process.env.AUDIT_BASE || 'http://localhost:5181'
const OUT = path.resolve('../../docs/reviews/assets/20261119-review')

await fs.mkdir(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 375, height: 812 } })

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

const jsonSafe = (value) => JSON.parse(JSON.stringify(value))

async function collectList() {
  return jsonSafe(await page.evaluate(() => {
    const r = (el) => {
      if (!el) return null
      const box = el.getBoundingClientRect()
      return { x: Math.round(box.x), y: Math.round(box.y), w: Math.round(box.width), h: Math.round(box.height), right: Math.round(box.right), bottom: Math.round(box.bottom) }
    }
    const content = document.querySelector('.m-content')
    const items = [...document.querySelectorAll('.m-review__item')]
    const first = items[0]
    const approveAll = document.querySelector('.m-btn--approve-all')
    return {
      url: location.href,
      viewport: { w: window.innerWidth, h: window.innerHeight },
      document: {
        scrollWidth: document.documentElement.scrollWidth,
        clientWidth: document.documentElement.clientWidth,
        scrollHeight: document.documentElement.scrollHeight,
      },
      content: content ? { clientWidth: content.clientWidth, scrollWidth: content.scrollWidth } : null,
      header: (document.querySelector('.m-review__ctx')?.innerText || '').replace(/\s+/g, ' ').trim(),
      count: items.length,
      firstCard: r(first),
      firstTitle: first?.querySelector('.m-review__title')?.innerText.trim() || '',
      firstMeta: (first?.querySelector('.m-review__meta')?.innerText || '').replace(/\s+/g, ' ').trim(),
      firstTitleRow: r(first?.querySelector('.m-review__title-row')),
      firstText: r(first?.querySelector('.m-review__text')),
      firstActions: [...(first?.querySelectorAll('.m-review__actions button') || [])].map((b) => ({
        text: (b.innerText || '').trim(),
        ...r(b),
      })),
      approveAll: approveAll ? {
        ...r(approveAll),
        text: (approveAll.innerText || '').trim(),
        disabled: approveAll.disabled,
      } : null,
    }
  }))
}

async function collectDetail() {
  return jsonSafe(await page.evaluate(() => {
    const r = (el) => {
      if (!el) return null
      const box = el.getBoundingClientRect()
      return { x: Math.round(box.x), y: Math.round(box.y), w: Math.round(box.width), h: Math.round(box.height), right: Math.round(box.right), bottom: Math.round(box.bottom) }
    }
    const content = document.querySelector('.m-content')
    const detail = document.querySelector('.m-review__detail')
    const fields = document.querySelector('.m-detail__fields')
    const text = document.querySelector('.m-detail__text')
    const actions = document.querySelector('.m-review__item .m-review__actions')
    return {
      url: location.href,
      viewport: { w: window.innerWidth, h: window.innerHeight },
      document: {
        scrollWidth: document.documentElement.scrollWidth,
        clientWidth: document.documentElement.clientWidth,
        scrollHeight: document.documentElement.scrollHeight,
      },
      content: content ? { clientWidth: content.clientWidth, scrollWidth: content.scrollWidth } : null,
      detail: r(detail),
      detailText: {
        ...r(text),
        clientWidth: text?.clientWidth || 0,
        scrollWidth: text?.scrollWidth || 0,
      },
      fields: {
        ...r(fields),
        columns: fields ? getComputedStyle(fields).gridTemplateColumns : '',
      },
      actions: {
        ...r(actions),
        buttons: [...(actions?.querySelectorAll('button') || [])].map((b) => ({
          text: (b.innerText || '').trim(),
          ...r(b),
        })),
      },
      sections: [...document.querySelectorAll('.m-detail__section .m-detail__h')].map((el) => el.innerText.trim()),
    }
  }))
}

try {
  await page.goto(`${BASE}/news/review`, { waitUntil: 'domcontentloaded' })
  await page.waitForURL(/\/m\/review/, { timeout: 30_000 }).catch(() => {})
  await page.locator('.m-review').waitFor({ timeout: 30_000 })
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  await page.locator('.cross-end-notice .el-alert__close-btn').click({ timeout: 3_000 }).catch(() => {})
  await page.locator('.m-review__item').first().waitFor({ timeout: 30_000 })
  await page.waitForTimeout(300)

  const list = await collectList()
  await page.screenshot({ path: path.join(OUT, 'mobile-list-default.png'), fullPage: false })

  // 展开第一条：真实详情（字段、完整文本、分段），不点通过/驳回
  await page.locator('.m-review__title-row').first().click()
  await page.locator('.m-review__detail').first().waitFor({ timeout: 30_000 })
  await page.waitForTimeout(500)
  const detailTop = await collectDetail()
  await page.screenshot({ path: path.join(OUT, 'mobile-detail-top.png'), fullPage: false })

  await page.locator('.m-review__item .m-review__actions').first().scrollIntoViewIfNeeded()
  await page.waitForTimeout(200)
  const detailAction = await collectDetail()
  await page.screenshot({ path: path.join(OUT, 'mobile-detail-action.png'), fullPage: false })

  const audit = { list, detailTop, detailAction, consoleErrors }
  await fs.writeFile(path.join(OUT, 'mobile-audit.json'), JSON.stringify(audit, null, 2))
  console.log(JSON.stringify(audit, null, 2))
} finally {
  await browser.close()
  await context.close().catch(() => {})
}
