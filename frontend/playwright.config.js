/**
 * Testes de navegador da interface. Três projetos, dois tipos de evidência:
 *
 *   desktop, mobile  as páginas construídas (`dist/`, servidas pelo `vite preview`), com as
 *                    respostas do backend simuladas no navegador (tests/e2e/support/backend.js).
 *                    Rápidos, determinísticos, sem infraestrutura: provam o que cada tela faz com
 *                    cada resposta, nos arquivos que são entregues e sob a política de conteúdo de
 *                    produção. A referência do design system não faz parte do build e é aberta no
 *                    servidor de desenvolvimento (tests/e2e/support/servers.js). Rodados por `npm
 *                    run e2e`, que constrói antes, e assim as páginas em teste nunca são um build
 *                    velho.
 *   runtime          a aplicação real e o provedor de identidade real (ambiente do Compose). Provam
 *                    o que uma resposta simulada não pode: a entrega das páginas construídas
 *                    (arquivos estáticos, cabeçalhos, login, sessão, logout) e o contrato de que o
 *                    cliente HTTP depende (token de CSRF, versões, cursores, uma sessão que
 *                    termina). O cliente é exercitado módulo a módulo a partir do servidor de
 *                    desenvolvimento, cujo proxy encaminha a API para a aplicação. Rodados por `npm
 *                    run e2e:runtime`, com o ambiente já no ar; o endereço vem de NEXUS_BASE_URL.
 *
 * Uma resposta simulada prova a tela, e não a integração; o projeto de runtime prova a integração
 * nos fluxos que cobre. Nenhum substitui o outro.
 */
import { defineConfig } from '@playwright/test';
import { BUILT_PAGES_URL, DEVELOPMENT_URL } from './tests/e2e/support/servers.js';

const RUNTIME_URL = process.env.NEXUS_BASE_URL ?? 'http://localhost:8080';

/**
 * Verdadeiro quando só o projeto de runtime foi pedido: a pré-visualização do build não é
 * necessária.
 */
const runtimeOnly = process.argv.includes('--project=runtime');

/**
 * As configurações comuns dos dois servidores locais. Fora do CI, um servidor que já está no ar é
 * reaproveitado.
 */
const localServer = { reuseExistingServer: !process.env.CI, timeout: 60_000 };

export default defineConfig({
  testDir: 'tests/e2e',
  outputDir: 'test-results',
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  retries: 0,
  // Os cenários de runtime compartilham uma conta no provedor de identidade e mudam a mesma
  // organização, então rodam um de cada vez, inclusive entre arquivos.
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
          // O proxy do servidor de desenvolvimento aponta para a aplicação em teste.
          env: { NEXUS_BACKEND_URL: RUNTIME_URL },
          ...localServer,
        },
      ]
    : [
        { command: 'npm run preview', url: BUILT_PAGES_URL, ...localServer },
        { command: 'npm run dev', url: `${DEVELOPMENT_URL}/styleguide`, ...localServer },
      ],
});
