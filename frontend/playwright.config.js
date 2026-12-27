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
 *   runtime          the real application and the real identity provider (Compose environment).
 *                    They prove what a simulated answer cannot: the delivery of the built pages
 *                    (static files, headers, sign-in, session, sign-out) and the contract the
 *                    HTTP client relies on (CSRF token, versions, cursors, a session that ends).
 *                    The client is exercised module by module from the development server, whose
 *                    proxy forwards the API to the application. Run by `npm run e2e:runtime`,
 *                    with the environment already up; the address comes from NEXUS_BASE_URL.
 *
 * A simulated answer proves the screen, not the integration; the runtime project proves the
 * integration for the flows it covers. Neither replaces the other.
 */
import { defineConfig } from '@playwright/test';
import { BUILT_PAGES_URL, DEVELOPMENT_URL } from './tests/e2e/support/servers.js';

const RUNTIME_URL = process.env.NEXUS_BASE_URL ?? 'http://localhost:8080';

/** True when only the runtime project was asked for: the preview of the build is not needed. */
const runtimeOnly = process.argv.includes('--project=runtime');

/** Settings shared by the two local servers. A server already running is reused outside the CI. */
const localServer = { reuseExistingServer: !process.env.CI, timeout: 60_000 };

export default defineConfig({
  testDir: 'tests/e2e',
  outputDir: 'test-results',
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  retries: 0,
  // The runtime scenarios share one account at the identity provider and change the same
  // organization, so they run one at a time, files included.
  workers: runtimeOnly ? 1 : undefined,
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
      fullyParallel: false,
      use: { baseURL: RUNTIME_URL, viewport: { width: 1440, height: 900 } },
    },
  ],
  webServer: runtimeOnly
    ? [
        {
          command: 'npm run dev',
          url: `${DEVELOPMENT_URL}/styleguide`,
          // The proxy of the development server points at the application under test.
          env: { NEXUS_BACKEND_URL: RUNTIME_URL },
          ...localServer,
        },
      ]
    : [
        { command: 'npm run preview', url: BUILT_PAGES_URL, ...localServer },
        { command: 'npm run dev', url: `${DEVELOPMENT_URL}/styleguide`, ...localServer },
      ],
});
