/**
 * E2E 静态服务的纯工具（低优先级第 22 条）。
 *
 * 从启动脚本里拆出来，既让路径越界/方法白名单/构建输入可以被 node:test 直接验证，
 * 也避免为了单测一跑就真的监听端口。
 */
import path from 'node:path'

// 影响 `npm run build`（含 build 前置 lint）产物的输入；锁文件变化也必须重建，
// 否则 CI 里新装的依赖版本可能跑在旧 dist 上。
export const BUILD_INPUTS = [
  'src',
  'public',
  'index.html',
  'vite.config.js',
  'package.json',
  'package-lock.json',
  'eslint.config.js',
]

export function safeStaticPath(pathname, distDir) {
  let decoded
  try {
    decoded = decodeURIComponent(pathname)
  } catch {
    return null
  }
  let rel = decoded
  if (rel === '/news') rel = '/'
  else if (rel.startsWith('/news/')) rel = rel.slice('/news'.length)
  const full = path.resolve(distDir, `.${rel}`)
  const relative = path.relative(distDir, full)
  // 精确判断：`..` 本身或 `../` 前缀才算越界；dist 内名为 `..foo` 的合法文件不能被误杀。
  if (relative === '..' || relative.startsWith(`..${path.sep}`) || path.isAbsolute(relative)) {
    return null
  }
  return full
}

export function isStaticMethodAllowed(method) {
  return method === 'GET' || method === 'HEAD'
}
