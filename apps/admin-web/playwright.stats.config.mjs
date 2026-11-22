import { defineConfig, devices } from '@playwright/test'

// 临时配置：只跑数据统计页相关回归，跳过 globalSetup（导航门禁单独跑）。
export default defineConfig({
  testDir: './tests',
  testMatch: [
    'stats-ux.spec.js',
    'stats.spec.js',
    'acc-ux-005.spec.js',
    'm5-claims-are-true.spec.js',
  ],
  fullyParallel: false,
  workers: 1,
  timeout: 120000,
  reporter: 'line',
  use: {
    baseURL: 'http://localhost:5181',
    navigationTimeout: 60000,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'], channel: 'chrome' },
    },
  ],
  webServer: {
    command: 'npm run dev',
    url: 'http://localhost:5181',
    reuseExistingServer: true,
    timeout: 180000,
  },
})
