/**
 * Layout at the widths the product commits to: 1440, 1366, 1024, 768, 390 and 360 px.
 *
 * For each page and width the test asserts what can be asserted mechanically (no horizontal
 * scrolling, nothing wider than the screen, targets large enough for a finger on touch widths) and
 * saves a full-page screenshot under test-results/screens. The screenshots are for a person: a
 * layout can pass every assertion here and still look wrong.
 */
import { expect, test } from '@playwright/test';
import { answerSession, signedIn, signedOut, withCsrfCookie } from '../support/backend.js';
import { DEVELOPMENT_URL } from '../support/servers.js';

const WIDTHS = [1440, 1366, 1024, 768, 390, 360];

/** Touch targets are at least 44 px, on the widths where the interface is used by touch. */
const TOUCH_WIDTH_LIMIT = 768;
const MINIMUM_TARGET = 44;

/**
 * The pages and where each is served. `origin` is given only for the design system reference,
 * which is not in the build; the others use the built pages of the project.
 */
const PAGES = [
  {
    name: 'entry',
    path: '/',
    session: signedOut,
    ready: 'Projetos e tarefas da sua empresa em um só lugar',
  },
  { name: 'home', path: '/home', session: signedIn, ready: 'Início' },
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

  for (const { name, path, origin, session, ready } of PAGES) {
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

        await page.goto(path);
        await expect(page.getByRole('heading', { level: 1 })).toHaveText(ready);
        await page.evaluate(() => document.fonts.ready);

        const layout = await page.evaluate(() => {
          const root = document.documentElement;
          const tooWide = [...document.querySelectorAll('body *')]
            .filter((element) => {
              const box = element.getBoundingClientRect();
              return box.width > 0 && (box.right > root.clientWidth + 1 || box.left < -1);
            })
            // A scrollable table wrapper is allowed to hold content wider than the screen.
            .filter(
              (element) =>
                !element.closest('.table-responsive, .visually-hidden, .modal, .offcanvas'),
            )
            .map((element) => `${element.tagName.toLowerCase()}.${element.className}`);
          return { scrollWidth: root.scrollWidth, clientWidth: root.clientWidth, tooWide };
        });
        expect(layout.scrollWidth, 'horizontal scrolling').toBeLessThanOrEqual(layout.clientWidth);
        expect(layout.tooWide, 'elements wider than the screen').toEqual([]);

        if (touch) {
          const small = await page.evaluate((minimum) => {
            // Buttons and fields of every page, plus what a finger operates on the landing
            // page: the questions and the footer links, the only links to its sections on a phone.
            const interactive =
              'a.btn, button.btn, .form-control, .form-select, summary, .nx-entry__footer-link';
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

        await page.screenshot({
          path: `test-results/screens/${name}-${width}.png`,
          fullPage: true,
        });
        await context.close();
      });
    }
  }
});
