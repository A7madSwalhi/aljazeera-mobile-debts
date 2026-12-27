import { defineConfig } from '@playwright/test'

const baseURL = process.env.BASE_URL
// Never a default: the tests add customers and debts, and must not find a real shop by chance
if (!baseURL)
  throw new Error('BASE_URL is missing. It is the address of a throwaway copy of the app')

const chromium = { browserName: 'chromium', locale: 'ar', timezoneId: 'Asia/Amman' } as const

const SCREENS = /screens\.spec\.ts$/

export default defineConfig({
  testDir: './e2e',
  // In a folder that Git and Prettier already leave out
  outputDir: './reports/e2e',
  reporter: 'list',
  // The home page adds up the whole shop, so another test at the same time would change its numbers
  workers: 1,
  // A second try would hide a bug that shows only sometimes
  retries: 0,
  forbidOnly: Boolean(process.env.CI),
  timeout: 60_000,
  expect: { timeout: 10_000 },
  use: { ...chromium, baseURL, actionTimeout: 10_000, trace: 'retain-on-failure' },
  projects: [
    // As narrow as the narrowest phone, because the page of the first setup opens only here
    {
      name: 'setup',
      testMatch: /first-setup\.ts$/,
      use: { viewport: { width: 360, height: 800 } },
    },
    {
      name: 'desktop',
      testMatch: /\.spec\.ts$/,
      testIgnore: SCREENS,
      dependencies: ['setup'],
      use: { viewport: { width: 1280, height: 800 } },
    },
    {
      name: 'mobile',
      testMatch: /\.spec\.ts$/,
      testIgnore: SCREENS,
      dependencies: ['setup'],
      use: {
        viewport: { width: 360, height: 800 },
        deviceScaleFactor: 2,
        isMobile: true,
        hasTouch: true,
      },
    },
    // Once: it goes through all the sizes by itself
    { name: 'screens', testMatch: SCREENS, dependencies: ['setup'] },
  ],
})
