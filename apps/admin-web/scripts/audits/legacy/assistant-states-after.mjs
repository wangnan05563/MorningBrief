import { chromium } from 'playwright'
import path from 'node:path'
import fs from 'node:fs'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-assistant'
const BASE = 'http://localhost:5181/news'
fs.mkdirSync(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const consoleErrors = []
page.on('console', (m) => { if (m.type() === 'error') consoleErrors.push(m.text()) })
page.on('pageerror', (e) => consoleErrors.push('pageerror: ' + e.message))

const rgb = (s) => (s.match(/\d+(\.\d+)?/g) || []).slice(0, 3).map(Number)
const alpha = (s) => {
  const m = /rgba?\(([^)]+)\)/.exec(s)
  if (!m) return 1
  const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number)
  return p.length > 3 ? p[3] : 1
}
const lum = (c) => {
  const a = c.map((v) => {
    v /= 255
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
  })
  return 0.2126 * a[0] + 0.7152 * a[1] + 0.0722 * a[2]
}
const ratio = (fg, bg) => {
  const [hi, lo] = [lum(rgb(fg)), lum(rgb(bg))].sort((x, y) => y - x)
  return +((hi + 0.05) / (lo + 0.05)).toFixed(2)
}
async function styleOf(locator) {
  return locator.evaluate((node) => {
    const cs = getComputedStyle(node)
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
    const layers = []
    let cur = node
    while (cur) {
      const c = parse(getComputedStyle(cur).backgroundColor)
      if (c[3] > 0) layers.push(c)
      if (c[3] >= 1) break
      cur = cur.parentElement
    }
    let bg = [255, 255, 255, 1]
    for (let i = layers.length - 1; i >= 0; i -= 1) bg = blend(layers[i], bg)
    const effectiveBg = `rgb(${Math.round(bg[0])}, ${Math.round(bg[1])}, ${Math.round(bg[2])})`
    const r = node.getBoundingClientRect()
    return { fg: cs.color, bg: effectiveBg, text: node.innerText.trim(), w: Math.round(r.width), h: Math.round(r.height), x: Math.round(r.x), y: Math.round(r.y), right: Math.round(r.right), fs: cs.fontSize, fw: cs.fontWeight, border: cs.borderColor, opacity: cs.opacity }
  })
}
async function buttonInfo(label) {
  const loc = page.locator(`.assistant button[aria-label="${label}"]:visible`).first()
  if (!(await loc.count())) return null
  const s = await styleOf(loc)
  return { ...s, contrast: ratio(s.fg, s.bg), disabled: await loc.isDisabled() }
}
async function buttonsVisible() {
  const els = await page.locator('.assistant button[aria-label]:visible').evaluateAll((els) => els.map((el) => {
    const cs = getComputedStyle(el)
    let bg = cs.backgroundColor
    if (bg === 'rgba(0, 0, 0, 0)') {
      let p = el.parentElement
      while (p && getComputedStyle(p).backgroundColor === 'rgba(0, 0, 0, 0)') p = p.parentElement
      bg = p ? getComputedStyle(p).backgroundColor : 'rgb(255,255,255)'
    }
    const r = el.getBoundingClientRect()
    return { label: el.getAttribute('aria-label'), text: el.innerText.trim(), w: Math.round(r.width), h: Math.round(r.height), fg: cs.color, bg, disabled: !!el.disabled }
  }))
  return els.map((i) => ({ ...i, contrast: ratio(i.fg, i.bg) }))
}
async function login() {
  await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded', timeout: 90000 })
  await page.waitForSelector('button[aria-label="登录"]', { timeout: 60000 })
  await page.getByPlaceholder('请输入用户名').fill('admin')
  await page.getByPlaceholder('请输入密码').fill('admin123')
  await page.locator('button[aria-label="登录"]').click()
  await page.waitForURL((url) => !url.pathname.includes('/login'), { timeout: 30000 })
}
async function waitPageReady() {
  await page.waitForSelector('[data-guide="assistant-page"]', { timeout: 60000, state: 'visible' })
  await page.waitForFunction(() => {
    const wrap = document.querySelector('.as-model-select .el-select__wrapper')
    return (wrap && !wrap.classList.contains('is-disabled')) || document.querySelector('.as-alert')
  }, null, { timeout: 90000 })
  await page.waitForTimeout(500)
}

