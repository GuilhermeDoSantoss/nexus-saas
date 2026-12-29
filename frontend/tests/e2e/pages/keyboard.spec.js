/**
 * The internal pages with the keyboard alone: the skip link comes first, every stop shows the
 * focus indicator, no control is left out of the walk, and a dialog that is still opening keeps
 * the keys away from the page behind it. The backend answers are simulated
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import {
  AURORA,
  INVITATION_TOKEN,
  LUME,
  VERTICE,
  answerSession,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { simulateAudit } from '../support/audit.js';
import { focusIndicator, rememberRestingStyles, stopsNeverFocused } from '../support/focus.js';
import { simulateOverview } from '../support/overview.js';
import { simulatePeople } from '../support/people.js';
import { simulatePlan } from '../support/plan.js';
import { simulateSettings } from '../support/settings.js';
import { PORTAL_ID, simulateWorkspace } from '../support/workspace.js';

const INVITATION = `/invitation#token=${INVITATION_TOKEN}`;
const PROJECT = `/project?organization=${AURORA.id}&project=${PORTAL_ID}`;

/** The session and the simulated projects of the pages of projects. */
async function withProjects(page) {
  await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
  return simulateWorkspace(page, AURORA.id);
}

/** The participants of the project, drawn with their names. */
const participants = (page) =>
  page.getByRole('list', { name: 'Participantes do projeto' }).getByRole('listitem');

/**
 * The page of the project with every part of it drawn, the filter of the tasks included: a
 * control created after the resting styles are recorded has no record.
 */
const projectDrawn = (page) =>
  page
    .getByRole('main')
    .filter({ has: participants(page).nth(2) })
    .filter({ hasText: 'Testar o protótipo antigo' })
    .filter({ has: page.locator('option', { hasText: 'Davi Rocha' }) })
    .filter({ hasNot: page.locator('.placeholder-glow') });

/** Presses of Tab in the walk of a page that does not say how many it needs. */
const DEFAULT_PRESSES = 20;

/**
 * The pages, how each is prepared, and what tells that it is ready. The walk presses Tab more
 * times than the page has stops (`presses`, for a page with more of them than the default), and
 * its last assertion proves it reached them all.
 */
const PAGES = [
  {
    name: 'organizations',
    path: '/organizations',
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByRole('list', { name: 'Suas organizações' }),
  },
  {
    name: 'new organization',
    path: '/new-organization',
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByLabel('Nome da organização'),
  },
  {
    name: 'organization',
    path: `/overview?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateOverview(page, AURORA);
    },
    // Every part drawn: a control created after the resting styles are recorded has no record.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('region', { name: 'Andamento das tarefas' }) })
        .filter({ has: page.getByRole('meter') })
        .filter({ hasText: 'arquivou um projeto' }),
  },
  {
    name: 'members',
    path: `/members?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulatePeople(page, AURORA.id);
    },
    // Both lists drawn: a control created after the resting styles are recorded has no record.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Membros ativos' }) })
        .filter({ has: page.getByRole('list', { name: 'Convites' }) }),
    // Two buttons per member and one per pending invitation, besides the header and the filter.
    presses: 45,
  },
  {
    name: 'projects',
    path: `/projects?organization=${AURORA.id}`,
    prepare: withProjects,
    // The list and the usage drawn: both arrive after the page.
    ready: (page) =>
      page
        .getByRole('main')
        .filter({ has: page.getByRole('list', { name: 'Projetos' }) })
        .filter({ has: page.getByRole('meter') }),
  },
  {
    name: 'plan',
    path: `/plan?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulatePlan(page, AURORA.id);
    },
    ready: (page) => page.getByRole('meter'),
  },
  {
    name: 'audit',
    path: `/audit?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateAudit(page, AURORA);
    },
    ready: (page) => page.getByRole('list', { name: 'Eventos da organização' }),
    // The filters, with the parts of two dates and their calendars, and up to two links per event.
    presses: 50,
  },
  {
    name: 'settings',
    path: `/settings?organization=${AURORA.id}`,
    prepare: async (page) => {
      await signedInWith(page, { organizations: [AURORA, LUME, VERTICE] });
      await simulateSettings(page, AURORA);
    },
    ready: (page) => page.getByRole('button', { name: 'Alterar nome' }),
  },
  {
    name: 'project with the board of tasks',
    path: `${PROJECT}&view=board`,
    prepare: withProjects,
    ready: projectDrawn,
    // Two buttons per task, each column and the board itself, besides the header, the filters and
    // the participants.
    presses: 50,
  },
  {
    name: 'project with the list of tasks',
    path: `${PROJECT}&view=list`,
    prepare: withProjects,
    ready: projectDrawn,
    presses: 50,
  },
  {
    name: 'invitation',
    path: INVITATION,
    prepare: (page) => signedInWith(page),
    ready: (page) => page.getByRole('button', { name: 'Aceitar convite' }),
  },
  {
    name: 'invitation of a visitor',
    path: INVITATION,
    prepare: (page) => answerSession(page, signedOut()),
    ready: (page) => page.getByRole('link', { name: 'Entrar em nova aba' }),
  },
  // The pages of a refusal: static, so ready as soon as they are open.
  ...[
    ['not found', '/not-found', 'Ir para o início'],
    ['sign-in failed', '/sign-in-failed', 'Entrar novamente'],
    // Without a skip link on purpose: its fragment would replace the one of the address the person
    // was opening, which may be an invitation.
    ['unavailable', '/unavailable', 'Ir para o início', false],
  ].map(([name, path, wayOut, skipLink]) => ({
    name,
    path,
    prepare: async () => {},
    ready: (page) => page.getByRole('link', { name: wayOut }),
    skipLink,
  })),
];

