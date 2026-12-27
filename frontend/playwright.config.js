/**
 * Browser tests of the interface. Three projects, two kinds of evidence:
 *
 *   desktop, mobile  the built pages (`dist/`, served by `vite preview`), with the backend answers
 *                    simulated in the browser (tests/e2e/support/backend.js). Fast, deterministic,
 *                    no infrastructure: they prove what each screen does with each answer, on the
 *                    files that ship and under the content security policy of production. The
 *                    design system reference is not part of the build and is opened on the
 *                    development server (tests/e2e/support/servers.js). Run by `npm run e2e`, which
 *                    builds first, so the pages under test are never a stale build.
 *   runtime          the built pages served by the real application, with the real identity
 *                    provider (Compose environment). They prove the delivery: static files,
 *                    headers, sign-in, session and sign-out. Run by `npm run e2e:runtime`, with
 *                    the environment already up; the address comes from NEXUS_BASE_URL.
 *
 * A simulated answer proves the screen, not the integration; the runtime project proves the
 * integration for the flows it covers. Neither replaces the other.
 */
import { defineConfig } from '@playwright/test';
import { BUILT_PAGES_URL, DEVELOPMENT_URL } from './tests/e2e/support/servers.js';

const RUNTIME_URL = process.env.NEXUS_BASE_URL ?? 'http://localhost:8080';

/** True when only the runtime project was asked for, so the two local servers are not started. */
const runtimeOnly = process.argv.includes('--project=runtime');

/** Settings shared by the two local servers. A server already running is reused outside the CI. */
const localServer = { reuseExistingServer: !process.env.CI, timeout: 60_000 };

export default defineConfig({
  testDir: 'tests/e2e',
  outputDir: 'test-results',
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  retries: 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    locale: 'pt-BR',
    timezoneId: 'America/Sao_Paulo',
    trace: 'off',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: 'desktop',
      testMatch: 'pages/**/*.spec.js',
      use: { baseURL: BUILT_PAGES_URL, viewport: { width: 1440, height: 900 } },
    },
    {
      name: 'mobile',
      testMatch: 'pages/**/*.spec.js',
      use: {
        baseURL: BUILT_PAGES_URL,
        viewport: { width: 390, height: 844 },
        hasTouch: true,
        isMobile: true,
      },
    },
    {
      name: 'runtime',
      testMatch: 'runtime/**/*.spec.js',
      // One worker: the scenarios share one identity provider account and its sessions.
      fullyParallel: false,
      use: { baseURL: RUNTIME_URL, viewport: { width: 1440, height: 900 } },
    },
  ],
  webServer: runtimeOnly
    ? undefined
    : [
        { command: 'npm run preview', url: BUILT_PAGES_URL, ...localServer },
        { command: 'npm run dev', url: `${DEVELOPMENT_URL}/styleguide`, ...localServer },
      ],
});
