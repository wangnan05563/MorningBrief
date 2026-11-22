import { chromium } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..')
const OUT = path.join(ROOT, 'docs/reviews/assets/20261121-notification')
fs.mkdirSync(OUT, { recursive: true })

const BASE = 'http://localhost:5181'
const label = process.argv[2] || 'before'

const parseRgb = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
const alpha = (s) => {
  const m = /rgba?\(([^)]+)\)/.exec(s || '')
  if (!m) return 1
  const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
  return p.length > 3 ? p[3] : 1
}
const lum = (rgb) => rgb.map((v) => {
  v /= 255
  return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4
}).reduce((a, v, i) => a + v * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (fg, bg) => {
  if (!fg || !bg) return null
  const [hi, lo] = [lum(parseRgb(fg)), lum(parseRgb(bg))].sort((a, b) => b - a)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}

async function snapshot(page, name) {
  const data = await page.evaluate(() => {
    const parse = (s) => {
      if (!s || s === 'transparent') return [0, 0, 0, 0]
      const m = /rgba?\(([^)]+)\)/.exec(s)
      if (!m) return [255, 255, 255, 1]
      const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
      return [p[0], p[1], p[2], p.length > 3 ? p[3] : 1]
    }
    const blend = (top, bottom) => {
      const a = top[3] + bottom[3] * (1 - top[3])
      if (!a) return [255, 255, 255, 1]
      return [
        (top[0] * top[3] + bottom[0] * bottom[3] * (1 - top[3])) / a,
        (top[1] * top[3] + bottom[1] * bottom[3] * (1 - top[3])) / a,
        (top[2] * top[3] + bottom[2] * bottom[3] * (1 - top[3])) / a,
        a,
      ]
    }
    const effectiveBg = (el) => {
      const layers = []
      let cur = el
      while (cur) {
        const c = parse(getComputedStyle(cur).backgroundColor)
        if (c[3] > 0) layers.push(c)
        if (c[3] >= 1) break
        cur = cur.parentElement
      }
      let bg = [255, 255, 255, 1]
      for (let i = layers.length - 1; i >= 0; i -= 1) bg = blend(layers[i], bg)
      return `rgb(${Math.round(bg[0])}, ${Math.round(bg[1])}, ${Math.round(bg[2])})`
    }
    const info = (el) => {
      const cs = getComputedStyle(el)
      const r = el.getBoundingClientRect()
      const bg = effectiveBg(el)
      let fg = cs.color
      const m = /rgba?\(([^)]+)\)/.exec(fg)
      if (m) {
        const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
        if (p.length > 3 && p[3] < 1) {
          fg = `rgb(${Math.round(p[0] * p[3] + parse(bg)[0] * (1 - p[3]))}, ${Math.round(p[1] * p[3] + parse(bg)[1] * (1 - p[3]))}, ${Math.round(p[2] * p[3] + parse(bg)[2] * (1 - p[3]))})`
        }
      }
      return {
        text: (el.innerText || '').replace(/\s+/g, ' ').trim(),
        aria: el.getAttribute('aria-label'),
        tag: el.tagName.toLowerCase(),
        cls: el.className?.toString?.() || '',
        fg,
        bg,
        width: Math.round(r.width),
        height: Math.round(r.height),
        x: Math.round(r.x),
        right: Math.round(r.right),
        y: Math.round(r.y),
        bottom: Math.round(r.bottom),
        display: cs.display,
      }
    }
    const root = document.querySelector('[data-guide="notification-page"]')
    const formFields = [...document.querySelectorAll('.notification-config input, .notification-config textarea')]
      .filter((el) => el.offsetWidth > 0)
      .map((el) => {
        const labels = el.labels ? [...el.labels].map((l) => l.innerText.trim()) : []
        const item = el.closest('.el-form-item')
        const formLabel = item?.querySelector('.el-form-item__label')?.innerText.trim() || ''
        return {
          tag: el.tagName.toLowerCase(),
          type: el.type,
          role: el.getAttribute('role'),
          aria: el.getAttribute('aria-label'),
          placeholder: el.getAttribute('placeholder'),
          labels,
          formLabel,
          width: Math.round(el.getBoundingClientRect().width),
          height: Math.round(el.getBoundingClientRect().height),
          visible: el.offsetWidth > 0,
        }
      })
    const tables = [...document.querySelectorAll('.el-table')].filter((el) => el.offsetWidth > 0).map((el) => {
      const body = el.querySelector('.el-scrollbar__wrap')
      return {
        ...info(el),
        rows: el.querySelectorAll('.el-table__row').length,
        scrollWidth: body?.scrollWidth || el.scrollWidth,
        clientWidth: body?.clientWidth || el.clientWidth,
      }
    })
    const dialog = document.querySelector('.el-dialog:not([style*="display: none"])')
    const tabItems = [...document.querySelectorAll('.el-tabs__item')].map((el) => ({
      text: el.innerText.trim(),
      role: el.getAttribute('role'),
      selected: el.getAttribute('aria-selected'),
      tabindex: el.getAttribute('tabindex'),
    }))
    return {
      url: location.href,
      viewport: { width: innerWidth, height: innerHeight },
      scrollWidth: document.documentElement.scrollWidth,
      bodyScrollWidth: document.body.scrollWidth,
      pageText: root?.innerText.replace(/\s+/g, ' ').trim(),
      tabs: tabItems,
      buttons: [...document.querySelectorAll('.notification-config button[aria-label]')]
        .filter((el) => el.offsetWidth > 0)
        .map(info),
      topSave: (() => {
        const el = document.querySelector('.top-bar button[aria-label]')
        return el ? info(el) : null
      })(),
      cards: [...document.querySelectorAll('.notification-config .el-card')].filter((el) => el.offsetWidth > 0).map(info),
      formFields,
      tables,
      tags: [...document.querySelectorAll('.notification-config .el-tag')].filter((el) => el.offsetWidth > 0).map(info),
      alerts: [...document.querySelectorAll('.el-alert')].filter((el) => el.offsetWidth > 0).map((el) => ({
        ...info(el),
        title: el.querySelector('.el-alert__title')?.innerText.trim() || '',
        testid: el.getAttribute('data-testid'),
      })),
      empty: [...document.querySelectorAll('.el-empty__description')].filter((el) => el.offsetWidth > 0).map((el) => el.innerText.trim()),
      dialog: dialog ? {
        ...info(dialog),
        title: dialog.querySelector('.el-dialog__title')?.innerText.trim() || '',
        buttons: [...dialog.querySelectorAll('button[aria-label]')].filter((el) => el.offsetWidth > 0).map(info),
      } : null,
      templateBlocks: document.querySelectorAll('.template-block').length,
      logRows: document.querySelectorAll('.el-table__row').length,
      logsError: Boolean(document.querySelector('[data-testid="notification-logs-error"]')),
      templatesError: Boolean(document.querySelector('[data-testid="notification-templates-error"]')),
    }
  })
  data.buttonContrast = data.buttons.map((b) => ({
    aria: b.aria, text: b.text, width: b.width, fg: b.fg, bg: b.bg, ratio: contrast(b.fg, b.bg),
  }))
  data.tagContrast = data.tags.map((t) => ({
    text: t.text, fg: t.fg, bg: t.bg, ratio: contrast(t.fg, t.bg),
  }))
  await page.screenshot({ path: path.join(OUT, `${label}-${name}.png`), fullPage: true })
  fs.writeFileSync(path.join(OUT, `${label}-${name}.json`), JSON.stringify(data, null, 2))
  return data
}

