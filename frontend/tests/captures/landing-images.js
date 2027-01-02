/**
 * Refaz as imagens da página de entrada (`src/features/entry/images/`) a partir da interface.
 *
 *   npm run images:landing
 *
 * A página pública mostra telas do produto, e uma captura envelhece calada: a interface muda e a
 * imagem continua dizendo o que era. Por isso elas nunca são editadas à mão nem tiradas à parte. Este
 * script abre as páginas de verdade, com as respostas do backend simuladas (as mesmas dos testes de
 * navegador) e uma organização de exemplo, e grava só os arquivos que a página usa.
 *
 * Os dados são fictícios e coerentes entre as telas: a mesma organização, as mesmas pessoas e os
 * mesmos projetos. O relógio é fixo, para os prazos e o que está atrasado não mudarem a cada execução.
 *
 * Cada imagem sai em WebP. As do computador têm duas larguras, para quem tem tela comum não baixar o
 * dobro dos pontos; a do telefone é uma captura feita em um telefone, e não um recorte da outra.
 */
import { mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { createServer } from 'vite';
import {
  AURORA,
  answerOrganizations,
  answerSession,
  signedIn,
  withCsrfCookie,
} from '../e2e/support/backend.js';
import { simulateOverview } from '../e2e/support/overview.js';
import { ANA, BRUNO, CARLA, DAVI, ELISA, simulatePeople } from '../e2e/support/people.js';
import { simulateWorkspace } from '../e2e/support/workspace.js';

const DESTINATION = fileURLToPath(new URL('../../src/features/entry/images/', import.meta.url));

/** Capturas com o dobro dos pontos da tela, que é o que uma tela de alta densidade mostra. */
const SCALE = 2;
const WEBP_QUALITY = 0.84;

const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.parse('2027-01-20T14:20:00Z');
const at = (days) => new Date(NOW + days * DAY).toISOString();

const ORGANIZATION = { ...AURORA, name: 'Aurora Digital', slug: 'aurora-digital' };
const PORTAL_ID = 'd1000000-0000-4000-8000-000000000021';

/** Os projetos da organização de exemplo, do mais novo ao mais antigo. */
const PROJECTS = [
  [
    'Portal do cliente',
    'Área em que cada cliente acompanha entregas, prazos e documentos do contrato.',
  ],
  [
    'Aplicativo de campo',
    'Registro de visitas técnicas pelo celular, com fotos e assinatura do responsável.',
  ],
  [
    'Migração do faturamento',
    'Saída das planilhas para o sistema financeiro, com conferência mês a mês.',
  ],
  ['Campanha de lançamento', 'Peças, calendário e canais do lançamento do primeiro trimestre.'],
].map(([name, description], index) => ({
  id: `d1000000-0000-4000-8000-0000000000${21 + index}`,
  name,
  description,
  status: 'ACTIVE',
  createdAt: at(-12 - index * 7),
  updatedAt: at(-index),
  version: 2,
}));

const TASKS = [
  ['Revisar os textos da página inicial', 'TODO', BRUNO, '2027-01-28'],
  ['Definir as permissões do cliente', 'TODO', ANA, '2027-02-02'],
  ['Planejar o treinamento da equipe', 'TODO', null, null],
  ['Montar o protótipo navegável', 'IN_PROGRESS', CARLA, '2027-01-22'],
  ['Integrar o envio de documentos', 'IN_PROGRESS', DAVI, '2027-01-25'],
  ['Validar o contrato com o jurídico', 'BLOCKED', DAVI, '2027-01-18'],
  ['Definir o escopo com o cliente', 'DONE', ANA, '2027-01-12'],
  ['Mapear o processo atual', 'DONE', BRUNO, '2027-01-08'],
  ['Ouvir os clientes atuais', 'DONE', CARLA, '2027-01-05'],
].map(([title, status, assignee, dueDate], index) => ({
  id: `e2000000-0000-4000-8000-0000000001${10 + index}`,
  title,
  description: null,
  status,
  assigneeId: assignee?.identityId ?? null,
  dueDate,
  createdBy: ANA.identityId,
  createdAt: at(-index - 1),
  updatedAt: at(-index / 2),
  version: 2,
}));

const MEMBERS = [
  [BRUNO, 'OWNER', -40],
  [ANA, 'ADMIN', -35],
  [CARLA, 'MANAGER', -30],
  [DAVI, 'MEMBER', -20],
  [ELISA, 'VIEWER', -10],
].map(([person, role, joined]) => ({
  ...person,
  role,
  status: 'ACTIVE',
  joinedAt: at(joined),
  revokedAt: null,
}));

/** O mesmo valor para cada projeto. */
const perProject = (value) => Object.fromEntries(PROJECTS.map(({ id }) => [id, value]));

const workspace = (page) =>
  simulateWorkspace(page, ORGANIZATION.id, {
    projects: PROJECTS,
    participants: perProject(
      [BRUNO, CARLA, DAVI].map(({ identityId }) => ({ identityId, assignedAt: at(-9) })),
    ),
    tasks: { ...perProject([]), [PORTAL_ID]: TASKS },
    history: perProject([]),
  });

/** Os números do painel: os quatro projetos acima e as tarefas de todos eles. */
const overview = (page) =>
  simulateOverview(page, ORGANIZATION, {
    summary: {
      scope: 'ORGANIZATION',
      projects: { active: PROJECTS.length, archived: 1 },
      tasks: { todo: 9, inProgress: 6, blocked: 2, done: 21, canceled: 1, overdue: 1 },
      activeMembers: MEMBERS.length,
    },
    usage: {
      plan: 'FREE',
      activeProjectLimit: 5,
      activeProjects: PROJECTS.length,
      slotsLeft: 5 - PROJECTS.length,
      overLimit: false,
      asOf: at(0),
    },
    audit: { items: [], nextCursor: null },
  });

const people = (page) =>
  simulatePeople(page, ORGANIZATION.id, { members: MEMBERS, invitations: [] });

const query = `organization=${ORGANIZATION.id}`;
const BOARD = `/project?${query}&project=${PORTAL_ID}&view=board`;

/**
 * O que é capturado: a página, a largura da janela e o pedaço dela, em pixels da tela. `from` diz a
 * partir de qual elemento o pedaço começa; sem ele, começa no alto da página.
 */
const SHOTS = [
  { file: 'dashboard', path: `/overview?${query}`, prepare: overview, width: 1280, height: 800 },
  {
    file: 'dashboard-phone',
    path: `/overview?${query}`,
    prepare: overview,
    width: 390,
    height: 620,
  },
  { file: 'phone', path: `/projects?${query}`, prepare: workspace, width: 390, height: 760 },
  {
    file: 'projects',
    path: `/projects?${query}`,
    prepare: workspace,
    width: 1180,
    height: 640,
    from: '.nx-page-header',
  },
  {
    file: 'projects-phone',
    path: `/projects?${query}`,
    prepare: workspace,
    width: 390,
    height: 450,
    from: 'h2:text("Projetos da organização")',
  },
  {
    file: 'tasks',
    path: BOARD,
    prepare: workspace,
    width: 1240,
    height: 700,
    from: 'h2:text("Tarefas")',
  },
  {
    file: 'tasks-phone',
    path: BOARD,
    prepare: workspace,
    width: 390,
    height: 450,
    from: 'h2:text("Tarefas")',
  },
  {
    file: 'members',
    path: `/members?${query}`,
    prepare: people,
    width: 1180,
    height: 640,
    from: '.nx-page-header',
  },
  {
    file: 'members-phone',
    path: `/members?${query}`,
    prepare: people,
    width: 390,
    height: 450,
    from: '.card:has(h2:text("Pessoas da organização"))',
  },
];

/** O espaço deixado em volta do elemento em que um pedaço começa. */
const MARGIN = 20;

/**
 * Abre a página e captura o pedaço pedido, como PNG.
 *
 * @param {import('@playwright/test').Browser} browser
 * @param {string} baseURL
 * @param {(typeof SHOTS)[number]} shot
 * @returns {Promise<Buffer>}
 */
async function capture(browser, baseURL, { path, prepare, width, height, from }) {
  const phone = width < 576;
  const context = await browser.newContext({
    baseURL,
    // Alta o bastante para o pedaço caber sem rolar: um cabeçalho preso apareceria no meio dele.
    viewport: { width, height: from ? 2400 : height },
    deviceScaleFactor: SCALE,
    isMobile: phone,
    hasTouch: phone,
    locale: 'pt-BR',
    timezoneId: 'America/Sao_Paulo',
    reducedMotion: 'reduce',
  });
  try {
    await withCsrfCookie(context, baseURL);
    const page = await context.newPage();
    await page.clock.setFixedTime(new Date(NOW));
    await answerSession(page, signedIn());
    await answerOrganizations(page, [ORGANIZATION]);
    await prepare(page);
    await page.goto(path);
    await page.waitForLoadState('networkidle');
    await page.evaluate(() => document.fonts.ready);
    if (!from) {
      return await page.screenshot();
    }
    const start = await page.locator(from).first().boundingBox();
    // No telefone o pedaço tem a largura da tela; no computador, a da folha, sem a coluna de seções.
    const left = phone ? 0 : start.x - MARGIN;
    return await page.screenshot({
      clip: { x: left, y: start.y - MARGIN, width: width - left, height },
    });
  } finally {
    await context.close();
  }
}

/**
 * Converte um PNG para WebP com o codificador do próprio navegador, na largura pedida: nenhuma
 * dependência de imagem entra no projeto por causa disto.
 *
 * @param {import('@playwright/test').Page} page uma página em branco
 * @param {Buffer} png
 * @param {number} ratio 1 mantém a largura; 0,5 fica com a metade
 * @returns {Promise<{ bytes: Buffer, width: number, height: number }>}
 */
async function toWebp(page, png, ratio) {
  const { data, width, height } = await page.evaluate(
    async ([base64, scale, quality]) => {
      const image = new Image();
      image.src = `data:image/png;base64,${base64}`;
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(image.naturalWidth * scale);
      canvas.height = Math.round(image.naturalHeight * scale);
      const drawing = canvas.getContext('2d');
      drawing.imageSmoothingQuality = 'high';
      drawing.drawImage(image, 0, 0, canvas.width, canvas.height);
      return {
        data: canvas.toDataURL('image/webp', quality).split(',')[1],
        width: canvas.width,
        height: canvas.height,
      };
    },
    [png.toString('base64'), ratio, WEBP_QUALITY],
  );
  return { bytes: Buffer.from(data, 'base64'), width, height };
}

const server = await createServer({
  root: fileURLToPath(new URL('../../', import.meta.url)),
  logLevel: 'error',
  server: { port: 0, strictPort: false },
});
await server.listen();
const browser = await chromium.launch();
try {
  const baseURL = server.resolvedUrls.local[0].replace(/\/$/, '');
  const blank = await browser.newPage();
  await mkdir(DESTINATION, { recursive: true });
  for (const shot of SHOTS) {
    const png = await capture(browser, baseURL, shot);
    const files =
      shot.width < 576
        ? [[shot.file, 1]]
        : [
            [shot.file, 1],
            [`${shot.file}-half`, 0.5],
          ];
    for (const [file, ratio] of files) {
      const { bytes, width, height } = await toWebp(blank, png, ratio);
      await writeFile(`${DESTINATION}${file}.webp`, bytes);
      console.log(`${file}.webp ${width}x${height} ${Math.round(bytes.length / 1024)} KB`);
    }
  }
} finally {
  await browser.close();
  await server.close();
}
