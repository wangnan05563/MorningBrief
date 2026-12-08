import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

/**
 * 智能助手页 UI 质量回归（2026-11-21）
 *
 * 覆盖本轮真实巡检 + 修复后复测的 P0/P1/P2：
 * 1. 刷新模型 / 生成草稿 / 确认创建 / 丢弃 / 发送 不能只剩图标；
 * 2. 自动刷新必须有外部可读标签，开关轨道/文字不能低于非文本 3:1；
 * 3. 主按钮、危险/警告按钮、角色标识、成功标签、超时重试、停止生成 ≥ 4.5:1；
 * 4. 1024 顶部模型栏不横向溢出，动作卡字段可滚动有提示，成功卡 CTA 可见；
 * 5. 问答成功 / 超时重试 / 普通失败不进上下文 / 停止生成恢复输入；
 * 6. 中文 IME 组合态回车不误发，Shift+Enter 不发送；
 * 7. 六套主题下主要动作与角色标识对比度仍 ≥ 4.5:1。
 *
 * 运行：cd apps/admin-web && $env:PW_CHANNEL='chrome'; node node_modules/@playwright/test/cli.js test tests/assistant-ui.spec.js --config=playwright.config.js --workers=1
 */

const NAV_TIMEOUT = 30000
const THEMES = ['macaron', 'enterprise', 'creative', 'showcase', 'commerce', 'portfolio']

const ok = (data) => ({ status: 200, json: { code: 0, message: 'ok', data } })

const MODELS = {
  success: true,
  models: [
    { id: 'agnes-2.5-flash', owned_by: 'custom' },
    { id: 'text-embedding-v3', owned_by: 'custom' },
    { id: 'flux-image-1.1', owned_by: 'custom' },
  ],
}

const PLAN = {
  action_id: 'create_channel',
  target_route: '/channels',
  title: '新增频道',
  group: '频道管理',
  is_action: true,
  reason: '指令提到 AI 咨询，按新增资讯频道解析',
  fields: [
    { key: 'name', label: '频道名称', type: 'text', required: true, value: 'AI 前沿资讯', help: '频道定位清晰的中文名称，不超过 64 字' },
    { key: 'description', label: '频道描述', type: 'textarea', value: '面向科技从业者的 AI 前沿资讯', help: '一句话说明频道定位与受众' },
    { key: 'channel_type', label: '频道类型', type: 'select', value: 'news', options: [{ value: 'news', label: '资讯' }, { value: 'course', label: '课程' }, { value: 'audiobook', label: '有声读物' }], help: '默认资讯；课程/有声读物走章节列表' },
    { key: 'keywords', label: '关键词过滤', type: 'textarea', value: 'AI,大模型,机器人', help: '逗号分隔；留空表示不过滤' },
    { key: 'schedule_time', label: '定时触发', type: 'text', value: '04:00', help: 'HH:MM:SS 或 HH:MM' },
    { key: 'disclaimer_level', label: '风险提示', type: 'select', value: 'none', options: [{ value: 'none', label: '无（资讯）' }, { value: 'normal', label: '普通' }, { value: 'strong', label: '强提示（课程/资料）' }], help: '课程/资料类须显式「强提示」' },
    { key: 'selection_strategy', label: '选题策略', type: 'select', value: 'heat', options: [{ value: 'heat', label: '按热度' }, { value: 'outline', label: '按文档章节顺序' }], help: '课程频道建议按章节顺序' },
    { key: 'enable_ad', label: '投放广告', type: 'switch', value: 1, help: '开启则频道内容可插播广告' },
    { key: 'display_order', label: '展示排序', type: 'number', value: 0, help: '数值越小越靠前' },
    { key: 'material_lookback_days', label: '素材回溯(天)', type: 'number', value: 30, help: '1-90；留空继承动态回溯' },
    { key: 'cover_url', label: '封面图 URL', type: 'text', value: '', help: '留空用类型默认封面' },
    { key: 'auto_generate_prompts', label: '自动生成提示词', type: 'switch', value: 1, help: '创建后自动生成开场白/结尾/约束/改写模板' },
  ],
}

