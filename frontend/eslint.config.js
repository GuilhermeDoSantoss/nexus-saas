/**
 * Regras de ESLint da interface. Além do conjunto recomendado, quatro regras do projeto são
 * impostas aqui, porque quem revisa não pode ser a única coisa entre um descuido e a produção
 * (ADR-010, "Invariantes e impacto de mudança"):
 *
 *   1. nenhum texto HTML vira DOM (`innerHTML` e parentes): um dado é escrito como texto;
 *   2. nenhum token nem dado de negócio fica no armazenamento do navegador;
 *   3. `fetch` só é chamado em src/shared/api, e assim toda requisição leva o token de CSRF e toda
 *      falha vira um ApiError;
 *   4. os imports apontam para um lado só: uma funcionalidade usa `shared`, nunca outra
 *      funcionalidade; `shared` nunca usa uma funcionalidade; e a camada de API de `shared` nunca
 *      usa um componente, para continuar livre de DOM.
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
 * A direção dos imports (docs/architecture/WEB_FRONTEND.md, seção 2).
 *
 * A regra olha o caminho como foi escrito, então depende do layout que protege: uma funcionalidade
 * é uma pasta logo abaixo de src/features, e chega ao código compartilhado por `../../shared/`. A
 * partir de uma pasta assim, qualquer outro caminho que suba para fora dela (`../`) ou comece na
 * raiz (`/`) cai em outra funcionalidade ou fora da árvore de fontes. Os pacotes não são afetados.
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
    // O único lugar que pode chamar fetch; é também a camada que precisa continuar livre de DOM.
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
