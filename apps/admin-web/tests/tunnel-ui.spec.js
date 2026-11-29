import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 内网穿透页 UI 质量回归（2026-11-21）
 *
 * 覆盖真实巡检发现并已修复的 P1/P2：
 * 1. 启动/停止/保存/授权/创建/配置 DNS/复制/打开/下载源不再只有图标；
 * 2. 主按钮、危险按钮、错误态重试、复制/打开、下载源 ≥ 4.5:1；
 * 3. 1024 下长公网地址不再被裁成 URL 中段，完整可读且有 title；
 * 4. 固定域名向导第 1/2 步有可见 label 与可访问名；
 * 5. 状态接口失败显示「状态未知 + 页内重试」，不再伪装成已停止；
 * 6. 启动/停止/保存配置的请求契约与状态回写；
 * 7. 1440/1024 无横向溢出，六套主题关键动作仍 ≥ 4.5:1。
 *
 * 运行：cd apps/admin-web && $env:PW_CHANNEL='chrome';
 *   node node_modules/@playwright/test/cli.js test tests/tunnel-ui.spec.js --config=playwright.config.js --workers=1
 */

const NAV_TIMEOUT = 30000
const THEMES = ['macaron', 'enterprise', 'creative', 'showcase', 'commerce', 'portfolio']
const LONG_URL = 'https://morningbrief-ui-regression-with-a-very-long-random-subdomain-abcdefghijklmn.trycloudflare.com'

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
const STATUS_RUNNING = { status: 'running', provider: 'cloudflare', public_url: LONG_URL, path_prefix: '/news' }
const STATUS_RUNNING_SHORT = { status: 'running', provider: 'cloudflare', public_url: 'https://demo.trycloudflare.com', path_prefix: '/news' }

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

const ok = (data) => ({ status: 200, json: { code: 0, message: 'ok', data } })
const biz = (fixture) => ({ status: 200, json: { code: fixture.code, message: fixture.message, data: fixture.data } })

const parseRgb = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
const alpha = (s) => {
  const m = /rgba?\(([^)]+)\)/.exec(s || '')
  if (!m) return 1
  const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
  return p.length > 3 ? p[3] : 1
}
const luminance = (rgb) => rgb.map((v) => {
  v /= 255
  return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4
}).reduce((acc, v, i) => acc + v * [0.2126, 0.7152, 0.0722][i], 0)
const contrast = (fg, bg) => {
  const [hi, lo] = [luminance(parseRgb(fg)), luminance(parseRgb(bg))].sort((a, b) => b - a)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}

async function measure(locator) {
  return locator.evaluate((node) => {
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
    const cs = getComputedStyle(node)
    const bg = effectiveBg(node)
    let fg = cs.color
    const m = /rgba?\(([^)]+)\)/.exec(fg)
    if (m) {
      const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
      if (p.length > 3 && p[3] < 1) {
        fg = `rgb(${Math.round(p[0] * p[3] + parse(bg)[0] * (1 - p[3]))}, ${Math.round(p[1] * p[3] + parse(bg)[1] * (1 - p[3]))}, ${Math.round(p[2] * p[3] + parse(bg)[2] * (1 - p[3]))})`
      }
    }
    const r = node.getBoundingClientRect()
    return {
      text: (node.innerText || '').replace(/\s+/g, ' ').trim(),
      fg,
      bg,
      width: Math.round(r.width),
      height: Math.round(r.height),
      right: Math.round(r.right),
      scrollWidth: node.scrollWidth,
      clientWidth: node.clientWidth,
      title: node.getAttribute('title'),
      label: node.getAttribute('aria-label'),
      whiteSpace: cs.whiteSpace,
      textAlign: cs.textAlign,
    }
  })
}

const button = (page, label) => page.locator(`button[aria-label="${label}"]:visible`).first()