const parseRgb = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
const alpha = (s) => {
  const m = /rgba?\(([^)]+)\)/.exec(s)
  if (!m) return 1
  const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
  return p.length > 3 ? p[3] : 1
}
const luminance = (rgb) => {
  const a = rgb.map((v) => {
    v /= 255
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
  })
  return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
}
const contrast = (fg, bg) => {
  const [hi, lo] = [luminance(parseRgb(fg)), luminance(parseRgb(bg))].sort((a, b) => b - a)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}
const composite = (fg, bg) => {
  const f = parseRgb(fg); const b = parseRgb(bg); const a = alpha(fg)
  const mix = (x, y) => Math.round(x * a + y * (1 - a))
  return `rgb(${mix(f[0], b[0])}, ${mix(f[1], b[1])}, ${mix(f[2], b[2])})`
}

async function measureElement(locator) {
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
    if (/rgba?\(/.test(fg) && /\/|,/.test(fg)) {
      // 半透明文字按实际底色合成，避免把 alpha 当实色算对比度
      const m = /rgba?\(([^)]+)\)/.exec(fg)
      if (m) {
        const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
        if (p.length > 3 && p[3] < 1) fg = `rgb(${Math.round(p[0] * p[3] + parse(bg)[0] * (1 - p[3]))}, ${Math.round(p[1] * p[3] + parse(bg)[1] * (1 - p[3]))}, ${Math.round(p[2] * p[3] + parse(bg)[2] * (1 - p[3]))})`
      }
    }
    const r = node.getBoundingClientRect()
    return {
      fg,
      bg,
      text: node.innerText.trim(),
      w: Math.round(r.width),
      h: Math.round(r.height),
      x: Math.round(r.x),
      right: Math.round(r.right),
      bottom: Math.round(r.bottom),
    }
  })
}

async function measureButton(page, label) {
  const loc = page.locator(`button[aria-label="${label}"]:visible`).first()
  return measureElement(loc)
}

async function gotoReady(page) {
  await page.goto('/ai-qa', { waitUntil: 'domcontentloaded', timeout: NAV_TIMEOUT })
  await page.waitForSelector('[data-guide="assistant-page"]', { timeout: NAV_TIMEOUT, state: 'visible' })
  await page.waitForSelector('.as-tabs .el-tabs__item', { timeout: NAV_TIMEOUT })
  // 模型是真实上游拉取；mock 下也允许 30s 冷启动
  await page.waitForFunction(() => {
    const wrap = document.querySelector('.as-model-select .el-select__wrapper')
    return (wrap && !wrap.classList.contains('is-disabled')) || document.querySelector('.as-alert')
  }, null, { timeout: 30000 })
  await page.waitForTimeout(300)
}

async function tab(page, name) {
  await page.getByRole('tab', { name }).click()
  await page.waitForTimeout(300)
}

