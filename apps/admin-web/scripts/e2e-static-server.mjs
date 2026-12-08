/**
 * E2E 静态服务：用生产构建产物跑 Playwright，避免 Vite dev server 冷启动与首次编译。
 *
 * 背景（#54 / 2026-11-24）：本机 D 盘机械盘上 `vite` 冷启动先花 100-170s 加载，
 * 再对 index.html 全量爬取 SFC 找依赖又花约 200s；Playwright webServer 180s 超时
 * 必然踩线。安装期 `vite optimize` 预热后，启动仍需 104s，首个登录页在 60s 测试
 * 超时内仍未编译出来——预热只省依赖扫描，省不掉按需编译 SFC。E2E 断言的是页面
 * 行为，不需要 HMR/源码按需编译；改跑 `vite build` 产物既去掉冷启动，也更接近发布态。
 *
 * 实现要点：
 * - 复用仓库已有 `dist/`（CI 在 E2E 前已执行 npm run build），默认只在 dist 缺失或
 *   源码比 dist 新时重新构建，避免每次测试重复 2 分钟构建；
 * - `/news/...` 应用前缀由 router/appPath 固定使用，静态资源按 `/news/assets` 映射回
 *   dist，其余未知路径回落 index.html（SPA）；
 * - `/news/admin/api`、`/news/api`、`/news/channel-assets`、`/bgm` 等按既有 Vite
 *   代理口径转发到后端 8000，保证真实登录 Cookie 与频道图标预览可用；
 * - 端口默认 5190，与开发态 Vite 5181 隔离，开发服务器开着也能跑 E2E。
 */
import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'
import { spawn } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { BUILD_INPUTS, isStaticMethodAllowed, safeStaticPath } from './e2e-static-lib.mjs'

const APP_DIR = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const DIST_DIR = path.join(APP_DIR, 'dist')
const INDEX_FILE = path.join(DIST_DIR, 'index.html')
const PORT = Number(process.env.E2E_PORT || 5190)
const BACKEND = new URL(process.env.E2E_BACKEND_URL || 'http://127.0.0.1:8000')

/** 与 vite.config.js 的 server.proxy 保持同一组前缀；顺序要求长前缀在前 */
const PROXY_PREFIXES = [
  '/news/admin/api',
  '/news/channel-assets',
  '/news/openapi.json',
  '/news/bgm',
  '/news/docs',
  '/news/api',
  '/channel-assets',
  '/openapi.json',
  '/bgm',
  '/docs',
]

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.webp': 'image/webp',
  '.gif': 'image/gif',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.map': 'application/json; charset=utf-8',
}

function log(message) {
  console.log(`[e2e-server] ${message}`)
}

function newestMtime(target) {
  const stat = fs.statSync(target)
  if (!stat.isDirectory()) return stat.mtimeMs
  let newest = stat.mtimeMs
  for (const name of fs.readdirSync(target)) {
    newest = Math.max(newest, newestMtime(path.join(target, name)))
  }
  return newest
}

function runBuild() {
  return new Promise((resolve, reject) => {
    const child = spawn('npm run build', {
      cwd: APP_DIR,
      shell: true,
      stdio: 'inherit',
      // E2E 跑生产构建产物，但少量用例需要 message 统一出口的测试探针；
      // 只在 E2E 构建时打开 VITE_E2E_PROBE，正式 npm run build 仍会剔除。
      env: { ...process.env, VITE_E2E_PROBE: '1' },
    })
    child.on('exit', (code, signal) => {
      if (code === 0) resolve()
      else reject(new Error(`npm run build 失败，exit=${code} signal=${signal || '-'}`))
    })
    child.on('error', reject)
  })
}

async function buildIfStale() {
  if (process.env.E2E_SKIP_BUILD === '1') {
    log('E2E_SKIP_BUILD=1，跳过构建检查')
    return
  }
  if (!fs.existsSync(INDEX_FILE)) {
    log('dist 不存在，先执行 npm run build')
  } else {
    const distMtime = fs.statSync(INDEX_FILE).mtimeMs
    const sourceMtime = Math.max(...BUILD_INPUTS.map((p) => newestMtime(path.join(APP_DIR, p))))
    if (sourceMtime <= distMtime) {
      log('dist 已是最新，跳过构建')
      return
    }
    log('源码比 dist 新，先执行 npm run build')
  }
  await runBuild()
}

