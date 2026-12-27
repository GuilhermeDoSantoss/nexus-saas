/**
 * Where the browser tests find each kind of page.
 *
 * The product pages are tested as they ship: `vite preview` serves the build output (`dist/`), the
 * same files the application image carries, so a defect that exists only in the bundle (the order
 * of the style sheets, a chunk that fails to load, a violation of the content security policy by
 * the build output) fails a test. The design system reference is a development tool that is left
 * out of the build on purpose, so it is tested where it lives, on the development server. Both
 * servers send the page headers of production (vite.config.js).
 */

/** The build output served by `vite preview`: the entry page and the start page. */
export const BUILT_PAGES_URL = 'http://localhost:4173';

/** The development server: the design system reference. */
export const DEVELOPMENT_URL = 'http://localhost:5173';
