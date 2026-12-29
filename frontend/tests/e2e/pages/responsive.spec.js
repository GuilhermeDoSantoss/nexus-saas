/**
 * Layout at the widths the product commits to: 1440, 1366, 1024, 768, 390 and 360 px.
 *
 * For each page and width the test asserts what can be asserted mechanically (no horizontal
 * scrolling, nothing wider than the screen, targets large enough for a finger on touch widths) and
 * saves a full-page screenshot under test-results/screens. The screenshots are for a person: a
 * layout can pass every assertion here and still look wrong.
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

const WIDTHS = [1440, 1366, 1024, 768, 390, 360];

/** Touch targets are at least 44 px, on the widths where the interface is used by touch. */
const TOUCH_WIDTH_LIMIT = 768;
const MINIMUM_TARGET = 44;

/**
 * The hardest name the product accepts: 150 characters (the limit of the form) with no space nor
 * hyphen, so a browser has nowhere to break it. It has to wrap or be cut, never to widen the page.
 */
const LONG_NAME = { ...AURORA, name: 'Agroindustrial'.repeat(11).slice(0, 150) };

/** A token of the right form for the invitation link. */
const TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

/** The organizations every internal page of this file is drawn with. */
const withOrganizations = (page) => answerOrganizations(page, [LONG_NAME, VERTICE]);

/** The people of the members page, with a name and an address as long as the fields accept. */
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
 * Events with the longest name as who acted and as who was acted upon, and enough of them for a
 * second page.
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

/** A project with a name and a description as hard for a layout as the name of the organization. */
const LONG_PROJECT_NAME = 'Reestruturação-do-atendimento-ao-cliente-corporativo-e-governamental';

/**
 * The projects of the pages of projects: one long name, one long participant who also has a task,
 * one task with a long title, and the plan at its limit, which is when the usage card shows the
 * most text.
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

/** An organization with no slot left: the usage card with the most text it shows. */
const AT_THE_LIMIT = {
  summary: { ...summaryOf('OWNER'), projects: { active: 5, archived: 1 } },
  usage: { ...USAGE, activeProjects: 5, slotsLeft: 0 },
};

/** An organization just created: nothing in it yet but its creation. */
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

/** The overview with its numbers, the usage of the plan and the activity drawn. */
const overviewDrawn = (page) =>
  page
    .getByRole('main')
    .filter({ has: page.getByRole('region', { name: 'Andamento das tarefas' }) })
    .filter({ has: page.getByRole('meter') })
    .filter({ hasText: 'arquivou um projeto' });

/** The participants of a project, drawn. */
const participantsOf = (page) =>
  page.getByRole('list', { name: 'Participantes do projeto' }).getByRole('listitem').first();

/** A project with its participants and its tasks drawn, in every column of the board. */
const projectWithTasks = (page) =>
  page
    .getByRole('main')
    .filter({ has: participantsOf(page) })
    .filter({ hasText: 'Validar o contrato com o jurídico' })
    .filter({ hasText: 'Testar o protótipo antigo' })
    .filter({ hasNot: page.locator('.placeholder-glow') });

/**
 * The pages and where each is served. `origin` is given only for the design system reference,
 * which is not in the build; the others use the built pages of the project. `prepare` answers
 * what the page asks for besides the session. `drawn` is what a page that fills itself after its
 * heading shows when it is complete. The start page (`/home`) is not here: it shows nothing of
 * its own and forwards to one of the pages below.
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
    // The first access of whoever creates an organization.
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
    // Three numbers and no activity: what a leitor is answered.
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
    // The longest texts of the page: the two instants of a period, and the end of it again.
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
    // The note of a single item, with a name in it, above the events.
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
  // The viewport is set by each test; one project is enough to run them.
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
            // A scrollable table wrapper is allowed to hold content wider than the screen, and so
            // are the board of tasks and the row of sections, which scroll inside themselves. The
            // board and the row are not.
            .filter(
              (element) =>
                !element.closest(
                  '.table-responsive, .nx-board *, .nx-section-nav *, .visually-hidden, .modal, .offcanvas',
                ),
            )
            .map((element) => `${element.tagName.toLowerCase()}.${element.className}`);
          return { scrollWidth: root.scrollWidth, clientWidth: root.clientWidth, tooWide };
        });
        expect(layout.scrollWidth, 'horizontal scrolling').toBeLessThanOrEqual(layout.clientWidth);
        expect(layout.tooWide, 'elements wider than the screen').toEqual([]);

        if (touch) {
          const small = await page.evaluate((minimum) => {
            // Buttons and fields of every page, the links between the pages of an organization,
            // the options of a filter, the title that opens a task and the links of an event and
            // of a card, plus what a finger operates on the landing page: the questions and the
            // footer links, the only links to its sections on a phone.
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

        // The whole page in the viewport, and not `fullPage`: that option turns the emulation of
        // touch off, and the picture would show the smaller controls of a mouse.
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
