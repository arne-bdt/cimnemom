import { defineConfig } from '@playwright/test'

/** The browser tests need the complete program: "npm run build" here, and then "mvn package". A component has its browser tests in its own folder. */
export default defineConfig({
  testDir: '../..',
  testMatch: ['core/ui/tests/*.spec.js', 'components/*/src/test/ui/*.spec.mjs'],
  testIgnore: '**/node_modules/**',
  outputDir: 'test-results',
  globalSetup: './tests/system.js',
  fullyParallel: true,
  // Each worker has two browsers, and all workers share two programs.
  workers: 3,
  forbidOnly: Boolean(process.env.CI),
  reporter: 'list',
  expect: { timeout: 10_000 },
  use: { launchOptions: { args: ['--no-proxy-server'] }, timezoneId: 'Europe/Stockholm', trace: 'retain-on-failure' },
})