const planFixture = {
  action_id: 'create_channel',
  target_route: '/channels',
  title: '新增频道',
  group: '频道管理',
  is_action: true,
  reason: '指令提到 AI 咨询，按新增资讯频道解析',
  fields: [
    { key: 'name', label: '频道名称', type: 'text', required: true, value: 'AI 前沿资讯', help: '频道定位清晰的中文名称，不超过 64 字，如「AI 前沿资讯」' },
    { key: 'description', label: '频道描述', type: 'textarea', required: false, value: '面向科技从业者的 AI 前沿资讯', help: '一句话说明频道定位与受众，用于生成开场白/结尾/改写模板' },
    { key: 'channel_type', label: '频道类型', type: 'select', required: false, value: 'news', options: [{ value: 'news', label: '资讯' }, { value: 'course', label: '课程' }, { value: 'audiobook', label: '有声读物' }], help: '默认资讯；课程/有声读物走章节列表 + 学习进度 UI' },
    { key: 'keywords', label: '关键词过滤', type: 'textarea', required: false, value: 'AI,大模型,机器人', help: '逗号分隔，如「AI,大模型,机器人」；留空表示不过滤' },
    { key: 'schedule_time', label: '定时触发', type: 'text', required: false, value: '04:00', help: 'HH:MM:SS 或 HH:MM，如 04:00:00；留空使用全局默认(05:00)' },
    { key: 'disclaimer_level', label: '风险提示', type: 'select', required: false, value: 'none', options: [{ value: 'none', label: '无（资讯）' }, { value: 'normal', label: '普通' }, { value: 'strong', label: '强提示（课程/资料）' }], help: '课程/资料类须显式「强提示」' },
    { key: 'selection_strategy', label: '选题策略', type: 'select', required: false, value: 'heat', options: [{ value: 'heat', label: '按热度（默认）' }, { value: 'outline', label: '按文档章节顺序' }], help: '课程频道建议选「按文档章节顺序」' },
    { key: 'enable_ad', label: '投放广告', type: 'switch', required: false, value: 1, help: '开启则频道内容可插播广告' },
    { key: 'display_order', label: '展示排序', type: 'number', required: false, value: 0, help: '数值越小越靠前（小程序/首页 tab 顺序）' },
    { key: 'material_lookback_days', label: '素材回溯(天)', type: 'number', required: false, value: 30, help: '1-90；留空继承系统动态回溯' },
    { key: 'cover_url', label: '封面图 URL', type: 'text', required: false, value: '', help: '留空用类型默认封面' },
    { key: 'auto_generate_prompts', label: '自动生成提示词', type: 'switch', required: false, value: 1, help: '创建后自动调用 AI 生成开场白/结尾/约束/改写模板' },
  ],
}

let chatCase = 'success'
await page.route('**/admin/api/v1/assistant/plan', async (route) => {
  await new Promise((r) => setTimeout(r, 600))
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'success', data: planFixture }) })
})
await page.route('**/admin/api/v1/assistant/execute', async (route) => {
  await new Promise((r) => setTimeout(r, 500))
  await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'success', data: { channel_id: 999, name: 'AI 前沿资讯' } }) })
})
await page.route('**/admin/api/v1/ai/chat', async (route) => {
  if (chatCase === 'success') {
    await new Promise((r) => setTimeout(r, 300))
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'success', data: { success: true, reply: '这是知识库的测试回答。它应当出现在 AI 气泡里，并保持可读的行高与换行。' } }) })
  }
  if (chatCase === 'timeout') {
    await new Promise((r) => setTimeout(r, 300))
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'success', data: { success: false, timeout: true, message: '等待模型响应超时（>120 秒），可以重试或把问题问得更具体' } }) })
  }
  if (chatCase === 'error') {
    await new Promise((r) => setTimeout(r, 300))
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ code: 0, message: 'success', data: { success: false, timeout: false, message: 'API Key 未配置' } }) })
  }
  // stop：挂起，等浏览器 abort
  await new Promise((r) => setTimeout(r, 5000))
  return route.abort().catch(() => {})
})

await login()
await page.goto(BASE + '/ai-qa', { waitUntil: 'domcontentloaded' })
await waitPageReady()
await page.screenshot({ path: path.join(OUT, '01-after-dispatch-1440.png'), fullPage: true })