async function login(page) {
  await page.goto(`${BASE}/news/login`, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.getByPlaceholder('请输入用户名').fill('admin')
  await page.getByPlaceholder('请输入密码').fill('admin123')
  await page.locator('button[aria-label="登录"]:visible').click()
  await page.waitForURL((u) => !u.pathname.includes('/login'), { timeout: 30000 })
}

async function goto(page) {
  await page.goto(`${BASE}/news/notification`, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.waitForSelector('[data-guide="notification-page"]', { timeout: 30000, state: 'visible' })
  await page.waitForSelector('.config-tabs', { timeout: 30000, state: 'visible' })
  await page.waitForTimeout(1200)
}

const CONFIG = {
  loaded: true,
  updated_at: '2026-11-21T09:00:00',
  fallback_fields: [],
  global_enabled: true,
  failed_enabled: true,
  review_enabled: true,
  published_enabled: false,
  dingtalk_webhook: 'https://oapi.dingtalk.com/robot/send?access_token=****9999',
  dingtalk_secret: '****8888',
  wecom_webhook: 'https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=****abcd',
  email_smtp_host: 'smtp.qq.com',
  email_smtp_port: 587,
  email_smtp_user: 'sender@example.com',
  email_smtp_password: '****password',
  email_to: 'ops@example.com',
  admin_base_url: 'https://news.example.com',
  auto_detected_base_url: 'http://localhost:8000',
}
const CONFIG_NOT_LOADED = {
  loaded: false,
  load_error: 'notification_config 表读取失败（测试注入）',
  fallback_fields: ['dingtalk_webhook', 'wecom_webhook'],
  global_enabled: true,
  failed_enabled: true,
  review_enabled: true,
  published_enabled: false,
  email_smtp_port: 587,
}
const TEMPLATES = [
  {
    id: 1,
    name: '待审核通知',
    event_type: 'workflow.pending_review',
    is_preset: true,
    enabled: 1,
    title_template: '📰 {{ channel_name }} {{ episode_date }} 待审核',
    body_template: '频道：{{ channel_name }}\n日期：{{ episode_date }}\n请及时审核。',
    variables: ['channel_name', 'episode_date'],
  },
  {
    id: 2,
    name: '发布成功通知',
    event_type: 'workflow.published',
    is_preset: false,
    enabled: 0,
    title_template: '{{ channel_name }} 已发布',
    body_template: '{{ channel_name }} 已发布。',
    variables: [],
  },
]
const LOGS = [
  {
    id: 101,
    event_type: 'workflow.failed',
    title: '工作流失败：早间新闻示例',
    status: 'failed',
    workflow_id: 'wf-20261120-001',
    error: 'DingTalk Webhook 超时：connect ETIMEDOUT 106.11.34.12:443，重试 3 次后仍失败',
    created_at: '2026-11-20T08:15:00',
    payload: JSON.stringify({
      channels: [
        { channel: 'dingtalk', success: false, error: 'Webhook 超时' },
        { channel: 'email', success: true, error: '' },
      ],
      hub: { total: 2, success: 1, failed: 1, suppressed: 0 },
      summary: '钉钉失败，邮件成功',
    }),
  },
  {
    id: 102,
    event_type: 'workflow.pending_review',
    title: '待审核：示例频道 2026-11-20',
    status: 'success',
    workflow_id: 'wf-20261120-002',
    error: '',
    created_at: '2026-11-20T09:20:00',
    payload: '',
  },
  {
    id: 103,
    event_type: 'test',
    title: '通知渠道测试',
    status: 'suppressed',
    workflow_id: '',
    error: '',
    created_at: '2026-11-20T10:00:00',
    payload: '',
  },
]
const TEST_OK = { success: true, message: '测试通知已发送：钉钉 1 个渠道成功' }
const TEST_FAIL = { success: false, message: '所有渠道均失败：钉钉 Webhook 超时，请检查网络与加签密钥后重试' }

const api = (fixture) => ({ status: 200, json: { code: fixture.code || 0, message: fixture.message || 'ok', data: fixture.data ?? fixture } })

async function preparePage(p) {
  await p.addInitScript(() => {
    try { localStorage.removeItem('mb_draft_notification-config') } catch { /* ignore */ }
  })
}

async function scenarioPage(name, viewport, fixtures = {}, action = null) {
  const p = await context.newPage()
  await p.setViewportSize(viewport)
  await preparePage(p)
  p.on('console', (m) => { if (m.type() === 'error') consoleErrors.push({ name, text: m.text() }) })

  await p.route('**/admin/api/v1/notification/config', (route) => {
    if (route.request().method() === 'PUT') return route.fulfill(api({}))
    if (fixtures.configError) return route.fulfill(api({ code: 500, message: '通知配置读取失败（测试注入）', data: null }))
    return route.fulfill(api(fixtures.config || CONFIG))
  })
  await p.route('**/admin/api/v1/notification/templates*', (route) => {
    if (fixtures.templatesError) return route.fulfill(api({ code: 500, message: '消息模板读取失败（测试注入）', data: null }))
    return route.fulfill(api(fixtures.templates || []))
  })
  await p.route('**/admin/api/v1/notification/templates/*/preview', (route) =>
    route.fulfill(api(fixtures.preview || { title: '示例频道 2026-11-20 待审核', body: '频道：示例频道\n日期：2026-11-20\n请及时审核。' })),
  )
  await p.route('**/admin/api/v1/notification/logs*', (route) => {
    if (route.request().method() === 'POST') return route.fulfill(api({ status: 'success', message: '重发成功' }))
    if (fixtures.logsError) return route.fulfill(api({ code: 500, message: '发送日志读取失败（测试注入）', data: null }))
    return route.fulfill(api(fixtures.logs || { items: [], total: 0 }))
  })
  await p.route('**/admin/api/v1/notification/test', (route) => route.fulfill(api(fixtures.test || TEST_OK)))

  await goto(p)
  if (action) await action(p)
  await p.waitForTimeout(400)
  const data = await snapshot(p, name)
  await p.close()
  return data
}

async function openTab(p, name) {
  await p.getByRole('tab', { name }).click()
  await p.waitForTimeout(500)
}

const V1440 = { width: 1440, height: 900 }
const V1024 = { width: 1024, height: 768 }

const browser = await chromium.launch({ channel: process.env.PW_CHANNEL || 'chrome', headless: true })
const context = await browser.newContext({ viewport: V1440 })
const consoleErrors = []
const apiResponses = []
let realPage
try {
  realPage = await context.newPage()
  realPage.on('console', (m) => { if (m.type() === 'error') consoleErrors.push({ name: 'real', text: m.text() }) })
  realPage.on('response', (r) => {
    if (r.url().includes('/admin/api/v1/notification')) apiResponses.push({ status: r.status(), url: r.url() })
  })
  await login(realPage)
  await preparePage(realPage)
  await goto(realPage)
  const d1440 = await snapshot(realPage, '1440-default')
  await realPage.setViewportSize(V1024)
  await realPage.waitForTimeout(400)
  const d1024 = await snapshot(realPage, '1024-default')

  const states = {}
  states.templates1440 = await scenarioPage('1440-templates', V1440, { templates: TEMPLATES }, (p) => openTab(p, '消息模板'))
  states.preview1440 = await scenarioPage('1440-preview', V1440, { templates: TEMPLATES }, async (p) => {
    await openTab(p, '消息模板')
    await p.locator('button[aria-label="预览"]:visible').first().click()
    await p.waitForSelector('.el-dialog:visible', { timeout: 5000 })
    const firstInput = p.locator('.el-dialog:visible input').first()
    if (await firstInput.count()) await firstInput.fill('示例频道')
    await p.locator('button[aria-label="渲染预览"]:visible').click()
    await p.waitForTimeout(350)
  })
  states.logs1440 = await scenarioPage('1440-logs', V1440, { logs: { items: LOGS, total: LOGS.length } }, async (p) => {
    await openTab(p, '发送日志')
    await p.waitForSelector('.el-table__row', { timeout: 5000 })
  })
  states.logs1024 = await scenarioPage('1024-logs', V1024, { logs: { items: LOGS, total: LOGS.length } }, async (p) => {
    await openTab(p, '发送日志')
    await p.waitForSelector('.el-table__row', { timeout: 5000 })
  })
  states.logsEmpty = await scenarioPage('1440-logs-empty', V1440, { logs: { items: [], total: 0 } }, (p) => openTab(p, '发送日志'))
  states.testSuccess = await scenarioPage('1440-test-success', V1440, { test: TEST_OK }, async (p) => {
    await p.locator('button[aria-label="测试发送"]:visible').click()
    await p.waitForTimeout(350)
  })
  states.testFailure = await scenarioPage('1024-test-failure', V1024, { test: TEST_FAIL }, async (p) => {
    await p.locator('button[aria-label="测试发送"]:visible').click()
    await p.waitForTimeout(350)
  })
  states.configError = await scenarioPage('1440-config-error', V1440, { configError: true })
  states.notLoaded = await scenarioPage('1440-values-not-loaded', V1440, { config: CONFIG_NOT_LOADED })
  states.logsError = await scenarioPage('1440-logs-error', V1440, { logsError: true }, (p) => openTab(p, '发送日志'))
  states.templatesError = await scenarioPage('1440-templates-error', V1440, { templatesError: true }, (p) => openTab(p, '消息模板'))

  const summary = {
    label,
    apiResponses,
    consoleErrors,
    d1440,
    d1024,
    states,
  }
  fs.writeFileSync(path.join(OUT, `${label}-summary.json`), JSON.stringify(summary, null, 2))
  console.log(JSON.stringify({
    label,
    apiResponses,
    consoleErrors,
    defaultTop: d1440.topSave,
    defaultButtons: d1440.buttonContrast,
    defaultOverflow: { scrollWidth: d1440.scrollWidth, viewport: d1440.viewport.width },
    tabs: d1440.tabs,
    states: Object.fromEntries(Object.entries(states).map(([k, v]) => [k, {
      scrollWidth: v.scrollWidth,
      viewport: v.viewport.width,
      buttons: v.buttonContrast,
      logsError: v.logsError,
      templatesError: v.templatesError,
      templateBlocks: v.templateBlocks,
      logRows: v.logRows,
      empty: v.empty,
      dialog: v.dialog ? { title: v.dialog.title, buttons: v.dialog.buttons, width: v.dialog.width, height: v.dialog.height } : null,
      tables: v.tables.map((t) => ({ width: t.width, rows: t.rows, scrollWidth: t.scrollWidth, clientWidth: t.clientWidth })),
      alerts: v.alerts.map((a) => ({ title: a.title, text: a.text, testid: a.testid })),
      tags: v.tagContrast,
      formFields: v.formFields.map((f) => ({ type: f.type, placeholder: f.placeholder, aria: f.aria, labels: f.labels, formLabel: f.formLabel })),
    }])),
  }, null, 2))
} finally {
  await browser.close()
}
