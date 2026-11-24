import { defineConfig, devices } from '@playwright/test'

// 专项回归配置：只跑排期日历，跳过 globalSetup（导航门禁已在主配置/单独跑过）。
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
    baseURL: 'http://localhost:5190',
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
    command: 'node scripts/e2e-static-server.mjs',
    url: 'http://localhost:5190',
    reuseExistingServer: false,
    timeout: 300000,
  },
})