async function mockTunnel(page, options = {}) {
  const state = {
    config: options.config || CONFIG_QUICK,
    status: options.status || STATUS_STOPPED,
    statusFail: !!options.statusFail,
    configFail: !!options.configFail,
    startError: options.startError || null,
    startResult: options.startResult || STATUS_RUNNING_SHORT,
    stopResult: options.stopResult || STATUS_STOPPED,
    configPosts: [],
  }

  await page.route('**/admin/api/v1/tunnel/config', async (route) => {
    if (route.request().method() === 'GET') {
      return route.fulfill(state.configFail ? biz({ code: 500, message: '隧道配置读取失败', data: null }) : ok(state.config))
    }
    state.configPosts.push(route.request().postDataJSON())
    return route.fulfill(ok(null))
  })
  await page.route('**/admin/api/v1/tunnel/status', (route) => route.fulfill(
    state.statusFail
      ? biz({ code: 500, message: '隧道状态接口不可用', data: null })
      : ok(state.status),
  ))
  await page.route('**/admin/api/v1/tunnel/start', (route) => {
    if (state.startError) return route.fulfill(biz(state.startError))
    state.status = state.startResult
    return route.fulfill(ok(state.startResult))
  })
  await page.route('**/admin/api/v1/tunnel/stop', (route) => {
    state.status = state.stopResult
    return route.fulfill(ok(state.stopResult))
  })
  return state
}

async function gotoReady(page) {
  await page.goto('/news/tunnel', { waitUntil: 'domcontentloaded', timeout: NAV_TIMEOUT })
  await page.waitForSelector('[data-guide="tunnel-page"]', { timeout: NAV_TIMEOUT, state: 'visible' })
  await page.waitForSelector('[data-guide="tunnel-form"]', { timeout: NAV_TIMEOUT, state: 'visible' })
  await page.waitForTimeout(500)
}

async function setTheme(page, theme) {
  await page.evaluate((id) => {
    document.documentElement.dataset.theme = id
    localStorage.setItem('admin_theme', id)
  }, theme)
  await page.waitForFunction((id) => document.documentElement.dataset.theme === id, theme, { timeout: 3000 })
  await page.waitForTimeout(200)
}

test.beforeEach(async ({ page, context }) => {
  // 只注入 localStorage 的 admin_role 能过路由守卫，但后端鉴权是 HttpOnly Cookie：
  // 不先真实登录，Layout 1.5s 后的版本检查会吃 401，把页面踢回登录页，点击/轮询全部超时。
  const login = await context.request.post('http://localhost:5190/news/admin/api/v1/auth/login', {
    data: { username: 'admin', password: 'admin123' },
  })
  expect(login.ok(), `真实登录失败：${login.status()} ${await login.text()}`).toBeTruthy()
  await setLoginState(page, 'admin')
})

