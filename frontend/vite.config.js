/**
 * Build and development configuration of the Nexus interface.
 *
 * Multi-page application (ADR-010): each screen is a real HTML document listed in `PAGES`. There
 * is no client-side router and no fallback to index.html, so an unknown address is a 404 instead
 * of the entry page with the wrong content.
 *
 * The output (`dist/`) is what the backend serves on the same origin as the API, under a content
 * security policy that allows only resources of the application itself
 * (docs/architecture/WEB_FRONTEND.md). Three settings below exist because of that policy:
 *
 *   assetsInlineLimit 0     no asset is embedded as a `data:` URI; every file is a request to
 *                           this origin, which `font-src 'self'` and `script-src 'self'` allow;
 *   modulePreload.polyfill  off: the polyfill is injected as an inline script, which the policy
 *                           blocks. Every supported browser preloads modules natively;
 *   no inline script        Vite only emits external `<script type="module">` for these pages.
 */
import { resolve } from 'node:path';
import { defineConfig } from 'vite';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from './content-security-policy.js';

const root = import.meta.dirname;

/**
 * Pages of the production build. The backend lists the same documents in two catalogs: the pages
 * that have an address (the StaticPage enum) and the ones it sends in the place of a refusal,
 * which have none (ErrorPage). A page missing there is not served, and a page missing here fails
 * the backend's startup check.
 */
const PAGES = {
  index: resolve(root, 'index.html'),
  home: resolve(root, 'home.html'),
  organizations: resolve(root, 'organizations.html'),
  'new-organization': resolve(root, 'new-organization.html'),
  overview: resolve(root, 'overview.html'),
  projects: resolve(root, 'projects.html'),
  project: resolve(root, 'project.html'),
  members: resolve(root, 'members.html'),
  plan: resolve(root, 'plan.html'),
  audit: resolve(root, 'audit.html'),
  settings: resolve(root, 'settings.html'),
  invitation: resolve(root, 'invitation.html'),
  'not-found': resolve(root, 'not-found.html'),
  'sign-in-failed': resolve(root, 'sign-in-failed.html'),
  unavailable: resolve(root, 'unavailable.html'),
};

/**
 * Where the development server forwards the backend routes, so the browser sees one origin and
 * the session and CSRF cookies behave as in production. One difference remains: a sign-in started
 * here comes back to the backend's own address, the only return address registered at the identity
 * provider, and not to this server.
 */
const BACKEND_URL = process.env.NEXUS_BACKEND_URL ?? 'http://localhost:8080';

/** Backend surfaces reached through the development proxy: the browser API and the two login routes. */
const BACKEND_ROUTES = ['/app', '/oauth2/authorization', '/login/oauth2/code'];

/**
 * Headers of the pages in development and in the local preview: the policy the backend applies in
 * production, so a violation is seen while the page is being written.
 */
const PAGE_HEADERS = {
  'Content-Security-Policy': DOCUMENT_CONTENT_SECURITY_POLICY,
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
};

export default defineConfig({
  appType: 'mpa',
  build: {
    target: 'es2022',
    assetsInlineLimit: 0,
    modulePreload: { polyfill: false },
    // The design system reference (styleguide.html) is deliberately not an input: it is a
    // development tool and must not exist in the artifact.
    rollupOptions: { input: PAGES },
  },
  server: {
    port: 5173,
    strictPort: true,
    headers: PAGE_HEADERS,
    proxy: Object.fromEntries(BACKEND_ROUTES.map((route) => [route, { target: BACKEND_URL }])),
  },
  preview: { port: 4173, strictPort: true, headers: PAGE_HEADERS },
  test: {
    environment: 'jsdom',
    include: ['tests/unit/**/*.test.js'],
    restoreMocks: true,
    unstubGlobals: true,
  },
});
