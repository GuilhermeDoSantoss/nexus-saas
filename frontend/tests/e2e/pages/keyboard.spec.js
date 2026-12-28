/**
 * The internal pages with the keyboard alone: the skip link comes first, every stop shows the
 * focus indicator, and no control is left out of the walk. The backend answers are simulated
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import {
  AURORA,
  INVITATION_TOKEN,
  LUME,
  VERTICE,
  answerOrganization,
  answerSession,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { focusIndicator, rememberRestingStyles, stopsNeverFocused } from '../support/focus.js';
import { simulatePeople } from '../support/people.js';

const INVITATION = `/invitation#token=${INVITATION_TOKEN}`;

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
      await answerOrganization(page, AURORA.id, AURORA);
    },
    ready: (page) => page.getByRole('region', { name: 'Seu papel' }),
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
];

test.describe('internal pages with the keyboard', () => {
  test.skip(({ isMobile }) => isMobile, 'Keyboard navigation is exercised in the desktop project.');

  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  for (const { name, path, prepare, ready, presses = DEFAULT_PRESSES } of PAGES) {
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
});
