/**
 * ESLint rules of the interface. Besides the recommended set, four project rules are enforced
 * here because a reviewer cannot be the only thing standing between a slip and production
 * (ADR-010, "Invariantes e impacto de mudança"):
 *
 *   1. no HTML string ever becomes DOM (`innerHTML` and its relatives): data is written as text;
 *   2. no token or business data is kept in web storage;
 *   3. `fetch` is called in src/shared/api only, so every request carries the CSRF token and every
 *      failure becomes an ApiError;
 *   4. imports point one way: a feature uses `shared`, never another feature; `shared` never uses
 *      a feature; and the API layer of `shared` never uses a component, so it stays free of DOM.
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

/**
 * Direction of the imports (docs/architecture/WEB_FRONTEND.md, section 2).
 *
 * The rule looks at the specifier as written, so it relies on the layout it protects: a feature
 * is one folder directly under src/features, and reaches shared code through `../../shared/`.
 * From such a folder, any other path that climbs out of it (`../`) or starts at the root (`/`)
 * lands in another feature or outside the source tree. Packages are not affected.
 */
const A_FEATURE_IMPORTS_ONLY_ITSELF_AND_SHARED = {
  regex: '^(\\.\\./(?!\\.\\./shared/)|/)',
  message:
    'A feature imports from its own folder and from src/shared. Code two features need belongs in src/shared.',
};

const SHARED_NEVER_IMPORTS_A_FEATURE = {
  regex: '(^|/)features/',
  message: 'src/shared is used by every page and cannot depend on one of them.',
};

const THE_API_LAYER_NEVER_IMPORTS_A_COMPONENT = {
  regex: '(^|/)components/',
  message:
    'src/shared/api knows nothing about the page: it announces (ApiError, onSessionLost) and components react.',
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
    files: ['src/features/**/*.js'],
    rules: {
      'no-restricted-imports': ['error', { patterns: [A_FEATURE_IMPORTS_ONLY_ITSELF_AND_SHARED] }],
    },
  },
  {
    files: ['src/shared/**/*.js'],
    rules: {
      'no-restricted-imports': ['error', { patterns: [SHARED_NEVER_IMPORTS_A_FEATURE] }],
    },
  },
  {
    // The one place allowed to call fetch; it is also the layer that must stay free of DOM.
    files: ['src/shared/api/**/*.js'],
    rules: {
      'no-restricted-globals': ['error', ...NO_WEB_STORAGE],
      'no-restricted-imports': [
        'error',
        { patterns: [SHARED_NEVER_IMPORTS_A_FEATURE, THE_API_LAYER_NEVER_IMPORTS_A_COMPONENT] },
      ],
    },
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
