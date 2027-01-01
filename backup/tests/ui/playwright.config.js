import { defineConfig, devices } from '@playwright/test'

/** These tests need the complete system, for example from "docker compose up". Each browser makes its own dataset. */
export default defineConfig({
  testDir: 'browser',
  outputDir: '../../test-results',
  fullyParallel: true,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  use: { actionTimeout: 10_000, baseURL: process.env.CIMNEMOM ?? 'http://localhost:8080', timezoneId: 'Europe/Brussels' },
  projects: ['Desktop Chrome', 'Desktop Firefox', 'Desktop Safari'].map((name) => ({ name, use: devices[name] })),
})
