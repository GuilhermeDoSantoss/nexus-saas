/**
 * Captura as telas da demonstração (`docs/assets/screenshots/demo-*.webp`) na aplicação em execução.
 *
 *   docker compose up --detach --build --wait
 *   scripts/demo-data.sh
 *   (cd frontend && set -a && . ../.env && set +a && npm run images:demo)
 *
 * Por que não são as respostas simuladas da página de entrada: a galeria afirma que o sistema faz o
 * que a imagem mostra. Aqui o backend, o banco e o provedor de identidade são os reais, e as pessoas
 * entram pelo login de verdade. Só os dados são fictícios, criados pela própria API
 * (scripts/demo-data.sh).
 *
 * O script só lê: abre páginas e fotografa. Nenhuma tela com segredo entra na lista; o link de um
 * convite, por exemplo, carrega o token e nunca é capturado. Para refazer as imagens com os mesmos
 * textos, comece de um volume vazio: o que alguém mudar à mão aparece na captura.
 *
 * NEXUS_BASE_URL muda o endereço da aplicação; sem ela, http://localhost:8080.
 */
import { mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { signIn } from '../e2e/support/sign-in.js';
import { toWebp } from './webp.js';

const DESTINATION = fileURLToPath(new URL('../../../docs/assets/screenshots/', import.meta.url));
const BASE_URL = process.env.NEXUS_BASE_URL ?? 'http://localhost:8080';

/** Capturas com o dobro dos pontos. As do computador são gravadas com 1920 de largura. */
const SCALE = 2;
const DESKTOP = { width: 1440, height: 900 };
const DESKTOP_RATIO = 1920 / (DESKTOP.width * SCALE);
const PHONE = { width: 390, height: 844 };

/** As pessoas da demonstração que aparecem como quem está usando a tela. */
const HELENA = { username: 'helena.prado' };
const MARCOS = { username: 'marcos.tavares' };
const RAFAEL = { username: 'rafael.lima' };

const AURORA = 'aurora-digital';
const HORIZONTE = 'horizonte-tecnologia';

/**
 * As telas, na ordem de quem conhece o produto. `project` abre a página do projeto com esse nome;
 * `from` põe esse elemento no alto da captura, para mostrar o que fica abaixo da dobra.
 */
const SHOTS = [
  { file: 'dashboard', person: HELENA, organization: AURORA, path: '/overview' },
  { file: 'dashboard-member', person: RAFAEL, organization: AURORA, path: '/overview' },
  { file: 'projects', person: HELENA, organization: AURORA, path: '/projects' },
  { file: 'projects-free-limit', person: MARCOS, organization: HORIZONTE, path: '/projects' },
  {
    file: 'board',
    person: HELENA,
    organization: AURORA,
    project: 'Portal do cliente',
    from: 'Tarefas',
  },
  { file: 'members', person: HELENA, organization: AURORA, path: '/members' },
  { file: 'plan', person: HELENA, organization: AURORA, path: '/plan' },
  { file: 'audit', person: HELENA, organization: AURORA, path: '/audit' },
  { file: 'dashboard-phone', person: HELENA, organization: AURORA, path: '/overview', phone: true },
  { file: 'projects-phone', person: HELENA, organization: AURORA, path: '/projects', phone: true },
  {
    file: 'board-phone',
    person: HELENA,
    organization: AURORA,
    project: 'Portal do cliente',
    from: 'Tarefas',
    phone: true,
  },
  { file: 'plan-phone', person: HELENA, organization: AURORA, path: '/plan', phone: true },
];

/**
 * Uma página conectada como a pessoa pedida. Cada uma tem o próprio contexto, com os próprios
 * cookies, como em dois navegadores.
 *
 * @param {import('@playwright/test').Browser} browser
 * @param {{ username: string }} person
 * @param {boolean} phone
 * @returns {Promise<import('@playwright/test').Page>}
 */
async function pageOf(browser, person, phone) {
  const context = await browser.newContext({
    baseURL: BASE_URL,
    viewport: phone ? PHONE : DESKTOP,
    deviceScaleFactor: SCALE,
    isMobile: phone,
    hasTouch: phone,
    locale: 'pt-BR',
    timezoneId: 'America/Sao_Paulo',
    reducedMotion: 'reduce',
  });
  const page = await context.newPage();
  await signIn(page, person);
  return page;
}

/**
 * O identificador de uma organização da pessoa, lido da API com a sessão dela.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} slug
 * @returns {Promise<string>}
 */
async function organizationId(page, slug) {
  const { items } = await (await page.request.get('/app/api/v1/organizations')).json();
  const organization = items.find((candidate) => candidate.slug === slug);
  if (!organization) {
    throw new Error(`organization ${slug} not found: run scripts/demo-data.sh first`);
  }
  return organization.id;
}

/**
 * Leva a página até a tela e a fotografa, com as fontes prontas e nenhuma leitura em andamento.
 *
 * @param {import('@playwright/test').Page} page
 * @param {(typeof SHOTS)[number]} shot
 * @returns {Promise<Buffer>}
 */
async function capture(page, { organization, path = '/projects', project, from }) {
  await page.goto(`${path}?organization=${await organizationId(page, organization)}`);
  if (project) {
    await page.getByRole('link', { name: project }).click();
    await page.getByRole('heading', { level: 1, name: project }).waitFor();
  }
  await page.waitForLoadState('networkidle');
  await page.evaluate(() => document.fonts.ready);
  if (from) {
    // O cabeçalho da página fica preso no alto: o título precisa parar logo abaixo dele.
    await page.getByRole('heading', { level: 2, name: from, exact: true }).evaluate((heading) => {
      const header = document.querySelector('header').getBoundingClientRect().height;
      const top = heading.getBoundingClientRect().top + window.scrollY - header - 24;
      window.scrollTo({ top, behavior: 'instant' });
    });
  }
  return page.screenshot({ animations: 'disabled' });
}

// O formato e os textos dos campos de data vêm do navegador, e não do contexto da página. O Chromium
// sem janela que o Playwright usa por padrão não traz os textos em português e escreveria
// "dd/mm/yyyy"; o completo, da mesma versão, escreve "dd/mm/aaaa".
const browser = await chromium.launch({
  channel: 'chromium',
  env: { ...process.env, LANGUAGE: 'pt_BR' },
});
try {
  const pages = new Map();
  const blank = await browser.newPage();
  await mkdir(DESTINATION, { recursive: true });
  for (const { file, person, phone = false, ...shot } of SHOTS) {
    const key = `${person.username} ${phone}`;
    if (!pages.has(key)) {
      pages.set(key, await pageOf(browser, person, phone));
    }
    const png = await capture(pages.get(key), shot);
    const { bytes, width, height } = await toWebp(blank, png, phone ? 1 : DESKTOP_RATIO);
    await writeFile(`${DESTINATION}demo-${file}.webp`, bytes);
    console.log(`demo-${file}.webp ${width}x${height} ${Math.round(bytes.length / 1024)} KB`);
  }
} finally {
  await browser.close();
}