// 空态按钮（禁用）→ 填文本后的可用主按钮
const emptyBtn = await buttonsVisible()
const dispatchText = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
const dispatchPlaceholder = await dispatchText.evaluate((el) => {
  const cs = getComputedStyle(el)
  return { color: getComputedStyle(el, '::placeholder').color, bg: cs.backgroundColor, fontSize: cs.fontSize }
})
await dispatchText.fill('帮我新增一个 AI 咨询频道，定位科技前沿资讯')
await page.waitForTimeout(450)
const generateEnabled = await buttonInfo('生成草稿')
await page.screenshot({ path: path.join(OUT, '01b-after-dispatch-ready-1440.png'), fullPage: true })
await dispatchText.fill('')

// 自动调度：planning → 草稿 → 丢弃 → 创建成功
await dispatchText.fill('帮我新增一个 AI 咨询频道，定位科技前沿资讯')
await page.locator('.assistant button[aria-label="生成草稿"]:visible').click()
await page.waitForTimeout(180)
const planning = {
  typing: await page.locator('.as-typing:visible').innerText().catch(() => ''),
  generateLoading: await page.locator('.assistant button[aria-label="生成草稿"]:visible .is-loading').count().catch(() => 0),
  textareaDisabled: await dispatchText.isDisabled(),
}
await page.waitForSelector('.as-action-card', { timeout: 5000 })
await page.waitForTimeout(300)
const roleAssistant = await styleOf(page.locator('.as-msg-assistant .as-msg-role').first())
const roleUser = await styleOf(page.locator('.as-msg-user .as-msg-role').first())
const card = await page.locator('.as-action-card').evaluate((el) => {
  const r = el.getBoundingClientRect()
  const form = el.querySelector('.as-action-form')
  const footer = el.querySelector('.as-action-actions')
  return { w: Math.round(r.width), h: Math.round(r.height), x: Math.round(r.x), y: Math.round(r.y), right: Math.round(r.right), bottom: Math.round(r.bottom), formH: form ? Math.round(form.getBoundingClientRect().height) : null, formScrollH: form?.scrollHeight, footerY: footer ? Math.round(footer.getBoundingClientRect().y) : null, footerBottom: footer ? Math.round(footer.getBoundingClientRect().bottom) : null }
})
const actionButtons = {
  confirm: await buttonInfo('确认创建'),
  discard: await buttonInfo('丢弃'),
}
const actionDoneBefore = await styleOf(page.locator('.as-action-done').first()).catch(() => null)
const inputBarAfterCard = await page.locator('.el-tab-pane:visible .as-input-bar').evaluate((el) => { const r = el.getBoundingClientRect(); return { y: Math.round(r.y), h: Math.round(r.height), bottom: Math.round(r.bottom) } })
await page.screenshot({ path: path.join(OUT, '05-after-action-1440.png'), fullPage: true })

await page.locator('.assistant button[aria-label="丢弃"]:visible').click()
await page.waitForTimeout(300)
const afterDiscard = {
  cardCount: await page.locator('.as-action-card').count(),
  userMsgs: await page.locator('.as-msg-user').count(),
}

await dispatchText.fill('帮我新增一个 AI 咨询频道，定位科技前沿资讯')
await page.locator('.assistant button[aria-label="生成草稿"]:visible').click()
await page.waitForSelector('.as-action-card', { timeout: 5000 })
await page.waitForTimeout(250)

// 空白名称 trim 后确认禁用（P2 加固复测）
const nameInput = page.locator('.as-action-form .el-form-item').filter({ hasText: '频道名称' }).locator('input').first()
await nameInput.fill('   ')
await page.waitForTimeout(250)
const blankName = { value: await nameInput.inputValue(), confirmDisabled: await page.locator('.assistant button[aria-label="确认创建"]:visible').isDisabled() }
await nameInput.fill('AI 前沿资讯')
await page.waitForTimeout(250)

