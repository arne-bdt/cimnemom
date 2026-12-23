import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  testDir: 'browser',
  outputDir: '../../test-results',
  fullyParallel: true,
  timeout: 30_000,
  use: { baseURL: 'http://localhost:4173/cimnemom/' },
  projects: ['Desktop Chrome', 'Desktop Firefox', 'Desktop Safari'].map((name) => ({ name, use: devices[name] })),
  webServer: { command: 'npm run book:preview', cwd: '../..', url: 'http://localhost:4173/cimnemom/' },
})