function sendFile(res, file, method) {
  let stat
  try {
    stat = fs.statSync(file)
  } catch {
    res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' })
    res.end('not found')
    return
  }
  const ext = path.extname(file).toLowerCase()
  res.writeHead(200, {
    'content-type': MIME[ext] || 'application/octet-stream',
    'content-length': stat.size,
    'cache-control': 'no-store',
  })
  if (method === 'HEAD') {
    res.end()
    return
  }
  const stream = fs.createReadStream(file)
  // stat 之后文件被删/无权限：流会异步 error。已发出的 200 头收不回来，只能断开连接，
  // 不能让未处理的 'error' 事件把整个测试服务带崩。
  stream.on('error', (error) => {
    console.error(`[e2e-server] 读取静态文件失败 ${file}: ${error.message}`)
    res.destroy(error)
  })
  stream.pipe(res)
}

function sendIndex(res, method) {
  sendFile(res, INDEX_FILE, method)
}

function proxyToBackend(req, res, pathname) {
  const targetPath = pathname.startsWith('/news/') ? pathname.slice('/news'.length) : pathname
  const upstream = http.request(
    {
      protocol: BACKEND.protocol,
      hostname: BACKEND.hostname,
      port: BACKEND.port,
      path: `${targetPath}${new URL(req.url, 'http://localhost').search}`,
      method: req.method,
      headers: {
        ...req.headers,
        host: `${BACKEND.hostname}:${BACKEND.port}`,
      },
    },
    (upstreamRes) => {
      res.writeHead(upstreamRes.statusCode || 502, upstreamRes.headers)
      res.flushHeaders?.()
      upstreamRes.pipe(res)
    },
  )
  upstream.on('error', (error) => {
    if (res.headersSent) {
      res.destroy(error)
      return
    }
    res.writeHead(502, { 'content-type': 'text/plain; charset=utf-8' })
    res.end('E2E 后端不可达，请确认 FastAPI 已在 8000 端口运行')
  })
  req.pipe(upstream)
}

function isProxyPath(pathname) {
  return PROXY_PREFIXES.some((prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`))
}

function handle(req, res) {
  const url = new URL(req.url || '/', 'http://localhost')
  const pathname = url.pathname

  if (isProxyPath(pathname)) {
    proxyToBackend(req, res, pathname)
    return
  }

  // 静态资源/SPA 回落只服务 GET/HEAD；POST 到页面路径不能拿到 index.html。
  if (!isStaticMethodAllowed(req.method)) {
    res.writeHead(405, { allow: 'GET, HEAD', 'content-type': 'text/plain; charset=utf-8' })
    res.end('method not allowed')
    return
  }

  const file = safeStaticPath(pathname, DIST_DIR)
  if (!file) {
    res.writeHead(400).end('bad path')
    return
  }

  try {
    if (fs.existsSync(file) && fs.statSync(file).isFile()) {
      sendFile(res, file, req.method)
      return
    }
  } catch {
    // 继续走 SPA 回落
  }

  // 资源请求丢了就 404，不能回落 index.html：否则浏览器拿到 HTML 当 JS，
  // 报错会伪装成业务崩溃；只有页面路由才允许 SPA 回落。
  const isAssetRequest = pathname.startsWith('/assets/') || pathname.startsWith('/news/assets/')
  const hasFileExt = /\.[a-z0-9]+$/i.test(pathname)
  if (isAssetRequest || hasFileExt) {
    res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' })
    res.end('not found')
    return
  }

  if (!fs.existsSync(INDEX_FILE)) {
    res.writeHead(500, { 'content-type': 'text/plain; charset=utf-8' })
    res.end('dist/index.html 不存在，请先 npm run build')
    return
  }
  sendIndex(res, req.method)
}

await buildIfStale()

const server = http.createServer(handle)
server.on('error', (error) => {
  console.error(`[e2e-server] 启动失败：${error.message}`)
  process.exit(1)
})
server.listen(PORT, '127.0.0.1', () => {
  log(`static preview http://127.0.0.1:${PORT} -> ${DIST_DIR}`)
  log(`backend proxy -> ${BACKEND.origin}`)
})

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => server.close(() => process.exit(0)))
}
