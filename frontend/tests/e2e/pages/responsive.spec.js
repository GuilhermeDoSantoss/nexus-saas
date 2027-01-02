/**
 * O desenho de cada página nas larguras que o produto se compromete a atender, de 1920 a 320 px.
 *
 * Para cada página e largura, o teste afirma o que pode ser afirmado por conta (nenhuma rolagem
 * horizontal, nada mais largo que a tela, alvos grandes o bastante para um dedo nas larguras de
 * toque) e grava uma captura da página inteira em test-results/screens. As capturas são para uma
 * pessoa: um desenho pode passar em tudo isto e ainda assim estar errado.
 */
import { expect, test } from '@playwright/test';
import { auditEvent, simulateAudit } from '../support/audit.js';
import {
  AURORA,
  VERTICE,
  answerOrganizations,
  answerSession,
  signedIn,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import {
  USAGE,
  emptySummaryOf,
  latestEvents,
  simulateOverview,
  summaryOf,
} from '../support/overview.js';
import { CARD_PUBLIC_KEY, simulateCardLibrary } from '../support/card-library.js';
import { asEntry, payment, simulateCheckout } from '../support/payments.js';
import { ANA, CARLA, invitations, members, simulatePeople } from '../support/people.js';
import { DEVELOPMENT_URL } from '../support/servers.js';
import { FREE_ABOVE_THE_LIMIT, PRO_IN_FORCE, simulatePlan } from '../support/plan.js';
import { simulateSettings } from '../support/settings.js';
import {
  ARCHIVE_ID,
  KICKOFF_ID,
  PORTAL_ID,
  collaborators,
  projects,
  simulateWorkspace,
  tasks,
} from '../support/workspace.js';

const WIDTHS = [1920, 1440, 1366, 1024, 768, 390, 360, 320];

/** Um alvo de toque tem pelo menos 44 px, nas larguras em que a interface é usada com o dedo. */
const TOUCH_WIDTH_LIMIT = 768;
const MINIMUM_TARGET = 44;

/**
 * O nome mais difícil que o produto aceita: 150 caracteres (o limite do formulário), sem espaço nem
 * hífen, para o navegador não ter onde o partir. Ele precisa quebrar ou ser cortado, e nunca
 * alargar a página.
 */
const LONG_NAME = { ...AURORA, name: 'Agroindustrial'.repeat(11).slice(0, 150) };

/** Um token com a forma certa para o link de convite. */
const TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

/** As organizações com que toda página interna deste arquivo é desenhada. */
const withOrganizations = (page) => answerOrganizations(page, [LONG_NAME, VERTICE]);

/** Um Pix pago depois do prazo: a situação com a explicação mais longa do histórico. */
const LATE_PAYMENT = payment({
  id: 'a1000000-0000-4000-8000-000000000009',
  status: 'EXPIRED',
  divergences: [
    {
      reason: 'LATE_PAYMENT',
      amountCents: 4990,
      currency: 'BRL',
      detectedAt: '2027-01-11T10:00:00Z',
      outcome: null,
      treatedAt: null,
    },
  ],
});

/**
 * As pessoas da página de membros, com um nome e um endereço tão longos quanto os campos aceitam.
 */
const LONG_PEOPLE = {
  members: members().map((member) =>
    member.identityId === ANA.identityId
      ? { ...member, displayName: 'Ana-Carolina-Albuquerque-de-Vasconcelos-Montenegro-Figueiredo' }
      : member,
  ),
  invitations: invitations().map((invitation, index) =>
    index === 0
      ? {
          ...invitation,
          email: 'gabriela.nunes.de.albuquerque.vasconcelos@cooperativa-agroindustrial.example.com',
        }
      : invitation,
  ),
};

/**
 * Eventos com o nome mais longo como quem agiu e como quem sofreu a ação, e em número suficiente
 * para uma segunda página.
 */
const LONG_EVENTS = Array.from({ length: 30 }, (_, index) => {
  const actor = {
    kind: 'IDENTITY',
    identityId: ANA.identityId,
    currentDisplayName: LONG_PEOPLE.members.find(({ identityId }) => identityId === ANA.identityId)
      .displayName,
  };
  return index % 2 === 0
    ? auditEvent(index, 'membership.role_changed', 'membership', ANA.identityId, actor, {
        previousRole: 'ADMIN',
        newRole: 'OWNER',
      })
    : auditEvent(
        index,
        'project.member_unassigned',
        'project_member',
        `${PORTAL_ID}:${ANA.identityId}`,
        actor,
      );
});

/** Um projeto com nome e descrição tão difíceis para o desenho quanto o nome da organização. */
const LONG_PROJECT_NAME = 'Reestruturação-do-atendimento-ao-cliente-corporativo-e-governamental';

/**
 * Os projetos das páginas de projetos: um nome longo, um participante de nome longo que também tem
 * uma tarefa, uma tarefa de título longo, e o plano no limite, que é quando o cartão de consumo
 * mostra mais texto.
 */
const LONG_WORKSPACE = {
  projects: projects().map((project) =>
    project.id === PORTAL_ID
      ? {
          ...project,
          name: LONG_PROJECT_NAME,
          description: `${LONG_PROJECT_NAME}-`.repeat(4),
        }
      : project,
  ),
  collaborators: collaborators().map((person) =>
    person.identityId === CARLA.identityId
      ? { ...person, displayName: 'Carla-Beatriz-Mendes-de-Albuquerque-Vasconcelos-Montenegro' }
      : person,
  ),
  otherActiveProjects: 3,
  tasks: {
    ...tasks(),
    [PORTAL_ID]: tasks()[PORTAL_ID].map((task) =>
      task.id === KICKOFF_ID ? { ...task, title: `${LONG_PROJECT_NAME}-integral` } : task,
    ),
  },
};

/** Uma organização sem nenhuma vaga: o cartão de consumo com o maior texto que ele mostra. */
const AT_THE_LIMIT = {
  summary: { ...summaryOf('OWNER'), projects: { active: 5, archived: 1 } },
  usage: { ...USAGE, activeProjects: 5, slotsLeft: 0 },
};

/** Uma organização recém-criada: nada nela além da própria criação. */
const JUST_CREATED = {
  summary: emptySummaryOf('OWNER'),
  usage: { ...USAGE, activeProjects: 0, slotsLeft: 5 },
  audit: {
    items: [
      { ...latestEvents()[0], action: 'organization.provisioned', resourceType: 'organization' },
    ],
    nextCursor: null,
  },
};

/** A visão geral com os números, o consumo do plano e a atividade desenhados. */
const overviewDrawn = (page) =>
  page
    .getByRole('main')
    .filter({ has: page.getByRole('region', { name: 'Andamento das tarefas' }) })
    .filter({ has: page.getByRole('meter') })
    .filter({ hasText: 'arquivou um projeto' });

/** Os participantes de um projeto, desenhados. */
const participantsOf = (page) =>
  page.getByRole('list', { name: 'Participantes do projeto' }).getByRole('listitem').first();

/** Um projeto com os participantes e as tarefas desenhados, em todas as colunas do quadro. */
const projectWithTasks = (page) =>
  page
    .getByRole('main')
    .filter({ has: participantsOf(page) })
    .filter({ hasText: 'Validar o contrato com o jurídico' })
    .filter({ hasText: 'Testar o protótipo antigo' })
    .filter({ hasNot: page.locator('.placeholder-glow') });

/**
 * As páginas e onde cada uma é servida. `origin` só é dado para o guia do design system, que não
 * está no build; as outras são as páginas construídas do projeto. `prepare` responde ao que a
 * página pede além da sessão. `drawn` é o que uma página que se preenche depois do título mostra
 * quando está completa. A página de início (`/home`) não está aqui: ela não mostra nada próprio e
 * encaminha para uma das páginas abaixo.
 */
const PAGES = [
  {
    name: 'entry',
    path: '/',
    session: signedOut,
    ready: 'Projetos e tarefas da sua empresa em um só lugar',
  },
  {
    name: 'organizations',
    path: '/organizations',
    session: signedIn,
    prepare: withOrganizations,
    ready: 'Suas organizações',
  },
  {
    name: 'organizations-empty',
    path: '/organizations',
    session: signedIn,
    prepare: (page) => answerOrganizations(page, []),
    ready: 'Suas organizações',
  },
  {
    name: 'new-organization',
    path: '/new-organization',
    session: signedIn,
    prepare: withOrganizations,
    ready: 'Nova organização',
  },
  {
    name: 'overview',
    path: `/overview?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateOverview(page, LONG_NAME, AT_THE_LIMIT);
    },
    ready: LONG_NAME.name,
    drawn: overviewDrawn,
  },
  {
    // O primeiro acesso de quem cria uma organização.
    name: 'overview-first-access',
    path: `/overview?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateOverview(page, LONG_NAME, JUST_CREATED);
    },
    ready: LONG_NAME.name,
    drawn: (page) =>
      page
        .getByRole('main')
        .filter({ hasText: 'Primeiros passos' })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    // Três números e nenhuma atividade: o que um leitor recebe.
    name: 'overview-reader',
    path: `/overview?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await answerOrganizations(page, [{ ...LONG_NAME, role: 'VIEWER' }, VERTICE]);
      await simulateOverview(page, { ...LONG_NAME, role: 'VIEWER' });
    },
    ready: LONG_NAME.name,
    drawn: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('region', { name: 'Andamento das tarefas' }) })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    name: 'overview-suspended',
    path: `/overview?organization=${VERTICE.id}`,
    session: signedIn,
    prepare: withOrganizations,
    ready: `${VERTICE.name} está suspensa`,
  },
  {
    name: 'members',
    path: `/members?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulatePeople(page, LONG_NAME.id, LONG_PEOPLE);
    },
    ready: 'Membros',
    drawn: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Membros ativos' }) })
        .filter({ has: page.getByRole('list', { name: 'Convites' }) }),
  },
  {
    name: 'members-reader',
    path: `/members?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await answerOrganizations(page, [{ ...LONG_NAME, role: 'MANAGER' }, VERTICE]);
      await simulatePeople(page, LONG_NAME.id, { members: members('MANAGER') });
    },
    ready: 'Membros',
    drawn: (page) => page.getByRole('list', { name: 'Membros ativos' }),
  },
  {
    name: 'projects',
    path: `/projects?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateWorkspace(page, LONG_NAME.id, LONG_WORKSPACE);
    },
    ready: 'Projetos',
    drawn: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Projetos' }) })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    name: 'projects-empty',
    path: `/projects?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await answerOrganizations(page, [{ ...LONG_NAME, role: 'MEMBER' }, VERTICE]);
      await simulateWorkspace(page, LONG_NAME.id, { projects: [] });
    },
    ready: 'Projetos',
    drawn: (page) =>
      page
        .getByRole('main')
        .filter({ hasText: 'Você ainda não participa de nenhum projeto' })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    name: 'project-board',
    path: `/project?organization=${LONG_NAME.id}&project=${PORTAL_ID}&view=board`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateWorkspace(page, LONG_NAME.id, LONG_WORKSPACE);
    },
    ready: LONG_PROJECT_NAME,
    drawn: projectWithTasks,
  },
  {
    name: 'project-list',
    path: `/project?organization=${LONG_NAME.id}&project=${PORTAL_ID}&view=list`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateWorkspace(page, LONG_NAME.id, LONG_WORKSPACE);
    },
    ready: LONG_PROJECT_NAME,
    drawn: projectWithTasks,
  },
  {
    name: 'project-archived',
    path: `/project?organization=${LONG_NAME.id}&project=${ARCHIVE_ID}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateWorkspace(page, LONG_NAME.id, LONG_WORKSPACE);
    },
    ready: 'Migração do site antigo',
    drawn: participantsOf,
  },
  {
    // Os textos mais longos da página: os dois instantes de um período, e o fim dele outra vez.
    name: 'plan-pro',
    path: `/plan?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulatePlan(page, LONG_NAME.id, PRO_IN_FORCE);
    },
    ready: 'Plano e consumo',
    drawn: (page) => page.getByRole('region', { name: 'Consumo' }),
  },
  {
    name: 'plan-above-the-limit',
    path: `/plan?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulatePlan(page, LONG_NAME.id, FREE_ABOVE_THE_LIMIT);
    },
    ready: 'Plano e consumo',
    drawn: (page) => page.getByRole('region', { name: 'Consumo' }),
  },
  {
    // O histórico com um pagamento em aberto e outro que precisa de explicação.
    name: 'plan-payments',
    path: `/plan?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulatePlan(page, LONG_NAME.id, {
        payments: { items: [payment(), LATE_PAYMENT].map(asEntry), nextCursor: null },
      });
    },
    ready: 'Plano e consumo',
    drawn: (page) => page.getByRole('list', { name: 'Pagamentos da organização' }),
  },
  {
    // A compra com os campos do cartão abertos.
    name: 'checkout-card',
    path: `/checkout?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateCardLibrary(page);
      await simulateCheckout(page, LONG_NAME.id, {
        options: {
          environment: 'SANDBOX',
          methods: [
            { method: 'CREDIT_CARD', cardPublicKey: CARD_PUBLIC_KEY },
            { method: 'PIX', cardPublicKey: null },
          ],
        },
        payments: [LATE_PAYMENT],
      });
    },
    ready: 'Contratar o PRO',
    drawn: (page) => page.getByLabel('Nome impresso no cartão'),
  },
  {
    name: 'checkout-pix',
    path: `/checkout?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateCheckout(page, LONG_NAME.id, { payments: [payment()] });
    },
    ready: 'Contratar o PRO',
    drawn: (page) => page.getByRole('img', { name: /^QR Code/ }),
  },
  {
    name: 'audit',
    path: `/audit?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateAudit(page, LONG_NAME, { events: LONG_EVENTS, people: LONG_PEOPLE.members });
    },
    ready: 'Auditoria',
    drawn: (page) => page.getByRole('list', { name: 'Eventos da organização' }),
  },
  {
    // O aviso de um item só, com um nome dentro, acima dos eventos.
    name: 'audit-of-one-item',
    path: `/audit?organization=${LONG_NAME.id}&type=membership&item=${ANA.identityId}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateAudit(page, LONG_NAME, { events: LONG_EVENTS, people: LONG_PEOPLE.members });
    },
    ready: 'Auditoria',
    drawn: (page) => page.getByRole('list', { name: 'Eventos da organização' }),
  },
  {
    name: 'settings',
    path: `/settings?organization=${LONG_NAME.id}`,
    session: signedIn,
    prepare: async (page) => {
      await withOrganizations(page);
      await simulateSettings(page, LONG_NAME);
    },
    ready: 'Configurações',
    drawn: (page) => page.getByRole('button', { name: 'Alterar nome' }),
  },
  {
    name: 'invitation',
    path: `/invitation#token=${TOKEN}`,
    session: signedIn,
    prepare: withOrganizations,
    ready: 'Aceitar convite',
  },
  {
    name: 'invitation-visitor',
    path: `/invitation#token=${TOKEN}`,
    session: signedOut,
    ready: 'Você recebeu um convite para o Nexus',
  },
  {
    name: 'not-found',
    path: '/not-found',
    session: signedOut,
    ready: 'Página não encontrada',
  },
  {
    name: 'sign-in-failed',
    path: '/sign-in-failed',
    session: signedOut,
    ready: 'Não foi possível concluir a entrada',
  },
  {
    name: 'unavailable',
    path: '/unavailable',
    session: signedOut,
    ready: 'O Nexus não conseguiu atender agora',
  },
  {
    name: 'styleguide',
    path: '/styleguide',
    origin: DEVELOPMENT_URL,
    session: signedOut,
    ready: 'Design System',
  },
];

