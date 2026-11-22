import { defineConfig, devices } from '@playwright/test'

// 临时配置：只跑队列页回归，跳过 globalSetup（导航门禁已单独跑过并通过）。
// 交付前删除本文件。
export default defineConfig({
  testDir: './tests',
  testMatch: 'queue-ux.spec.js',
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
