import { chromium } from 'playwright'
import path from 'node:path'
import fs from 'node:fs'

const OUT = 'D:\\code\\otherProjects\\MorningBrief\\docs\\reviews\\assets\\20261121-ai-service'
const BASE = 'http://localhost:5181/news'
fs.mkdirSync(OUT, { recursive: true })

const browser = await chromium.launch({ channel: 'chrome', headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'zh-CN' })
const page = await context.newPage()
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
const composite = (fg, bg) => {
  const f = rgb(fg); const b = rgb(bg); const a = alpha(fg)
  const mix = (x, y) => Math.round(x * a + y * (1 - a))
  return `rgb(${mix(f[0], b[0])}, ${mix(f[1], b[1])}, ${mix(f[2], b[2])})`
}
async function colors(locator) {
  return locator.evaluate((node) => {
    const cs = getComputedStyle(node)
    let bg = cs.backgroundColor
    if (bg === 'rgba(0, 0, 0, 0)') {
      let p = node.parentElement
      while (p && getComputedStyle(p).backgroundColor === 'rgba(0, 0, 0, 0)') p = p.parentElement
      bg = p ? getComputedStyle(p).backgroundColor : 'rgb(255,255,255)'
    }
    const r = node.getBoundingClientRect()
    return { fg: cs.color, bg, text: node.innerText.trim(), w: Math.round(r.width), h: Math.round(r.height), right: Math.round(r.right), bgImage: cs.backgroundImage }
  })
}
async function shot(name, fullPage = false) {
  await page.keyboard.press('Escape')
  await page.evaluate(() => { if (document.activeElement instanceof HTMLElement) document.activeElement.blur() })
  await page.mouse.move(24, 840)
  await page.waitForTimeout(450)
  await page.screenshot({ path: path.join(OUT, name), fullPage })
}
async function waitReady() {
  await page.waitForSelector('[data-guide="ai-config-page"]', { timeout: 30000 })
  await page.waitForFunction(() => !document.querySelector('#app-splash'), null, { timeout: 15000 })
  await page.waitForFunction(() => !document.querySelector('.el-loading-mask'), null, { timeout: 30000 })
  await page.waitForTimeout(500)
}
async function tab(name) {
  await page.locator('.config-tabs .el-tabs__item').filter({ hasText: name }).click()
  await page.waitForTimeout(600)
}
async function pageMetrics(label) {
  return page.evaluate((label) => {
    const main = document.querySelector('.ai-config')
    const card = document.querySelector('.el-tab-pane:not([style*="display: none"]) .el-card')
    const forms = [...document.querySelectorAll('.el-tab-pane:not([style*="display: none"]) .config-form')]
    const desc = document.querySelector('.el-tab-pane:not([style*="display: none"]) .el-form')
    return {
      label,
      url: location.pathname,
      viewport: innerWidth,
      docScrollWidth: document.documentElement.scrollWidth,
      mainWidth: Math.round(main.getBoundingClientRect().width),
      card: card ? { x: Math.round(card.getBoundingClientRect().x), w: Math.round(card.getBoundingClientRect().width), right: Math.round(card.getBoundingClientRect().right) } : null,
      forms: forms.map((f) => { const r = f.getBoundingClientRect(); return { x: Math.round(r.x), w: Math.round(r.width), right: Math.round(r.right), scrollWidth: f.scrollWidth } }),
      desc: desc ? { w: Math.round(desc.getBoundingClientRect().width), right: Math.round(desc.getBoundingClientRect().right) } : null,
    }
  }, label)
}
async function buttonMetrics() {
  const items = await page.locator('.ai-config button[aria-label]').evaluateAll((els) => els.map((el) => {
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
  return items.map((it) => ({ ...it, contrast: ratio(it.fg, it.bg) }))
}
async function presetRects() {
  return page.evaluate(() => {
    const link = [...document.querySelectorAll('.preset-section a')].find((a) => a.innerText.includes('获取 API Key'))
    const btn = [...document.querySelectorAll('.ai-config button[aria-label="恢复初始配置"]')].find((b) => b.getBoundingClientRect().width > 0)
    const lr = link?.getBoundingClientRect(); const br = btn?.getBoundingClientRect()
    return {
      link: lr ? { x: Math.round(lr.x), right: Math.round(lr.right), w: Math.round(lr.width) } : null,
      button: br ? { x: Math.round(br.x), right: Math.round(br.right), w: Math.round(br.width) } : null,
      gap: lr && br ? Math.round(br.x - lr.right) : null,
    }
  })
}
async function usageCardMetrics() {
  return page.locator('.usage-card').evaluateAll((els) => els.map((el) => {
    const value = el.querySelector('.usage-value'); const label = el.querySelector('.usage-label')
    const vcs = value ? getComputedStyle(value) : null
    const lcs = label ? getComputedStyle(label) : null
    const bgImage = getComputedStyle(el).backgroundImage
    return { text: el.innerText.replace(/\s+/g, ' ').trim(), value: value?.innerText, label: label?.innerText, fg: vcs?.color, labelFg: lcs?.color, bgImage, valueW: value ? Math.round(value.getBoundingClientRect().width) : null, valueRight: value ? Math.round(value.getBoundingClientRect().right) : null }
  }))
}
function gradientContrast(card) {
  const stops = (card.bgImage.match(/rgba?\([^)]+\)/g) || [])
  const fg = card.fg
  const label = card.labelFg
  return stops.map((bgStop) => ({
    bg: bgStop,
    valueContrast: ratio(fg, bgStop),
    labelContrast: ratio(composite(label, bgStop), bgStop),
  }))
}

await page.goto(BASE + '/login', { waitUntil: 'domcontentloaded' })
await page.getByPlaceholder('请输入用户名').fill('admin')
await page.getByPlaceholder('请输入密码').fill('admin123')
await page.getByRole('button', { name: '登录' }).click()
await page.waitForURL(/\/review$/, { timeout: 30000 })

await page.goto(BASE + '/ai-config', { waitUntil: 'domcontentloaded' })
await waitReady()
const llm = await pageMetrics('llm-1440')
const buttonsLlm = await buttonMetrics()
const tabs = await page.locator('.config-tabs .el-tabs__item').evaluateAll((els) => els.map((el) => ({ text: el.innerText.trim(), active: el.classList.contains('is-active'), w: Math.round(el.getBoundingClientRect().width), x: Math.round(el.getBoundingClientRect().x), right: Math.round(el.getBoundingClientRect().right) })))
const provenance = await page.locator('.config-provenance').innerText().catch(() => '')
const save = await colors(page.locator('.ai-config .top-bar button[aria-label="保存配置"]'))
const llmLabels = await page.locator('.el-tab-pane:not([style*="display: none"]) .el-form-item__label').allInnerTexts()
const presetRects1440 = await presetRects()
await shot('01-after-llm-1440.png', true)

await tab('TTS 语音合成')
const tts = await pageMetrics('tts-1440')
const ttsButtons = await buttonMetrics()
const provider = await page.locator('.preset-section .el-select').first().innerText().catch(() => '')
const ttsAlerts = await page.locator('.el-tab-pane:not([style*="display: none"]) .el-alert').evaluateAll((els) => els.map((el) => el.innerText.replace(/\s+/g, ' ').trim()))
const crossSelect = await page.locator('.el-form-item:has-text("音色组合") .el-select').evaluate((el) => { const r = el.getBoundingClientRect(); return { x: Math.round(r.x), w: Math.round(r.width), right: Math.round(r.right), scrollWidth: el.scrollWidth } }).catch(() => null)
const crossForm = await page.locator('.el-form-item:has-text("音色组合")').evaluate((el) => { const r = el.getBoundingClientRect(); return { x: Math.round(r.x), w: Math.round(r.width), right: Math.round(r.right) } }).catch(() => null)
const ttsLabels = await page.locator('.el-tab-pane:not([style*="display: none"]) .el-form-item__label').allInnerTexts()
await shot('02-after-tts-1440.png', true)

// 交叉音色警告：开启但不选第二个音色，确认文案不再出现模板占位符
const sw = page.locator('.el-form-item').filter({ hasText: '启用交叉音色' }).locator('.el-switch')
await sw.click()
await page.waitForTimeout(400)
const crossWarning = await page.locator('[data-guide="ai-cross-voice-warning"]').evaluate((el) => ({ title: el.querySelector('.el-alert__title')?.innerText, description: el.querySelector('.el-alert__description')?.innerText, text: el.innerText.replace(/\s+/g, ' ').trim() })).catch(() => null)
await shot('02-after-cross-voice-warning-1440.png')
await sw.click()
await page.waitForTimeout(300)

await tab('图片模型')
const image = await pageMetrics('image-1440')
const imageButtons = await buttonMetrics()
await shot('03-after-image-1440.png', true)

await tab('用量统计')
await page.waitForTimeout(500)
const usage = await pageMetrics('usage-1440')
const usageCards = await usageCardMetrics()
const usageTable = await page.locator('.el-tab-pane:not([style*="display: none"]) .el-table').evaluate((el) => {
  const wrap = el.querySelector('.el-scrollbar__wrap')
  const r = el.getBoundingClientRect()
  return { x: Math.round(r.x), w: Math.round(r.width), right: Math.round(r.right), inner: wrap?.scrollWidth, client: wrap?.clientWidth }
}).catch(() => null)
await shot('04-after-usage-1440.png', true)

await page.setViewportSize({ width: 1024, height: 768 })
await page.waitForTimeout(500)
await tab('LLM 大模型')
const llm1024 = await pageMetrics('llm-1024')
const presetRects1024 = await presetRects()
await shot('05-after-llm-1024.png', true)
await tab('TTS 语音合成')
const tts1024 = await pageMetrics('tts-1024')
const ttsButtons1024 = await buttonMetrics()
await shot('06-after-tts-1024.png', true)
await tab('用量统计')
await page.waitForTimeout(400)
const usage1024 = await pageMetrics('usage-1024')
const usageCards1024 = await usageCardMetrics()
const usageTable1024 = await page.locator('.el-tab-pane:not([style*="display: none"]) .el-table').evaluate((el) => {
  const wrap = el.querySelector('.el-scrollbar__wrap')
  const r = el.getBoundingClientRect()
  return { x: Math.round(r.x), w: Math.round(r.width), right: Math.round(r.right), inner: wrap?.scrollWidth, client: wrap?.clientWidth }
}).catch(() => null)
await shot('07-after-usage-1024.png', true)

const highlight = usageCards.find((c) => c.label === '今日费用')
const presetButtons = ttsButtons.filter((b) => ['标准', '沉稳新闻', '活泼播报', '柔和轻语'].includes(b.label) && b.w > 0)
const audit = {
  tabs, provenance, save: { ...save, contrast: ratio(save.fg, save.bg) }, buttonsLlm, llm, llmLabels,
  presetRects: { 1440: presetRects1440, 1024: presetRects1024 },
  tts: { metrics: tts, buttons: ttsButtons, provider, alerts: ttsAlerts, crossSelect, crossForm, labels: ttsLabels, presetButtons, crossWarning },
  image: { metrics: image, buttons: imageButtons },
  usage: { metrics: usage, cards: usageCards, highlightGradientContrast: highlight ? gradientContrast(highlight) : [], table: usageTable, tableWidths: await page.locator('.usage-card').count() },
  narrow: { llm: llm1024, tts: tts1024, buttons: ttsButtons1024, usage: usage1024, cards: usageCards1024, table: usageTable1024, highlightGradientContrast: usageCards1024.filter((c) => c.label === '今日费用').flatMap(gradientContrast) },
  consoleErrors,
}
fs.writeFileSync(path.join(OUT, 'audit-after.json'), JSON.stringify(audit, null, 2))
console.log(JSON.stringify({ save: audit.save, presetRects: audit.presetRects, tts: { presetButtons, crossWarning }, usage: { cards: usageCards, highlightContrast: audit.usage.highlightGradientContrast, table: usageTable, table1024: usageTable1024 }, narrowPreset: presetRects1024, consoleErrors }, null, 2))
await browser.close()