test.describe('internal pages with the keyboard', () => {
  test.skip(({ isMobile }) => isMobile, 'Keyboard navigation is exercised in the desktop project.');

  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  for (const entry of PAGES) {
    const { name, path, prepare, ready, presses = DEFAULT_PRESSES, skipLink = true } = entry;

    test(`${name}: every keyboard stop shows a focus indicator`, async ({ page }) => {
      await prepare(page);
      await page.goto(path);
      await expect(ready(page)).toBeVisible();
      await rememberRestingStyles(page);
      const withoutIndicator = [];

      // More presses than the page has stops.
      for (let press = 0; press < presses; press += 1) {
        await page.keyboard.press('Tab');
        const focused = await focusIndicator(page);
        if (focused && !focused.visible) {
          withoutIndicator.push(focused.name);
        }
      }

      expect(withoutIndicator).toEqual([]);
      expect(await stopsNeverFocused(page)).toEqual([]);
    });

    if (!skipLink) {
      continue;
    }

    test(`${name}: the skip link is the first stop and leads to the content`, async ({ page }) => {
      await prepare(page);
      await page.goto(path);
      await expect(ready(page)).toBeVisible();

      await page.keyboard.press('Tab');
      const skip = page.getByRole('link', { name: 'Ir para o conteúdo' });
      await expect(skip).toBeFocused();
      await expect(skip).toBeInViewport();

      await page.keyboard.press('Enter');
      await expect(page.locator('main')).toBeFocused();
      if (path === INVITATION) {
        // The fragment of this address is the invitation: following the skip link as a link
        // would replace it by `#main`, and a reload would then find no invitation.
        await expect(page).toHaveURL(INVITATION);
        await page.reload();
        await expect(ready(page)).toBeVisible();
      }
    });
  }

  test('the ring of an organization of the list surrounds the whole entry', async ({ page }) => {
    await signedInWith(page);
    await page.goto('/organizations');
    const entry = page.getByRole('listitem').filter({ hasText: LUME.name });
    const link = entry.getByRole('link', { name: LUME.name });
    await expect(link).toBeVisible();

    // Reached with the keyboard, so the browser treats the focus as visible.
    await page.getByRole('main').getByRole('link', { name: 'Nova organização' }).focus();
    await page.keyboard.press('Tab');
    await page.keyboard.press('Tab');
    await expect(link).toBeFocused();

    const ring = await link.evaluate((node) => {
      const after = getComputedStyle(node, '::after');
      const item = node.closest('li').getBoundingClientRect();
      // The pseudo-element fills the entry inside its border: one pixel less on each side, and a
      // fraction of a pixel of rounding on a height that is not a whole number.
      const fills = (size, of) => of - Number.parseFloat(size) < 3 && Number.parseFloat(size) <= of;
      return {
        style: after.outlineStyle,
        width: Number.parseFloat(after.outlineWidth),
        covers: fills(after.width, item.width) && fills(after.height, item.height),
        own: getComputedStyle(node).outlineStyle,
      };
    });
    expect(ring).toEqual({ style: 'solid', width: 2, covers: true, own: 'none' });
  });

  // Bootstrap traps the focus only when a modal has finished opening (about 450 ms). Until then
  // the backdrop keeps the mouse away from the page, and src/shared/components/modal-opening.js
  // does the same for Tab. Without it, the three keys below open a second dialog over the first.
  test.describe('while a dialog is still opening', () => {
    test('a dialog with content keeps Tab and Enter away from the page behind it', async ({
      page,
    }) => {
      const workspace = await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      // The control right after this one in the page is "Sair do projeto".
      await page.getByRole('button', { name: 'Adicionar participantes' }).focus();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Tab');
      await page.keyboard.press('Enter');

      const dialog = page.getByRole('dialog');
      await expect(dialog.getByRole('button', { name: 'Concluir' })).toBeFocused();
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(dialog).toHaveAccessibleName('Adicionar participantes a Portal do cliente');
      expect(workspace.changes()).toEqual([]);
    });

    test('a question keeps Tab and Enter away from the page behind it', async ({ page }) => {
      const workspace = await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      // The control right after this one in the page is "Nova tarefa".
      await page.getByRole('button', { name: 'Arquivar', exact: true }).focus();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Tab');
      await page.keyboard.press('Enter');

      const question = page.getByRole('dialog');
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(question).toHaveAccessibleName('Arquivar o projeto Portal do cliente?');
      // Nothing was asked of the backend, and the keyboard works again once the question is up.
      expect(workspace.changes()).toEqual([]);
      await page.keyboard.press('Tab');
      await expect(question.getByRole('button', { name: 'Arquivar projeto' })).toBeFocused();
    });

    test('Tab walks the dialog, and only the dialog, once it is on screen', async ({ page }) => {
      await withProjects(page);
      await page.goto(PROJECT);
      await expect(participants(page)).toHaveCount(3);

      await page.getByRole('button', { name: 'Editar' }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByLabel('Nome')).toBeFocused();
      await page.keyboard.press('Tab');

      // The hold ended with the opening: the next field takes the focus.
      await expect(dialog.getByLabel('Descrição (opcional)')).toBeFocused();
    });
  });
});
