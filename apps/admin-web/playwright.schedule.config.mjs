import { defineConfig, devices } from '@playwright/test'

// 临时配置：只跑排期日历相关回归，跳过 globalSetup（导航门禁单独跑）。
export default defineConfig({
  testDir: './tests',
  testMatch: [
    'ad-schedule-ux.spec.js',
    'ad-schedule-conflict.spec.js',
    'ad-status-four-states.spec.js',
    'ads.spec.js',
    'm3-failure-visibility.spec.js',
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