async function mockAssistant(page) {
  const calls = { plan: [], execute: [], chat: [] }
  let chatMode = 'success'

  await page.route('**/api/health/ready', (route) => route.fulfill(ok({ status: 'ok' })))
  // 宽口径兜底：未命中具体路由的管理端请求一律成功，避免 mock token 401 清登录态
  await page.route('**/admin/api/v1/**', (route) =>
    route.fulfill({ status: 200, json: { code: 0, message: 'ok', data: null } }),
  )
  await page.route('**/admin/api/v1/ai/models', (route) => route.fulfill(ok(MODELS)))
  await page.route('**/admin/api/v1/ai/selected-model', (route) => {
    if (route.request().method() === 'GET') return route.fulfill(ok({ model: 'agnes-2.5-flash' }))
    return route.fulfill(ok({ model: 'agnes-2.5-flash' }))
  })
  await page.route('**/admin/api/v1/assistant/plan', async (route) => {
    calls.plan.push(route.request().postDataJSON())
    await new Promise((r) => setTimeout(r, 300))
    return route.fulfill(ok(PLAN))
  })
  await page.route('**/admin/api/v1/assistant/execute', async (route) => {
    calls.execute.push(route.request().postDataJSON())
    await new Promise((r) => setTimeout(r, 300))
    return route.fulfill(ok({ channel_id: 901, name: 'AI 前沿资讯' }))
  })
  await page.route('**/admin/api/v1/ai/chat', async (route) => {
    calls.chat.push(route.request().postDataJSON())
    if (chatMode === 'hang') {
      await new Promise((r) => setTimeout(r, 4000))
      return route.abort().catch(() => {})
    }
    await new Promise((r) => setTimeout(r, 250))
    if (chatMode === 'timeout') {
      return route.fulfill(ok({ success: false, timeout: true, message: '等待模型响应超时（>120 秒），可以重试' }))
    }
    if (chatMode === 'error') {
      return route.fulfill(ok({ success: false, timeout: false, message: 'API Key 未配置（测试注入）' }))
    }
    return route.fulfill(ok({ success: true, reply: '这是知识库的测试回答，用来验证气泡角色与阅读对比度。' }))
  })

  return {
    calls,
    setChatMode: (v) => { chatMode = v },
    setModelsFail: null,
  }
}

async function setTheme(page, theme) {
  await page.evaluate((id) => {
    document.documentElement.dataset.theme = id
    localStorage.setItem('admin_theme', id)
  }, theme)
  // 主题切换会触发 Element 按钮的 color/background-color 过渡；120ms 时可能仍停在上一套
  // 主题的色值，commerce 实测会读到 showcase 的浅粉/白字（1.86:1）。测试统一禁用过渡，
  // 并等到 data-theme 真正落位，避免把过渡中间帧当成品对比度缺陷。
  await page.waitForFunction((id) => document.documentElement.dataset.theme === id, theme, { timeout: 3000 })
  await page.waitForTimeout(250)
}

