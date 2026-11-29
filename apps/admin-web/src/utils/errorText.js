/**
 * 用户可见错误的统一口径（低优先级第 15 条）。
 *
 * 页面 catch 里直接印 `e.message` 会把 Axios 的传输层英文原文
 * （`Request failed with status code 500` / `Network Error` / `timeout of ...`）
 * 甩给值班，看起来像业务逻辑坏了。这里统一按三档取值：
 *   1. 后端信封里的中文 `message`（响应体 > 拦截器 payload）优先；
 *   2. 传输层噪声换成调用方给的场景化中文兜底；
 *   3. 其他真实异常文案原样保留，避免吞掉可诊断信息。
 */
const TRANSPORT_NOISE =
  /^(Request failed with status code \d+|Network Error|Failed to fetch|Load failed|timeout of \d+ms exceeded|timeout)$/i

export function errorText(error, fallback = '操作失败') {
  const body = error?.response?.data
  const candidates = [
    error?.payload?.message,
    body?.message,
    body?.detail,
    error?.data?.message,
  ]
  for (const candidate of candidates) {
    if (typeof candidate === 'string' && candidate.trim()) return candidate.trim()
  }

  const raw = String(error?.message || '').trim()
  if (!raw || TRANSPORT_NOISE.test(raw)) return fallback
  return raw
}