test.describe('responsive layout', () => {
  // A largura é definida por cada teste; um projeto basta para executá-los.
  test.skip(({ isMobile }) => isMobile, 'Widths are iterated inside the desktop project.');

  for (const { name, path, origin, session, prepare, ready, drawn } of PAGES) {
    for (const width of WIDTHS) {
      test(`${name} fits ${width} px`, async ({ browser, baseURL: projectURL }) => {
        const baseURL = origin ?? projectURL;
        const touch = width <= TOUCH_WIDTH_LIMIT;
        const context = await browser.newContext({
          baseURL,
          viewport: { width, height: touch ? 800 : 900 },
          hasTouch: touch,
          isMobile: touch,
          locale: 'pt-BR',
        });
        await withCsrfCookie(context, baseURL);
        const page = await context.newPage();
        await answerSession(page, session());
        await prepare?.(page);

        await page.goto(path);
        await expect(page.getByRole('heading', { level: 1 })).toHaveText(ready);
        if (drawn) {
          await expect(drawn(page)).toBeVisible();
        }
        await page.evaluate(() => document.fonts.ready);

        const layout = await page.evaluate(() => {
          const root = document.documentElement;
          const tooWide = [...document.querySelectorAll('body *')]
            .filter((element) => {
              const box = element.getBoundingClientRect();
              return box.width > 0 && (box.right > root.clientWidth + 1 || box.left < -1);
            })
            // O contorno rolável de uma tabela pode ter conteúdo mais largo que a tela, e também o
            // quadro de tarefas e a fileira de seções, que rolam por dentro. O quadro e a fileira
            // em si não podem.
            .filter(
              (element) =>
                !element.closest(
                  '.table-responsive, .nx-board *, .nx-section-nav *, .visually-hidden, .modal, .offcanvas',
                ),
            )
            .map((element) => `${element.tagName.toLowerCase()}.${element.className}`);
          const sheet = document.querySelector('.nx-app > main');
          return {
            scrollWidth: root.scrollWidth,
            clientWidth: root.clientWidth,
            tooWide,
            // Quanto da janela fica abaixo da folha clara de uma página interna.
            uncovered: sheet ? root.clientHeight - sheet.getBoundingClientRect().bottom : 0,
          };
        });
        expect(layout.scrollWidth, 'horizontal scrolling').toBeLessThanOrEqual(layout.clientWidth);
        expect(layout.tooWide, 'elements wider than the screen').toEqual([]);
        expect(layout.uncovered, 'dark frame showing under a short page').toBeLessThan(1);

        if (touch) {
          const small = await page.evaluate((minimum) => {
            // Os botões e campos de toda página, os links entre as páginas de uma organização, as
            // opções de um filtro, o título que abre uma tarefa e os links de um evento e de um
            // cartão, mais o que um dedo usa na página pública: as perguntas e os links do rodapé,
            // os únicos para as seções em um telefone.
            const interactive =
              'a.btn, button.btn, .form-control, .form-select, summary, .nx-entry__footer-link, .nx-section-nav__link, .nx-segmented__option, .nx-task__title, .nx-event-links a, .nx-card-more a';
            return [...document.querySelectorAll(interactive)]
              .filter((element) => !element.closest('.modal, .offcanvas, .dropdown-menu'))
              .map((element) => ({ element, box: element.getBoundingClientRect() }))
              .filter(({ box }) => box.width > 0 && box.height < minimum - 0.5)
              .map(
                ({ element, box }) =>
                  `${element.textContent.trim().slice(0, 30)} (${Math.round(box.height)}px)`,
              );
          }, MINIMUM_TARGET);
          expect(small, 'touch targets under 44 px').toEqual([]);
        }

        // A página inteira na janela, e não `fullPage`: essa opção desliga a emulação do toque, e a
        // imagem mostraria os controles menores, de mouse.
        await page.setViewportSize({
          width,
          height: await page.evaluate(() => document.documentElement.scrollHeight),
        });
        await page.screenshot({ path: `test-results/screens/${name}-${width}.png` });
        await context.close();
      });
    }
  }
});
