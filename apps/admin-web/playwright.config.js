import { defineConfig, devices } from '@playwright/test'
import { fileURLToPath } from 'node:url'
import { detectBrowserPlan } from './scripts/e2e-browser-plan.mjs'

/**
 * Playwright 配置
 *
 * 设计要点：
 * - webServer 拉起生产构建产物的静态服务（scripts/e2e-static-server.mjs），
 *   不再依赖 Vite dev 冷启动与首次按需编译；CI 复用前序 build，本地按源码 mtime 自动补构建
 * - 仅启用 chromium 项目，运营后台为内部系统无需跨浏览器测试
 * - trace 仅在首次重试时采集，平衡调试体验与磁盘开销
 * - globalSetup 跑导航一致性门禁（T02636）：门禁原先只挂 vite build，
 *   dev 与提交前都不跑，改坏引导/菜单引用要等到下一次打包才暴露；
 *   `npx playwright test` 是本地与 CI 都会跑的命令，接这里才闭环
 * - 浏览器前置（T02595）：自带 chromium 缓存缺失/版本不匹配时，本机（非 CI）
 *   自动回退系统 Chrome/Edge，而不是让整轮 e2e 死在 "Executable doesn't exist"；
 *   判定与打印在 scripts/e2e-browser-plan.mjs，globalSetup 里同口径再跑一次（missing 直接中止）
 */
const browserPlan = detectBrowserPlan()

export default defineConfig({
  testDir: './tests',
  globalSetup: fileURLToPath(new URL('./tests/global-setup.mjs', import.meta.url)),
  // tests/unit/ 放 node:test 的纯函数用例（npm run test:unit），
  // 不能让 playwright 按 *.test.mjs 把它们当 e2e 收集——它没有浏览器夹具
  testIgnore: '**/unit/**',
  fullyParallel: true,
  // CI 环境下禁止 .only 防止误提交
  forbidOnly: !!process.env.CI,
  // 仅 CI 重试，本地失败立即可见以加快调试
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 1 : undefined,
  reporter: 'html',
  use: {
    // E2E 跑生产构建产物，端口与开发态 Vite 5181 隔离
    baseURL: 'http://localhost:5190',
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
    // 构建产物不再有 Vite 首次按需编译，保留较长导航超时用于后端/隧道抖动
    navigationTimeout: 60000,
  },
  // 单个测试超时：保留 60s，避免冷链后端/代理抖动
  timeout: 60000,
  projects: [
    // channel 来自浏览器前置：PW_CHANNEL 显式指定 > 自带 chromium > 系统 Chrome/Edge（仅本机）
    // CI 不自动回退，runner 上必须先 `npx playwright install chromium`（见 .github/workflows/ci.yml）
    {
      name: 'chromium',
      use: {
        ...devices['Desktop Chrome'],
        ...(browserPlan.channel ? { channel: browserPlan.channel } : {}),
      },
    },
  ],
  webServer: {
    // 生产构建产物静态服务，不再启动 Vite dev server：
    // 本机 Vite 冷启动会先加载 100s+、再爬取 SFC 依赖 200s；安装期 vite optimize
    // 预热后仍要 104s 启动，登录页在 60s 测试超时内仍未编译完。静态产物没有这段开销。
    // 脚本只在 dist 过期时执行 npm run build；CI 已在前序步骤构建，直接复用。
    command: 'node scripts/e2e-static-server.mjs',
    url: 'http://localhost:5190',
    // 强制每次走构建新鲜度检查；端口 5190 与开发态 Vite 隔离，不依赖复用外部服务
    reuseExistingServer: false,
    // 构建 + 启动上限；这是构建耗时，不是放宽页面断言
    timeout: 300000,
  },
})