test.describe('智能助手页 UI 质量', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(document, 'hidden', { get: () => false, configurable: true })
      Object.defineProperty(document, 'visibilityState', { get: () => 'visible', configurable: true })
    })
    await setLoginState(page, 'admin')
  })

  test('关键动作都有可见文字，自动刷新有可读标签，双视口无横向溢出', async ({ page }) => {
    await mockAssistant(page)

    for (const width of [1440, 1024]) {
      await page.setViewportSize({ width, height: width === 1440 ? 900 : 768 })
      await gotoReady(page)

      const refresh = await measureButton(page, '刷新模型')
      expect(refresh.text, `${width} 刷新模型只有图标`).toBe('刷新')
      expect(refresh.w, `${width} 刷新模型点击区过窄`).toBeGreaterThan(60)
      expect(contrast(refresh.fg, refresh.bg), `${width} 刷新模型对比度`).toBeGreaterThanOrEqual(4.5)

      const autoLabel = page.locator('.as-auto-refresh-label')
      await expect(autoLabel).toBeVisible()
      await expect(autoLabel).toHaveText('自动刷新')
      const autoSwitch = page.getByRole('switch', { name: '自动刷新模型列表' })
      // Element Switch 的可访问角色挂在视觉隐藏的原生 input 上，可见控制是外层 .el-switch；
      // 断言语义与勾选态用 input，点击与尺寸用可见控制，不能对 input 直接 toBeVisible。
      await expect(autoSwitch).toHaveAttribute('aria-label', '自动刷新模型列表')
      await expect(autoSwitch).toBeChecked()
      const autoControl = page.locator('.as-model-bar .el-switch').first()
      await expect(autoControl).toBeVisible()
      await autoControl.click()
      await expect(autoSwitch).not.toBeChecked()
      await autoControl.click()
      await expect(autoSwitch).toBeChecked()
      const core = await page.locator('.as-model-bar .el-switch__core').evaluate((el) => {
        const cs = getComputedStyle(el)
        const r = el.getBoundingClientRect()
        return { bg: cs.backgroundColor, w: Math.round(r.width), h: Math.round(r.height) }
      })
      expect(contrast(core.bg, 'rgb(255,255,255)'), `${width} 自动刷新轨道`).toBeGreaterThanOrEqual(3)

      const layout = await page.evaluate(() => {
        const title = document.querySelector('.as-title')?.getBoundingClientRect()
        const bar = document.querySelector('.as-model-bar')?.getBoundingClientRect()
        return {
          scrollWidth: document.documentElement.scrollWidth,
          innerWidth,
          title: title ? { right: Math.round(title.right), bottom: Math.round(title.bottom) } : null,
          bar: bar ? { x: Math.round(bar.x), y: Math.round(bar.y), right: Math.round(bar.right), bottom: Math.round(bar.bottom) } : null,
        }
      })
      expect(layout.scrollWidth, `${width} 出现页面横向滚动`).toBeLessThanOrEqual(layout.innerWidth)
      expect(layout.bar.right, `${width} 模型栏越界`).toBeLessThanOrEqual(layout.innerWidth)
      if (layout.title && layout.bar) {
        const sameRow = Math.abs(layout.title.bottom - layout.bar.bottom) < 30
        if (sameRow) expect(layout.bar.x, `${width} 标题与模型栏重叠`).toBeGreaterThanOrEqual(layout.title.right)
        else expect(layout.bar.y, `${width} 标题与模型栏重叠`).toBeGreaterThanOrEqual(layout.title.bottom)
      }

      const dispatchInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
      await expect(dispatchInput).toHaveAttribute('aria-label', '调度指令')
      const placeholder = await dispatchInput.evaluate((el) => {
        const cs = getComputedStyle(el)
        return { color: getComputedStyle(el, '::placeholder').color, bg: cs.backgroundColor }
      })
      expect(contrast(placeholder.color, placeholder.bg), `${width} 调度输入 placeholder`).toBeGreaterThanOrEqual(4.5)

      await dispatchInput.fill('帮我新增一个 AI 咨询频道')
      await page.waitForTimeout(300)
      const generate = await measureButton(page, '生成草稿')
      expect(generate.text).toBe('生成草稿')
      expect(generate.w).toBeGreaterThan(90)
      expect(contrast(generate.fg, generate.bg), `${width} 生成草稿对比度`).toBeGreaterThanOrEqual(4.5)

      await tab(page, '知识库问答')
      const qaInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
      await expect(qaInput).toHaveAttribute('aria-label', '知识库问题')
      await qaInput.fill('这篇内容讲了什么？')
      await page.waitForTimeout(300)
      const send = await measureButton(page, '发送')
      expect(send.text).toBe('发送')
      expect(contrast(send.fg, send.bg), `${width} 发送对比度`).toBeGreaterThanOrEqual(4.5)
    }
  })

  test('动作草稿可编辑、有滚动提示，确认落地请求真实，成功后 CTA 可读', async ({ page }) => {
    const mock = await mockAssistant(page)
    await page.setViewportSize({ width: 1440, height: 900 })
    await gotoReady(page)

    const dispatchInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
    await dispatchInput.fill('帮我新增一个 AI 咨询频道')
    await page.locator('button[aria-label="生成草稿"]:visible').click()
    await expect(page.locator('.as-action-card')).toBeVisible({ timeout: 5000 })
    await page.waitForTimeout(250)

    await expect(page.locator('.as-form-scroll-hint')).toContainText('共 12 项配置，可在表单内滚动查看')
    expect(await page.locator('.as-action-form .el-form-item').count()).toBe(12)
    const formScroll = await page.locator('.as-action-form').evaluate((el) => ({ scrollHeight: el.scrollHeight, clientHeight: el.clientHeight }))
    expect(formScroll.scrollHeight, '字段表单没有可滚动内容').toBeGreaterThan(formScroll.clientHeight)

    const userRole = await measureElement(page.locator('.as-msg-user .as-msg-role').first())
    const aiRole = await measureElement(page.locator('.as-msg-assistant .as-msg-role').first())
    expect(contrast(userRole.fg, userRole.bg), '用户角色标识对比度').toBeGreaterThanOrEqual(4.5)
    expect(contrast(aiRole.fg, aiRole.bg), 'AI 角色标识对比度').toBeGreaterThanOrEqual(4.5)

    const confirm = page.locator('button[aria-label="确认创建"]:visible')
    const discard = page.locator('button[aria-label="丢弃"]:visible')
    await expect(confirm).toContainText('确认创建')
    await expect(discard).toContainText('丢弃')
    const confirmBefore = await measureElement(confirm)
    const discardInfo = await measureElement(discard)
    expect(contrast(confirmBefore.fg, confirmBefore.bg), '确认创建对比度').toBeGreaterThanOrEqual(4.5)
    expect(contrast(discardInfo.fg, discardInfo.bg), '丢弃对比度').toBeGreaterThanOrEqual(4.5)

    const nameInput = page.locator('.as-action-form .el-form-item').filter({ hasText: '频道名称' }).locator('input').first()
    await nameInput.fill('   ')
    await page.waitForTimeout(250)
    await expect(confirm).toBeDisabled()
    await nameInput.fill('AI 前沿资讯')
    await page.waitForTimeout(250)
    await expect(confirm).toBeEnabled()

    const executeReq = page.waitForRequest(
      (req) => req.method() === 'POST' && req.url().includes('/admin/api/v1/assistant/execute'),
      { timeout: NAV_TIMEOUT },
    )
    await confirm.click()
    const request = await executeReq
    expect(request.postDataJSON().action_id).toBe('create_channel')
    expect(request.postDataJSON().fields.name).toBe('AI 前沿资讯')
    // waitForRequest 只能证明请求已发出，route 处理器记录 calls 可能还排在下一拍
    await expect.poll(() => mock.calls.execute.length).toBe(1)

    await expect(page.locator('.el-result')).toBeVisible({ timeout: 5000 })
    await expect(page.locator('.as-action-card .el-tag--success')).toContainText('已创建')
    const doneTag = await measureElement(page.locator('.as-action-card .el-tag--success').first())
    expect(contrast(doneTag.fg, doneTag.bg), '已创建标签对比度').toBeGreaterThanOrEqual(4.5)

    const goChannel = page.locator('button[aria-label="前往频道管理"]:visible')
    await expect(goChannel).toContainText('前往频道管理')
    const goInfo = await measureElement(goChannel)
    expect(contrast(goInfo.fg, goInfo.bg), '前往频道管理对比度').toBeGreaterThanOrEqual(4.5)
    expect(goInfo.h, '前往频道管理点击区高度').toBeGreaterThanOrEqual(24)

    await page.setViewportSize({ width: 1024, height: 768 })
    await tab(page, '知识库问答')
    await tab(page, '自动调度')
    await expect(goChannel).toBeInViewport()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1024)
  })

  test('问答成功、超时重试、失败不进上下文、停止生成恢复输入', async ({ page }) => {
    const mock = await mockAssistant(page)
    await gotoReady(page)
    await tab(page, '知识库问答')

    const qaInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
    await qaInput.fill('这篇内容讲了什么？')
    await page.waitForTimeout(250)
    const send = await measureButton(page, '发送')
    expect(contrast(send.fg, send.bg), '发送按钮对比度').toBeGreaterThanOrEqual(4.5)
    await page.locator('button[aria-label="发送"]:visible').click()
    await expect(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-content').first()).toContainText('这是知识库的测试回答')
    await expect(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-role').first()).toBeVisible()
    await page.waitForTimeout(300)
    const aiRole = await measureElement(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-role').first())
    expect(contrast(aiRole.fg, aiRole.bg), '问答 AI 角色标识对比度').toBeGreaterThanOrEqual(4.5)

    mock.setChatMode('timeout')
    await qaInput.fill('再问一次，看看超时提示')
    await page.locator('button[aria-label="发送"]:visible').click()
    await page.waitForSelector('.el-tab-pane:visible .as-msg-actions', { timeout: 5000 })
    const retry = await measureButton(page, '重试这一问')
    expect(contrast(retry.fg, retry.bg), '超时重试按钮对比度').toBeGreaterThanOrEqual(4.5)

    mock.setChatMode('success')
    await page.locator('button[aria-label="重试这一问"]:visible').click()
    await expect(page.locator('.el-tab-pane:visible .as-msg-content-failed')).toHaveCount(0, { timeout: 5000 })
    await expect(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-content').last()).toContainText('这是知识库的测试回答')

    mock.setChatMode('error')
    await qaInput.fill('再问一次，看看普通错误')
    await page.locator('button[aria-label="发送"]:visible').click()
    await page.waitForFunction(() => {
      const pane = [...document.querySelectorAll('.el-tab-pane')].find((el) => el.offsetHeight > 0)
      return pane && [...pane.querySelectorAll('.as-msg-content-failed')].some((el) => el.innerText.includes('API Key'))
    }, null, { timeout: 5000 })
    const lastFailed = page.locator('.el-tab-pane:visible .as-msg-content-failed').last()
    await expect(lastFailed.locator('button[aria-label="重试这一问"]')).toHaveCount(0)

    mock.setChatMode('success')
    const beforeChats = mock.calls.chat.length
    await qaInput.fill('正常问题：这篇内容讲了什么？')
    await page.locator('button[aria-label="发送"]:visible').click()
    await expect.poll(() => mock.calls.chat.length, { timeout: 5000 }).toBe(beforeChats + 1)
    await page.waitForTimeout(500)
    const lastChat = mock.calls.chat.at(-1)
    expect(JSON.stringify(lastChat.messages)).not.toContain('API Key')
    expect(JSON.stringify(lastChat.messages)).not.toContain('等待模型响应超时')
    expect(JSON.stringify(lastChat.messages)).toContain('正常问题')

    mock.setChatMode('hang')
    await qaInput.fill('这个问题会挂起，我要停止生成')
    await page.locator('button[aria-label="发送"]:visible').click()
    await expect(page.locator('button[aria-label="停止生成"]:visible')).toBeVisible({ timeout: 3000 })
    await expect(page.locator('button[aria-label="发送"]:visible')).toBeDisabled()
    const stop = await measureButton(page, '停止生成')
    expect(contrast(stop.fg, stop.bg), '停止生成对比度').toBeGreaterThanOrEqual(4.5)
    await page.locator('button[aria-label="停止生成"]:visible').click()
    await page.waitForFunction(() => {
      const pane = [...document.querySelectorAll('.el-tab-pane')].find((el) => el.offsetHeight > 0)
      return pane && [...pane.querySelectorAll('.as-msg-content')].some((el) => el.innerText.includes('已停止生成'))
    }, null, { timeout: 3000 })
    await expect(page.locator('button[aria-label="停止生成"]:visible')).toHaveCount(0)
    await expect(qaInput).toBeEnabled()
    await expect(qaInput).toHaveValue('这个问题会挂起，我要停止生成')
  })

  test('IME 组合态回车不发送，Shift+Enter 保留换行', async ({ page }) => {
    const mock = await mockAssistant(page)
    await gotoReady(page)

    const dispatchInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
    await dispatchInput.fill('中文输入法组合态测试')
    await dispatchInput.dispatchEvent('keydown', { key: 'Enter', code: 'Enter', isComposing: true, bubbles: true })
    await page.waitForTimeout(250)
    expect(mock.calls.plan).toHaveLength(0)
    await expect(dispatchInput).toHaveValue('中文输入法组合态测试')

    await tab(page, '知识库问答')
    const qaInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
    await qaInput.fill('中文输入法组合态测试')
    await qaInput.dispatchEvent('keydown', { key: 'Enter', code: 'Enter', isComposing: true, bubbles: true })
    await page.waitForTimeout(250)
    expect(mock.calls.chat).toHaveLength(0)

    await qaInput.dispatchEvent('keydown', { key: 'Enter', code: 'Enter', shiftKey: true, bubbles: true })
    await page.waitForTimeout(250)
    expect(mock.calls.chat).toHaveLength(0)
    await expect(qaInput).toHaveValue('中文输入法组合态测试')
  })

  test('六套主题下主按钮、危险按钮、角色标识仍 ≥ 4.5:1', async ({ page }) => {
    await mockAssistant(page)
    await gotoReady(page)
    // 本用例只验证主题稳定态的最终配色，不验证过渡动画；禁用过渡避免读到上一套主题的中间帧
    await page.addStyleTag({ content: '*, *::before, *::after { transition: none !important; animation: none !important; }' })
    const dispatchInput = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
    await dispatchInput.fill('帮我新增一个 AI 咨询频道')
    await page.locator('button[aria-label="生成草稿"]:visible').click()
    await expect(page.locator('.as-action-card')).toBeVisible({ timeout: 5000 })
    await page.waitForTimeout(250)

    for (const theme of THEMES) {
      await setTheme(page, theme)
      const confirm = await measureButton(page, '确认创建')
      const discard = await measureButton(page, '丢弃')
      const userRole = await measureElement(page.locator('.as-msg-user .as-msg-role').first())
      const aiRole = await measureElement(page.locator('.as-msg-assistant .as-msg-role').first())
      expect(confirm.text, `${theme} 确认创建文字`).toContain('确认创建')
      expect(contrast(confirm.fg, confirm.bg), `${theme} 确认创建`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(discard.fg, discard.bg), `${theme} 丢弃`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(userRole.fg, userRole.bg), `${theme} 用户角色`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(aiRole.fg, aiRole.bg), `${theme} AI 角色`).toBeGreaterThanOrEqual(4.5)

      if (theme === 'showcase') {
        // 暗色主题曾把 Tooltip 正文算成 --el-bg-color（#15151F）压 #1E1E2A，实测 1.03:1
        await page.mouse.move(0, 0)
        await page.waitForTimeout(150)
        await page.locator('button[aria-label="生成草稿"]:visible').hover()
        await page.waitForTimeout(300)
        const tooltip = await measureElement(page.locator('.el-popper.is-dark:visible').last())
        expect(tooltip.text, 'showcase Tooltip 文本').toContain('生成草稿')
        expect(contrast(tooltip.fg, tooltip.bg), 'showcase Tooltip 对比度').toBeGreaterThanOrEqual(4.5)
        await page.mouse.move(0, 0)
      }
    }

    await setTheme(page, 'macaron')
    await page.locator('button[aria-label="确认创建"]:visible').click()
    await expect(page.locator('.el-result')).toBeVisible({ timeout: 5000 })
    for (const theme of THEMES) {
      await setTheme(page, theme)
      const successTag = await measureElement(page.locator('.as-action-card .el-tag--success').first())
      const goChannel = await measureButton(page, '前往频道管理')
      expect(contrast(successTag.fg, successTag.bg), `${theme} 已创建标签`).toBeGreaterThanOrEqual(4.5)
      expect(contrast(goChannel.fg, goChannel.bg), `${theme} 前往频道管理`).toBeGreaterThanOrEqual(4.5)
    }
  })
})