// 六套主题稳定态截图与关键控件配色（showcase 暗色、commerce 电商红为重点）
const THEMES = ['macaron', 'enterprise', 'creative', 'showcase', 'commerce', 'portfolio']
const themes = {}
for (const theme of THEMES) {
  await page.evaluate((id) => document.documentElement.setAttribute('data-theme', id), theme)
  await page.waitForTimeout(400)
  const roleAI = await styleOf(page.locator('.as-msg-assistant .as-msg-role').first())
  const roleUserTheme = await styleOf(page.locator('.as-msg-user .as-msg-role').first())
  const confirmTheme = await buttonInfo('确认创建')
  const discardTheme = await buttonInfo('丢弃')
  const generateTheme = await buttonInfo('生成草稿')
  themes[theme] = {
    rootBg: await page.evaluate(() => getComputedStyle(document.body).backgroundColor),
    roleAI: { fg: roleAI.fg, bg: roleAI.bg, contrast: ratio(roleAI.fg, roleAI.bg) },
    roleUser: { fg: roleUserTheme.fg, bg: roleUserTheme.bg, contrast: ratio(roleUserTheme.fg, roleUserTheme.bg) },
    confirm: { fg: confirmTheme.fg, bg: confirmTheme.bg, contrast: confirmTheme.contrast },
    discard: { fg: discardTheme.fg, bg: discardTheme.bg, contrast: discardTheme.contrast },
    generate: { fg: generateTheme.fg, bg: generateTheme.bg, contrast: generateTheme.contrast, disabled: generateTheme.disabled },
  }
  await page.screenshot({ path: path.join(OUT, `theme-${theme}-after-1440.png`), fullPage: true })
}
await page.evaluate(() => document.documentElement.setAttribute('data-theme', 'macaron'))
await page.waitForTimeout(350)

await page.locator('.assistant button[aria-label="确认创建"]:visible').click()
await page.waitForSelector('.el-result', { timeout: 5000 }).catch(() => {})
await page.waitForTimeout(400)
const success = {
  tag: await styleOf(page.locator('.as-action-card .el-tag--success').first()).catch(() => null),
  resultTitle: await page.locator('.el-result').innerText().catch(() => ''),
  goChannel: await buttonInfo('前往频道管理'),
}
await page.screenshot({ path: path.join(OUT, '06-after-action-success-1440.png'), fullPage: true })

