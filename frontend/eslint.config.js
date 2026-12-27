/**
 * ESLint rules of the interface. Besides the recommended set, three project rules are enforced
 * here because a reviewer cannot be the only thing standing between a slip and production
 * (ADR-010, "Invariantes e impacto de mudança"):
 *
 *   1. no HTML string ever becomes DOM (`innerHTML` and its relatives): data is written as text;
 *   2. no token or business data is kept in web storage;
 *   3. `fetch` is called in src/shared/api only, so every request carries the CSRF token and every
 *      failure becomes an ApiError.
 */
import js from '@eslint/js';
import globals from 'globals';

const NO_HTML_STRINGS = [
  {
    selector:
      "AssignmentExpression[left.type='MemberExpression'][left.property.name=/^(innerHTML|outerHTML)$/]",
    message: 'Build nodes with el() and write data as text; HTML strings are never parsed (XSS).',
  },
  {
    selector: 'CallExpression[callee.property.name=/^(insertAdjacentHTML|write|writeln)$/]',
    message: 'Build nodes with el() and write data as text; HTML strings are never parsed (XSS).',
  },
  {
    selector:
      "CallExpression[callee.property.name='setAttribute'][arguments.0.value=/^(on|style$)/i]",
    message: 'No inline handlers or inline styles: the content security policy blocks them.',
  },
];

const NO_WEB_STORAGE = ['localStorage', 'sessionStorage', 'indexedDB'].map((name) => ({
  name,
  message: 'Nothing is kept in web storage: the session lives in an HttpOnly cookie (ADR-010).',
}));

const ONLY_THE_SHARED_CLIENT_CALLS_FETCH = {
  name: 'fetch',
  message: 'Call the backend through src/shared/api (CSRF token, same origin, ApiError).',
};

export default [
  { ignores: ['dist/', 'node_modules/', 'test-results/', 'playwright-report/'] },
  js.configs.recommended,
  {
    files: ['src/**/*.js'],
    languageOptions: { ecmaVersion: 2024, sourceType: 'module', globals: globals.browser },
    rules: {
      eqeqeq: ['error', 'always'],
      'no-console': 'error',
      'no-eval': 'error',
      'no-implied-eval': 'error',
      'no-new-func': 'error',
      'no-script-url': 'error',
      'no-var': 'error',
      'prefer-const': 'error',
      'no-restricted-syntax': ['error', ...NO_HTML_STRINGS],
      'no-restricted-globals': ['error', ...NO_WEB_STORAGE, ONLY_THE_SHARED_CLIENT_CALLS_FETCH],
      'no-restricted-properties': [
        'error',
        ...NO_WEB_STORAGE.map(({ name, message }) => ({
          object: 'window',
          property: name,
          message,
        })),
        {
          object: 'window',
          property: 'fetch',
          message: ONLY_THE_SHARED_CLIENT_CALLS_FETCH.message,
        },
      ],
    },
  },
  {
    // The one place allowed to call fetch.
    files: ['src/shared/api/**/*.js'],
    rules: { 'no-restricted-globals': ['error', ...NO_WEB_STORAGE] },
  },
  {
    files: ['tests/**/*.js', '*.config.js'],
    languageOptions: {
      ecmaVersion: 2024,
      sourceType: 'module',
      globals: { ...globals.node, ...globals.browser },
    },
    rules: { 'no-restricted-syntax': ['error', ...NO_HTML_STRINGS] },
  },
];
