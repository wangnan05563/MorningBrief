/**
 * 公网入口 URL 拼接（低优先级第 17 条）。
 *
 * `public_url + path_prefix` 在 `public_url` 没有尾斜杠时会拼出 `https://hostadmin/api`
 * 这类坏地址；统一走 URL 解析，保留 base 已有路径并归一化两侧斜杠。
 * 非法 base 返回空串，由调用方拦住打开动作。
 */
export function joinPublicUrl(base, suffix = '') {
  const baseText = String(base || '').trim()
  if (!baseText) return ''
  let url
  try {
    url = new URL(baseText)
  } catch {
    return ''
  }
  const suffixText = String(suffix || '').trim()
  if (suffixText) {
    const basePath = url.pathname.replace(/\/+$/, '')
    url.pathname = `${basePath}/${suffixText.replace(/^\/+/, '')}`
  }
  return url.toString()
}