// 问答：success / timeout / error / stop
await page.getByRole('tab', { name: '知识库问答' }).click()
await page.waitForTimeout(500)
const qaText = page.locator('.el-tab-pane:visible .as-input-bar textarea').first()
const qaPlaceholder = await qaText.evaluate((el) => {
  const cs = getComputedStyle(el)
  return { color: getComputedStyle(el, '::placeholder').color, bg: cs.backgroundColor, fontSize: cs.fontSize }
})
await qaText.fill('这篇内容讲了什么？')
await page.waitForTimeout(450)
const sendEnabled = await buttonInfo('发送')
await page.screenshot({ path: path.join(OUT, '02-after-qa-ready-1440.png'), fullPage: true })
await page.locator('.assistant button[aria-label="发送"]:visible').click()
await page.waitForFunction(() => { const pane = [...document.querySelectorAll('.el-tab-pane')].find((el) => el.offsetHeight > 0); return pane && pane.querySelectorAll('.as-msg').length >= 2 }, null, { timeout: 5000 })
await page.waitForTimeout(300)
const qaSuccess = {
  roleAssistant: await styleOf(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-role').first()),
  roleUser: await styleOf(page.locator('.el-tab-pane:visible .as-msg-user .as-msg-role').first()),
  userContent: await styleOf(page.locator('.el-tab-pane:visible .as-msg-user .as-msg-content').first()),
  assistantContent: await styleOf(page.locator('.el-tab-pane:visible .as-msg-assistant .as-msg-content').first()),
}
await page.screenshot({ path: path.join(OUT, '07-after-qa-messages-1440.png'), fullPage: true })

await page.locator('.el-tab-pane:visible .as-messages').evaluate((el) => { el.scrollTop = el.scrollHeight })
chatCase = 'timeout'
await qaText.fill('再问一次，看看超时提示')
await page.locator('.assistant button[aria-label="发送"]:visible').click()
await page.waitForSelector('.el-tab-pane:visible .as-msg-actions', { timeout: 5000 })
await page.waitForTimeout(300)
const timeout = {
  text: await page.locator('.el-tab-pane:visible .as-msg-content-failed').last().innerText(),
  retry: await buttonInfo('重试这一问'),
}
await page.screenshot({ path: path.join(OUT, '08-after-qa-timeout-1440.png'), fullPage: true })

chatCase = 'error'
await page.locator('.el-tab-pane:visible .as-messages').evaluate((el) => { el.scrollTop = el.scrollHeight })
await qaText.fill('再问一次，看看普通错误')
await page.locator('.assistant button[aria-label="发送"]:visible').click()
await page.waitForFunction(() => { const pane = [...document.querySelectorAll('.el-tab-pane')].find((el) => el.offsetHeight > 0); return pane && [...pane.querySelectorAll('.as-msg-content-failed')].some((el) => el.innerText.includes('API Key')) }, null, { timeout: 5000 })
await page.waitForTimeout(300)
const normalError = {
  text: await page.locator('.el-tab-pane:visible .as-msg-content-failed').last().innerText(),
  retryCount: await page.locator('.el-tab-pane:visible .as-msg-content-failed').last().locator('button[aria-label="重试这一问"]').count(),
}
await page.screenshot({ path: path.join(OUT, '09-after-qa-error-1440.png'), fullPage: true })

chatCase = 'stop'
await page.locator('.el-tab-pane:visible .as-messages').evaluate((el) => { el.scrollTop = el.scrollHeight })
await qaText.fill('这个问题会挂起，我要停止生成')
await page.locator('.assistant button[aria-label="发送"]:visible').click()
await page.waitForSelector('.assistant button[aria-label="停止生成"]:visible', { timeout: 3000 })
await page.waitForTimeout(200)
const stop = {
  button: await buttonInfo('停止生成'),
  sendDisabled: await page.locator('.assistant button[aria-label="发送"]:visible').isDisabled(),
}
await page.screenshot({ path: path.join(OUT, '10-after-qa-stop-1440.png'), fullPage: true })
await page.locator('.assistant button[aria-label="停止生成"]:visible').click()
await page.waitForFunction(() => { const pane = [...document.querySelectorAll('.el-tab-pane')].find((el) => el.offsetHeight > 0); return pane && [...pane.querySelectorAll('.as-msg-content')].some((el) => el.innerText.includes('已停止生成')) }, null, { timeout: 3000 })
await page.waitForTimeout(300)
const stopped = {
  text: await page.locator('.el-tab-pane:visible .as-msg-content').last().innerText(),
  stopCount: await page.locator('.assistant button[aria-label="停止生成"]:visible').count(),
  inputValue: await qaText.inputValue(),
}

// 自动刷新标签与轨道
const auto = {
  labelCount: await page.locator('.as-auto-refresh-label').count(),
  labelStyle: await styleOf(page.locator('.as-auto-refresh-label').first()).catch(() => null),
  switchText: await page.locator('.as-model-bar .el-switch').innerText(),
  switchAria: await page.locator('.as-model-bar .el-switch__input').getAttribute('aria-label').catch(() => null),
  core: await page.locator('.as-model-bar .el-switch__core').evaluate((el) => { const cs = getComputedStyle(el); return { bg: cs.backgroundColor, border: cs.borderColor, w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height) } }),
}

// 1024 动作页截图留档
await page.setViewportSize({ width: 1024, height: 768 })
await page.getByRole('tab', { name: '自动调度' }).click()
await page.waitForTimeout(300)
const goChannel1024 = await buttonInfo('前往频道管理')
const ctaInViewport1024 = await page.locator('.assistant button[aria-label="前往频道管理"]:visible').evaluate((el) => { const r = el.getBoundingClientRect(); return r.top >= 0 && r.bottom <= innerHeight && r.left >= 0 && r.right <= innerWidth })
const layout1024 = await page.evaluate(() => ({
  scrollWidth: document.documentElement.scrollWidth,
  innerWidth,
  barRight: Math.round(document.querySelector('.as-model-bar')?.getBoundingClientRect().right || 0),
}))
await page.screenshot({ path: path.join(OUT, '03-after-dispatch-1024.png'), fullPage: true })

const report = {
  emptyBtn, generateEnabled, planning, dispatchPlaceholder, blankName, themes, roleAssistant, roleUser, card, actionButtons, actionDoneBefore, inputBarAfterCard,
  afterDiscard, success, qaSuccess, qaPlaceholder, sendEnabled, timeout, normalError, stop, stopped, auto,
  goChannel1024, ctaInViewport1024, layout1024,
  consoleErrors,
}
fs.writeFileSync(path.join(OUT, 'states-after.json'), JSON.stringify(report, null, 2))
console.log(JSON.stringify(report, null, 2))
await browser.close()
