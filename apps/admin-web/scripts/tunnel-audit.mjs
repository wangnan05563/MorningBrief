import { chromium } from '@playwright/test'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..')
const OUT = path.join(ROOT, 'docs/reviews/assets/20261121-tunnel')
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
const lum = (rgb) => rgb.map((v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 })
  .reduce((a, v, i) => a + v * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (fg, bg) => {
  if (!fg || !bg) return null
  const [hi, lo] = [lum(parseRgb(fg)), lum(parseRgb(bg))].sort((a, b) => b - a)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}
const composite = (fg, bg) => {
  const f = parseRgb(fg); const b = parseRgb(bg); const a = alpha(fg)
  return `rgb(${Math.round(f[0] * a + b[0] * (1 - a))}, ${Math.round(f[1] * a + b[1] * (1 - a))}, ${Math.round(f[2] * a + b[2] * (1 - a))})`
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
        if (p.length > 3 && p[3] < 1) fg = `rgb(${Math.round(p[0] * p[3] + parse(bg)[0] * (1 - p[3]))}, ${Math.round(p[1] * p[3] + parse(bg)[1] * (1 - p[3]))}, ${Math.round(p[2] * p[3] + parse(bg)[2] * (1 - p[3]))})`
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
    const pageEl = document.querySelector('[data-guide="tunnel-page"]')
    const form = document.querySelector('[data-guide="tunnel-form"]')
    const cards = [...document.querySelectorAll('.tunnel-page > .card-soft')].map(info)
    const buttons = [...document.querySelectorAll('.tunnel-page button[aria-label]')]
      .filter((el) => el.offsetWidth > 0)
      .map(info)
    const tags = [...document.querySelectorAll('.tunnel-page .el-tag')].filter((el) => el.offsetWidth > 0).map(info)
    const urlTag = document.querySelector('.status-url .url-tag')
    const switchEl = document.querySelector('.config-form .el-switch')
    const switchInput = switchEl?.querySelector('input')
    const formFields = form ? [...form.querySelectorAll('input, textarea')].map((el) => {
      const r = el.getBoundingClientRect()
      const labels = el.labels ? [...el.labels].map((l) => l.innerText.trim()) : []
      const wrapper = el.closest('.el-form-item')
      return {
        tag: el.tagName.toLowerCase(),
        type: el.getAttribute('type'),
        placeholder: el.getAttribute('placeholder'),
        aria: el.getAttribute('aria-label'),
        role: el.getAttribute('role'),
        labels,
        formLabel: wrapper?.querySelector('.el-form-item__label')?.innerText.trim() || '',
        width: Math.round(r.width),
        height: Math.round(r.height),
        visible: el.offsetWidth > 0,
      }
    }) : []
    const wizard = document.querySelector('.named-tunnel-wizard')
    const wizardInfo = wizard ? {
      ...info(wizard),
      marginLeft: getComputedStyle(wizard).marginLeft,
      steps: [...wizard.querySelectorAll('.el-step__title')].map((el) => el.innerText.trim()),
      inputs: [...wizard.querySelectorAll('input')].map((el) => ({
        placeholder: el.getAttribute('placeholder'),
        aria: el.getAttribute('aria-label'),
        labels: el.labels ? [...el.labels].map((l) => l.innerText.trim()) : [],
      })),
    } : null
    return {
      url: location.href,
      viewport: { width: innerWidth, height: innerHeight },
      scrollWidth: document.documentElement.scrollWidth,
      bodyScrollWidth: document.body.scrollWidth,
      page: pageEl ? info(pageEl) : null,
      form: form ? info(form) : null,
      cards,
      statusTagsText: document.querySelector('.status-tags')?.innerText.replace(/\s+/g, ' ').trim(),
      statusUrlText: document.querySelector('.status-url')?.innerText.replace(/\s+/g, ' ').trim(),
      urlTag: urlTag ? {
        ...info(urlTag),
        scrollWidth: urlTag.scrollWidth,
        clientWidth: urlTag.clientWidth,
        title: urlTag.getAttribute('title'),
        overflow: getComputedStyle(urlTag).overflow,
        textOverflow: getComputedStyle(urlTag).textOverflow,
      } : null,
      switch: switchEl ? {
        ...info(switchEl),
        inputAria: switchInput?.getAttribute('aria-label') || null,
        inputRole: switchInput?.getAttribute('role') || null,
        inputChecked: switchInput?.checked,
        inputName: switchInput?.getAttribute('name') || null,
      } : null,
      formFields,
      wizard: wizardInfo,
      buttons,
      tags,
      alerts: [...document.querySelectorAll('.el-alert')].filter((el) => el.offsetWidth > 0).map((el) => ({
        ...info(el),
        title: el.querySelector('.el-alert__title')?.innerText.trim() || '',
        testid: el.getAttribute('data-testid'),
      })),
      usageText: document.querySelector('.usage-list')?.innerText.replace(/\s+/g, ' ').trim(),
    }
  })
  data.tagContrast = data.tags.map((t) => ({ text: t.text, fg: t.fg, bg: t.bg, ratio: contrast(t.fg, t.bg) }))
  data.buttonContrast = data.buttons.map((b) => ({
    aria: b.aria, text: b.text, width: b.width, fg: b.fg, bg: b.bg, ratio: contrast(b.fg, b.bg),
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
  await page.goto(`${BASE}/news/tunnel`, { waitUntil: 'domcontentloaded', timeout: 30000 })
  await page.waitForSelector('[data-guide="tunnel-page"]', { timeout: 30000, state: 'visible' })
  await page.waitForSelector('[data-guide="tunnel-form"]', { timeout: 30000, state: 'visible' })
  await page.waitForTimeout(1200)
}

const CONFIG_QUICK = {
  provider: 'cloudflare',
  local_port: 0,
  cpolar_authtoken_configured: false,
  cpolar_authtoken_masked: '',
  binary_path: '',
  auto_start: false,
  tunnel_mode: 'quick',
  tunnel_name: '',
  tunnel_id: '',
  credentials_file: '',
  hostname: '',
  cert_file: '',
}
const CONFIG_NAMED_STEP1 = { ...CONFIG_QUICK, tunnel_mode: 'named', cert_file: 'C:/Users/admin/.cloudflared/cert.pem' }
const CONFIG_NAMED_STEP2 = { ...CONFIG_NAMED_STEP1, tunnel_id: 'morningbrief-tunnel' }
const CONFIG_NAMED_DONE = { ...CONFIG_NAMED_STEP2, hostname: 'news.example.com' }
const STATUS_STOPPED = { status: 'stopped', provider: 'cloudflare', public_url: null, path_prefix: '/news' }
const STATUS_RUNNING = {
  status: 'running',
  provider: 'cloudflare',
  public_url: 'https://morningbrief-ui-regression-with-a-very-long-random-subdomain-abcdefghijklmn.trycloudflare.com',
  path_prefix: '/news',
}
const STATUS_FAIL = { code: 500, message: '隧道状态接口不可用', data: null }
const CONFIG_FAIL = { code: 500, message: '隧道配置读取失败', data: null }
const DOWNLOAD_FAIL = {
  code: 5001,
  message: 'cloudflared 下载失败，请手动放置后重试',
  data: {
    error_type: 'binary_download_failed',
    manual_path: 'D:/code/otherProjects/MorningBrief/runtime/data/cloudflared.exe',
    download_urls: [
      'https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe',
      'https://mirror.example.com/cloudflared-windows-amd64.exe',
    ],
  },
}
const TAILSCALE_AUTH_FAIL = {
  code: 5003,
  message: 'Tailscale Funnel 需要先在浏览器完成授权',
  data: {
    error_type: 'tailscale_funnel_auth',
    auth_url: 'https://login.tailscale.com/f/funnel?node=morningbrief-test',
  },
}

const api = (fixture) => ({ status: 200, json: { code: fixture.code || 0, message: fixture.message || 'ok', data: fixture.data ?? fixture } })

async function preparePage(p) {
  await p.addInitScript(() => {
    try { localStorage.removeItem('mb_draft_tunnel-config') } catch { /* ignore */ }
  })
}

async function scenarioPage(name, viewport, fixtures, action) {
  const p = await context.newPage()
  await p.setViewportSize(viewport)
  await preparePage(p)
  await p.route('**/admin/api/v1/tunnel/config', (route) => route.fulfill(api(fixtures.config || CONFIG_QUICK)))
  await p.route('**/admin/api/v1/tunnel/status', (route) => route.fulfill(api(fixtures.status || STATUS_STOPPED)))
  if (fixtures.start) await p.route('**/admin/api/v1/tunnel/start', (route) => route.fulfill(api(fixtures.start)))
  await goto(p)
  await p.waitForTimeout(600)
  if (action) await action(p)
  await p.waitForTimeout(350)
  const data = await snapshot(p, name)
  await p.close()
  return data
}

const V1440 = { width: 1440, height: 900 }
const V1024 = { width: 1024, height: 768 }

const browser = await chromium.launch({ channel: process.env.PW_CHANNEL || 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 } })
const page = await context.newPage()
const consoleErrors = []
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()) })
const apiResponses = []
page.on('response', (r) => {
  if (r.url().includes('/admin/api/v1/tunnel')) apiResponses.push({ status: r.status(), url: r.url() })
})

