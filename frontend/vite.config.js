/**
 * Configuração de build e de desenvolvimento da interface do Nexus.
 *
 * Aplicação de várias páginas (ADR-010): cada tela é um documento HTML de verdade, listado em
 * `PAGES`. Não há roteador no navegador nem retorno ao index.html, então um endereço desconhecido é
 * um 404, e não a página de entrada com o conteúdo errado.
 *
 * O resultado (`dist/`) é o que o backend serve na mesma origem da API, sob uma política de
 * segurança de conteúdo que só permite recursos da própria aplicação
 * (docs/architecture/WEB_FRONTEND.md). Três ajustes abaixo existem por causa dela:
 *
 *   assetsInlineLimit 0     nenhum recurso é embutido como endereço `data:`; todo arquivo é uma
 *                           requisição a esta origem, que `font-src 'self'` e `script-src 'self'`
 *                           permitem;
 *   modulePreload.polyfill  desligado: ele é injetado como script na própria página, que a política
 *                           bloqueia. Todo navegador atendido pré-carrega módulos sozinho;
 *   nenhum script na página o Vite só escreve `<script type="module">` externo nestas páginas.
 */
import { resolve } from 'node:path';
import { defineConfig } from 'vite';
import {
  CHECKOUT_CONTENT_SECURITY_POLICY,
  DOCUMENT_CONTENT_SECURITY_POLICY,
} from './content-security-policy.js';

const root = import.meta.dirname;

/**
 * Páginas do build de produção. O backend lista os mesmos documentos em dois catálogos: as páginas
 * que têm endereço (o enum StaticPage) e as que ele envia no lugar de uma recusa, que não têm
 * (ErrorPage). Uma página que falta lá não é servida, e uma que falta aqui impede o backend de
 * subir.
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
  checkout: resolve(root, 'checkout.html'),
  audit: resolve(root, 'audit.html'),
  settings: resolve(root, 'settings.html'),
  invitation: resolve(root, 'invitation.html'),
  'not-found': resolve(root, 'not-found.html'),
  'sign-in-failed': resolve(root, 'sign-in-failed.html'),
  unavailable: resolve(root, 'unavailable.html'),
};

/**
 * Para onde o servidor de desenvolvimento encaminha as rotas do backend, para o navegador ver uma
 * origem só e os cookies de sessão e de CSRF se comportarem como em produção. Resta uma diferença:
 * um login iniciado aqui volta para o endereço do próprio backend, o único endereço de retorno
 * registrado no provedor de identidade, e não para este servidor.
 */
const BACKEND_URL = process.env.NEXUS_BACKEND_URL ?? 'http://localhost:8080';

/**
 * O que o proxy de desenvolvimento alcança do backend: a API do navegador e as duas rotas de login.
 */
const BACKEND_ROUTES = ['/app', '/oauth2/authorization', '/login/oauth2/code'];

/** Cabeçalhos de toda página em desenvolvimento e na prévia local: os que o backend envia. */
const PAGE_HEADERS = {
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
};

/**
 * A política de conteúdo de cada página, como o backend a envia, para uma violação aparecer
 * enquanto a página é escrita.
 *
 * Fica fora de PAGE_HEADERS porque depende do endereço: aqueles cabeçalhos são escritos por último
 * e iguais em toda resposta, e apagariam a política própria da página de contratação.
 */
const contentSecurityPolicy = {
  name: 'nexus-content-security-policy',
  configureServer: sendThePolicyOfEachPage,
  configurePreviewServer: sendThePolicyOfEachPage,
};

/** @param {{ middlewares: import('vite').Connect.Server }} server */
function sendThePolicyOfEachPage({ middlewares }) {
  middlewares.use((request, response, next) => {
    const isCheckout = /^\/checkout(\.html)?(\?|$)/.test(request.url ?? '');
    response.setHeader(
      'Content-Security-Policy',
      isCheckout ? CHECKOUT_CONTENT_SECURITY_POLICY : DOCUMENT_CONTENT_SECURITY_POLICY,
    );
    next();
  });
}

export default defineConfig({
  appType: 'mpa',
  plugins: [contentSecurityPolicy],
  build: {
    target: 'es2022',
    assetsInlineLimit: 0,
    modulePreload: { polyfill: false },
    // O guia do design system (styleguide.html) fica de fora de propósito: é uma ferramenta de
    // desenvolvimento e não pode existir no artefato.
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
