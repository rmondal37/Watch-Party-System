import { defineConfig } from '@playwright/test';

/**
 * Runs against the stack started by ../scripts/start-all.sh (start it with HOST_GRACE=10s to keep
 * the host-timeout test short). Uses the locally installed Google Chrome, so no browser download.
 */
export default defineConfig({
  testDir: './tests',
  timeout: 90_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: 'http://localhost:5173',
    channel: 'chrome',
    launchOptions: { args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] },
  },
});