async function chooseCloudflare(page) {
  await page.locator('.config-form .el-select__wrapper').click()
  await page.waitForSelector('.el-select-dropdown:visible', { timeout: 5000 })
  const item = page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: 'Cloudflare Tunnel' }).first()
  await item.click()
  await page.waitForSelector('.el-radio-group', { timeout: 5000 })
  await page.waitForTimeout(250)
}

let d1440, dNamed, d1024, d1024Named, providerOptions
try {
  await login(page)
  await preparePage(page)
  await goto(page)
  d1440 = await snapshot(page, '1440-default')

  // Provider 下拉的可读项
  await page.locator('.config-form .el-select__wrapper').click()
  await page.waitForSelector('.el-select-dropdown:visible', { timeout: 5000 })
  providerOptions = await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').allInnerTexts()
  await page.screenshot({ path: path.join(OUT, `${label}-provider-menu-1440.png`), fullPage: true })
  await page.keyboard.press('Escape')

  // 固定域名向导
  await chooseCloudflare(page)
  await page.getByText('固定域名模式（需配置）', { exact: true }).click()
  await page.waitForSelector('.named-tunnel-wizard', { timeout: 5000 })
  await page.waitForTimeout(400)
  dNamed = await snapshot(page, '1440-named')

  // 1024 默认态：新开页面避免草稿影响
  const p1024 = await context.newPage()
  await preparePage(p1024)
  p1024.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()) })
  await p1024.setViewportSize({ width: 1024, height: 768 })
  await goto(p1024)
  d1024 = await snapshot(p1024, '1024-default')
  await chooseCloudflare(p1024)
  await p1024.getByText('固定域名模式（需配置）', { exact: true }).click()
  await p1024.waitForSelector('.named-tunnel-wizard', { timeout: 5000 })
  await p1024.waitForTimeout(400)
  d1024Named = await snapshot(p1024, '1024-named')

  // 关键异常/边界态：同一套脚本在修复前后各跑一次，保证指标可比
  const states = {}
  states.namedStep1 = await scenarioPage('1440-named-step1', V1440, { config: CONFIG_NAMED_STEP1 })
  states.namedStep2 = await scenarioPage('1440-named-step2', V1440, { config: CONFIG_NAMED_STEP2 })
  states.namedDone = await scenarioPage('1440-named-done', V1440, { config: CONFIG_NAMED_DONE })
  states.running1440 = await scenarioPage('1440-running', V1440, { config: CONFIG_NAMED_DONE, status: STATUS_RUNNING })
  states.running1024 = await scenarioPage('1024-running', V1024, { config: CONFIG_NAMED_DONE, status: STATUS_RUNNING })
  states.downloadError = await scenarioPage('1440-download-error', V1440, { start: DOWNLOAD_FAIL }, async (p) => {
    await p.locator('button[aria-label="启动隧道"]:visible').click()
    await p.waitForSelector('.download-error', { timeout: 5000 })
  })
  states.tailscaleAuth = await scenarioPage('1440-tailscale-auth', V1440, { start: TAILSCALE_AUTH_FAIL }, async (p) => {
    await p.locator('button[aria-label="启动隧道"]:visible').click()
    await p.waitForSelector('.tailscale-auth', { timeout: 5000 })
  })
  states.statusError = await scenarioPage('1440-status-error', V1440, { status: STATUS_FAIL })
  states.configError = await scenarioPage('1440-config-error', V1440, { config: CONFIG_FAIL })

  const result = {
    label,
    apiResponses,
    consoleErrors,
    providerOptions,
    d1440,
    dNamed,
    d1024,
    d1024Named,
    states,
  }
  fs.writeFileSync(path.join(OUT, `${label}-summary.json`), JSON.stringify(result, null, 2))

  const compact = {
    label,
    apiResponses,
    consoleErrors,
    providerOptions,
    statusTagsText: d1440.statusTagsText,
    statusUrlText: d1440.statusUrlText,
    urlTag: d1440.urlTag && { text: d1440.urlTag.text, width: d1440.urlTag.width, scrollWidth: d1440.urlTag.scrollWidth, clientWidth: d1440.urlTag.clientWidth, title: d1440.urlTag.title },
    switch: d1440.switch && { inputAria: d1440.switch.inputAria, inputRole: d1440.switch.inputRole, inputChecked: d1440.switch.inputChecked, width: d1440.switch.width, height: d1440.switch.height },
    formFields: d1440.formFields,
    buttons: d1440.buttonContrast,
    tags: d1440.tagContrast,
    overflow: { 1440: d1440.scrollWidth, 1024: d1024.scrollWidth, named1440: dNamed.scrollWidth, named1024: d1024Named.scrollWidth },
    wizard: dNamed.wizard && { x: dNamed.wizard.x, right: dNamed.wizard.right, width: dNamed.wizard.width, marginLeft: dNamed.wizard.marginLeft, inputs: dNamed.wizard.inputs },
    wizard1024: d1024Named.wizard && { x: d1024Named.wizard.x, right: d1024Named.wizard.right, width: d1024Named.wizard.width, marginLeft: d1024Named.wizard.marginLeft },
    cards: { d1440: d1440.cards.map((c) => ({ cls: c.cls, x: c.x, width: c.width, right: c.right })), d1024: d1024.cards.map((c) => ({ cls: c.cls, x: c.x, width: c.width, right: c.right })) },
    buttons1024: d1024.buttonContrast,
  }
  const stateDigest = Object.fromEntries(Object.entries(states).map(([name, d]) => [name, {
    statusTagsText: d.statusTagsText,
    statusUrlText: d.statusUrlText,
    urlTag: d.urlTag && {
      text: d.urlTag.text,
      width: d.urlTag.width,
      scrollWidth: d.urlTag.scrollWidth,
      clientWidth: d.urlTag.clientWidth,
      title: d.urlTag.title,
      ratio: contrast(d.urlTag.fg, d.urlTag.bg),
    },
    wizard: d.wizard && {
      width: d.wizard.width,
      right: d.wizard.right,
      inputs: d.wizard.inputs,
      steps: d.wizard.steps,
    },
    alerts: d.alerts.map((a) => ({ title: a.title, testid: a.testid, text: a.text })),
    buttons: d.buttonContrast,
    tags: d.tagContrast,
    scrollWidth: d.scrollWidth,
  }]))
  console.log(JSON.stringify({ ...compact, states: stateDigest }, null, 2))
} finally {
  await browser.close()
}