test.describe('内网穿透页 UI 质量', () => {
  test('关键动作都有可见文字，1440/1024 无横向溢出', async ({ page }) => {
    await mockTunnel(page)

    for (const width of [1440, 1024]) {
      await page.setViewportSize({ width, height: width === 1440 ? 900 : 768 })
      await gotoReady(page)

      for (const label of ['启动隧道', '停止', '保存配置']) {
        const info = await measure(button(page, label))
        expect(info.text, `${width} ${label} 只剩图标`).toBe(label)
        expect(info.width, `${width} ${label} 点击区过窄`).toBeGreaterThanOrEqual(60)
        expect(contrast(info.fg, info.bg), `${width} ${label} 对比度`).toBeGreaterThanOrEqual(4.5)
      }

      const layout = await page.evaluate(() => ({
        scrollWidth: document.documentElement.scrollWidth,
        innerWidth,
        configCard: document.querySelector('.config-card')?.getBoundingClientRect().right,
        statusCard: document.querySelector('.status-card')?.getBoundingClientRect().right,
      }))
      expect(layout.scrollWidth, `${width} 页面横向滚动`).toBeLessThanOrEqual(layout.innerWidth)
      expect(layout.configCard, `${width} 配置卡越界`).toBeLessThanOrEqual(layout.innerWidth)
      expect(layout.statusCard, `${width} 状态卡越界`).toBeLessThanOrEqual(layout.innerWidth)
    }
  })

  test('1024 长公网地址完整可读，复制/打开有文字，运行中停止按钮可读', async ({ page }) => {
    await mockTunnel(page, { config: CONFIG_NAMED_DONE, status: STATUS_RUNNING })
    await page.setViewportSize({ width: 1024, height: 768 })
    await gotoReady(page)

    const urlTag = await measure(page.locator('.status-url .url-tag'))
    expect(urlTag.text).toBe(LONG_URL)
    expect(urlTag.title, '长地址缺少完整地址 title').toBe(LONG_URL)
    expect(urlTag.scrollWidth, '长地址仍被裁切').toBeLessThanOrEqual(urlTag.clientWidth + 2)
    expect(urlTag.whiteSpace, '长地址未允许换行').toBe('normal')
    expect(urlTag.textAlign, '长地址不是左对齐').toBe('left')

    for (const label of ['复制', '打开']) {
      const info = await measure(button(page, label))
      expect(info.text, `${label} 只剩图标`).toBe(label)
      expect(info.width, `${label} 点击区过窄`).toBeGreaterThanOrEqual(44)
      expect(contrast(info.fg, info.bg), `${label} 对比度`).toBeGreaterThanOrEqual(4.5)
    }

    await expect(page.locator('.status-tags .el-tag').filter({ hasText: '固定域名' })).toBeVisible()
    await expect(button(page, '启动隧道')).toBeDisabled()
    const stop = await measure(button(page, '停止'))
    expect(stop.text).toBe('停止')
    expect(contrast(stop.fg, stop.bg), '运行中停止按钮对比度').toBeGreaterThanOrEqual(4.5)
    await expect(button(page, '停止')).toBeEnabled()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1024)
  })

  test('固定域名向导第 1 步：字段有可见 label 与可访问名，按钮可读', async ({ page }) => {
    await mockTunnel(page, { config: CONFIG_NAMED_STEP1 })
    await page.setViewportSize({ width: 1024, height: 768 })
    await gotoReady(page)

    await expect(page.locator('.named-tunnel-wizard')).toBeVisible()
    await expect(page.locator('.step-label').filter({ hasText: '隧道名称' })).toBeVisible()
    const input = page.locator('.named-tunnel-wizard input').first()
    await expect(input).toHaveAttribute('aria-label', '隧道名称')
    expect(await input.evaluate((el) => [...el.labels].map((l) => l.innerText.trim()))).toContain('隧道名称')

    const create = await measure(button(page, '创建隧道'))
    expect(create.text).toBe('创建隧道')
    await expect(button(page, '创建隧道')).toBeDisabled()
    await input.fill('morningbrief-test')
    await expect(button(page, '创建隧道')).toBeEnabled()
    // 从 disabled 灰态到实底主色有 0.1s CSS 过渡，必须等终态，否则量到的是过渡中的中间色。
    await expect(button(page, '创建隧道')).toHaveCSS('background-color', 'rgb(47, 111, 99)')
    await expect(button(page, '创建隧道')).toHaveCSS('color', 'rgb(255, 255, 255)')
    const enabled = await measure(button(page, '创建隧道'))
    expect(contrast(enabled.fg, enabled.bg), `创建隧道对比度 fg=${enabled.fg} bg=${enabled.bg}`).toBeGreaterThanOrEqual(4.5)
  })

  test('固定域名向导第 2 步：域名有可见 label 与可访问名，按钮可读', async ({ page }) => {
    await mockTunnel(page, { config: CONFIG_NAMED_STEP2 })
    await page.setViewportSize({ width: 1024, height: 768 })
    await gotoReady(page)

    await expect(page.locator('.step-label').filter({ hasText: '域名' })).toBeVisible()
    const input = page.locator('.named-tunnel-wizard input').first()
    await expect(input).toHaveAttribute('aria-label', '域名')
    expect(await input.evaluate((el) => [...el.labels].map((l) => l.innerText.trim()))).toContain('域名')

    const dns = await measure(button(page, '配置 DNS'))
    expect(dns.text).toBe('配置 DNS')
    await expect(button(page, '配置 DNS')).toBeDisabled()
    await input.fill('news.example.com')
    await expect(button(page, '配置 DNS')).toBeEnabled()
    await expect(button(page, '配置 DNS')).toHaveCSS('background-color', 'rgb(47, 111, 99)')
    await expect(button(page, '配置 DNS')).toHaveCSS('color', 'rgb(255, 255, 255)')
    const enabled = await measure(button(page, '配置 DNS'))
    expect(contrast(enabled.fg, enabled.bg), `配置 DNS 对比度 fg=${enabled.fg} bg=${enabled.bg}`).toBeGreaterThanOrEqual(4.5)
  })

  test('启动/停止/保存配置：请求契约真实，状态回写正确', async ({ page }) => {
    const mock = await mockTunnel(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    const startReq = page.waitForRequest((req) => req.method() === 'POST' && req.url().includes('/admin/api/v1/tunnel/start'))
    await button(page, '启动隧道').click()
    await startReq
    await expect(page.locator('.status-tags .el-tag').first()).toContainText('运行中')
    await expect(page.locator('.status-tags .el-tag').filter({ hasText: '固定域名' })).toHaveCount(0)
    await expect(button(page, '启动隧道')).toBeDisabled()
    await expect(button(page, '停止')).toBeEnabled()
    await expect(page.locator('.el-message').filter({ hasText: '隧道已启动' })).toBeVisible()

    const stopReq = page.waitForRequest((req) => req.method() === 'POST' && req.url().includes('/admin/api/v1/tunnel/stop'))
    await button(page, '停止').click()
    await stopReq
    await expect(page.locator('.status-tags .el-tag').first()).toContainText('已停止')
    await expect(button(page, '停止')).toBeDisabled()
    await expect(page.locator('.el-message').filter({ hasText: '隧道已关闭' })).toBeVisible()

    const saveReq = page.waitForRequest((req) => req.method() === 'POST' && req.url().includes('/admin/api/v1/tunnel/config'))
    await button(page, '保存配置').click()
    const req = await saveReq
    expect(req.postDataJSON()).toMatchObject({
      provider: 'cloudflare',
      local_port: 0,
      cpolar_authtoken: '',
      binary_path: '',
      auto_start: false,
      tunnel_mode: 'quick',
    })
    await expect(page.locator('.el-message').filter({ hasText: '配置已保存' })).toBeVisible()
    expect(mock.configPosts).toHaveLength(1)
  })

  test('状态接口失败显示「状态未知」并可重试恢复', async ({ page }) => {
    const mock = await mockTunnel(page, { statusFail: true })
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    await expect(page.locator('[data-testid="tunnel-status-error"]')).toBeVisible()
    await expect(page.locator('[data-testid="tunnel-status-error"]')).toContainText('隧道状态获取失败')
    await expect(page.locator('.status-tags .el-tag').first()).toContainText('状态未知')
    await expect(button(page, '启动隧道')).toBeDisabled()
    const retry = await measure(button(page, '重试状态'))
    expect(retry.text).toBe('重试状态')
    expect(contrast(retry.fg, retry.bg), '重试状态对比度').toBeGreaterThanOrEqual(4.5)

    mock.statusFail = false
    await button(page, '重试状态').click()
    await expect(page.locator('[data-testid="tunnel-status-error"]')).toHaveCount(0)
    await expect(page.locator('.status-tags .el-tag').first()).toContainText('已停止')
    await expect(button(page, '启动隧道')).toBeEnabled()
  })

  test('运行中状态接口失败：旧公网地址撤下、停止禁用，重试后恢复', async ({ page }) => {
    const mock = await mockTunnel(page, { status: STATUS_RUNNING })
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    await expect(page.locator('.status-url .url-tag')).toHaveText(LONG_URL)
    await expect(button(page, '停止')).toBeEnabled()

    mock.statusFail = true
    await expect(page.locator('[data-testid="tunnel-status-error"]')).toBeVisible({ timeout: 10000 })
    await expect(page.locator('.status-url .url-tag')).toHaveCount(0)
    await expect(button(page, '停止')).toBeDisabled()

    mock.statusFail = false
    await button(page, '重试状态').click()
    await expect(page.locator('.status-url .url-tag')).toHaveText(LONG_URL)
    await expect(button(page, '停止')).toBeEnabled()
  })

  test('配置加载失败：页内错误态、重试有文字、保存禁用', async ({ page }) => {
    await mockTunnel(page, { configFail: true })
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    await expect(page.locator('.config-load-error')).toBeVisible()
    await expect(page.locator('.config-load-error')).toContainText('配置加载失败：隧道配置读取失败')
    const retry = await measure(button(page, '重新加载'))
    expect(retry.text).toBe('重新加载')
    expect(contrast(retry.fg, retry.bg), '重新加载对比度').toBeGreaterThanOrEqual(4.5)
    await expect(button(page, '保存配置')).toBeDisabled()
    await expect(button(page, '启动隧道')).toBeDisabled()
  })

  test('下载失败与 Tailscale 授权：指引按钮有可见文字和可读对比度', async ({ page }) => {
    const mock = await mockTunnel(page, { startError: DOWNLOAD_FAIL })
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    await button(page, '启动隧道').click()
    await expect(page.locator('.download-error')).toBeVisible()
    for (const label of ['复制路径', '下载源 1（github.com）', '下载源 2（mirror.example.com）']) {
      const info = await measure(button(page, label))
      expect(info.text).toBe(label)
      expect(info.width).toBeGreaterThan(60)
      expect(contrast(info.fg, info.bg), `${label} 对比度`).toBeGreaterThanOrEqual(4.5)
    }

    mock.startError = TAILSCALE_AUTH_FAIL
    await button(page, '启动隧道').click()
    await expect(page.locator('.tailscale-auth')).toBeVisible()
    const auth = await measure(button(page, '前往授权'))
    expect(auth.text).toBe('前往授权')
    expect(auth.width).toBeGreaterThan(60)
    expect(contrast(auth.fg, auth.bg), '前往授权对比度').toBeGreaterThanOrEqual(4.5)
  })

  test('六套主题下关键动作与状态标签仍 ≥ 4.5:1', async ({ page }) => {
    await mockTunnel(page, { config: CONFIG_NAMED_DONE, status: STATUS_RUNNING })
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)
    await page.addStyleTag({ content: '*, *::before, *::after { transition: none !important; animation: none !important; }' })

    for (const theme of THEMES) {
      await setTheme(page, theme)
      const stop = await measure(button(page, '停止'))
      const save = await measure(button(page, '保存配置'))
      const copy = await measure(button(page, '复制'))
      const urlTag = await measure(page.locator('.status-url .url-tag'))
      const fixedTag = await measure(page.locator('.status-tags .el-tag').filter({ hasText: '固定域名' }))
      expect(contrast(stop.fg, stop.bg), `${theme} 停止`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(save.fg, save.bg), `${theme} 保存配置`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(copy.fg, copy.bg), `${theme} 复制`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(urlTag.fg, urlTag.bg), `${theme} 公网地址`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(fixedTag.fg, fixedTag.bg), `${theme} 固定域名`).toBeGreaterThanOrEqual(4.5)
    }
  })
})
