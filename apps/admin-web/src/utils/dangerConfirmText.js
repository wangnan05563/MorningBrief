/**
 * 破坏性确认正文的纯渲染逻辑（无 Vue / Element Plus 依赖，便于单测）。
 */

const escapeHtml = (v) =>
  String(v).replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;',
  }[c]))
export { escapeHtml }

// scope/lines 支持字符串或数组：数组每项渲染成一行，调用方不必再拼 <br/>
const toLines = (v) => {
  if (Array.isArray(v)) return v.filter((x) => x !== undefined && x !== null && x !== '')
  if (v === undefined || v === null || v === '') return []
  return String(v).split('\n')
}

// 链接是结构化数据，不是 HTML 字符串：调用方传 HTML 只会被转义成可见源码。
// 仅允许 http/https，挡住 javascript: 等伪协议。
export function safeLinkHref(value) {
  try {
    const url = new URL(String(value || ''), 'https://placeholder.invalid/')
    return url.protocol === 'http:' || url.protocol === 'https:' ? url.href : null
  } catch {
    return null
  }
}

function renderLinks(links) {
  return (Array.isArray(links) ? links : [])
    .map((item) => {
      const href = safeLinkHref(item?.url)
      if (!href) return ''
      const label = escapeHtml(item?.label || '')
      const text = escapeHtml(item?.text || href)
      return `<div>${label}<a href="${escapeHtml(href)}" target="_blank" rel="noopener noreferrer">${text}</a></div>`
    })
    .join('')
}

/** 拼出规范的确认正文：标题行 + 影响范围 + 额外明细 + 安全链接 + 不可逆声明 */
export function buildDangerText({
  action,
  target,
  scope,
  irreversible,
  lines = [],
  links = [],
}) {
  const head = `<div style="font-weight:600;margin-bottom:8px">${escapeHtml(action)}：${escapeHtml(target)}</div>`
  const scopeLines = toLines(scope)
  const rows = [
    ...scopeLines.map(
      (l, i) =>
        `<div>${i === 0 ? '影响范围：' : '&nbsp;&nbsp;'}${escapeHtml(l)}</div>`,
    ),
    ...toLines(lines).map((l) => `<div>${escapeHtml(l)}</div>`),
    renderLinks(links),
    `<div style="margin-top:8px;color:var(--el-color-danger)">${escapeHtml(
      irreversible || '此操作不可恢复，且没有回收站/撤销入口。',
    )}</div>`,
  ].join('')
  return `${head}${rows}`
}
