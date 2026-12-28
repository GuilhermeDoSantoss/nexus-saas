/**
 * The accessibility check the other specs call (tests/e2e/support/accessibility.js), on the one
 * point where a mistake of the check itself shows as a test that fails now and then: when it reads
 * the page.
 *
 * A notice does not appear at once. Bootstrap draws it without opacity, waits the length of a
 * transition and then fades it in, and Playwright calls it visible from the first of those
 * moments. A check that analyzes whatever is on screen right after `toBeVisible` therefore reads,
 * every so often, a notice that is half drawn, and reports as a contrast problem a state nobody
 * has to read. That is how the check of the organization page failed once in the pipeline with the
 * very tree that had just passed it.
 *
 * Both stages are made to last here, so the outcome does not depend on how fast the machine is:
 * the fade is slowed through the browser's own animation clock, and the stage that precedes it is
 * held by keeping the class Bootstrap gives the notice meanwhile. For the same reason the notice
 * is kept from closing by itself while a scenario runs (see `openPageWithNotice`).
 *
 * Chromium only, as the whole suite: the animation clock is set through the DevTools protocol.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { AURORA, signedInWith, withCsrfCookie } from '../support/backend.js';
import { simulateOverview } from '../support/overview.js';

/**
 * Share of the normal speed at which transitions run in the slowed scenario: the 150 ms fade of a
 * notice takes three seconds, far longer than the analysis, and still ends within the wait the
 * check allows.
 */
const SLOWED_PLAYBACK_RATE = 0.05;

/**
 * Opens the organization page as it is right after a creation: the notice "Organização criada"
 * is the component that is still appearing.
 *
 * The notice closes by itself six seconds after it is shown, and each scenario below keeps it on
 * screen for several seconds: on a slow machine the closing would arrive in the middle of one and
 * decide its outcome. The keyboard focus is therefore put on the close button, because a notice
 * somebody is on never closes on its own (Bootstrap schedules the closing only while there is no
 * pointer over the notice and no focus inside it).
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<import('@playwright/test').Locator>} the notice, which stays until closed
 */
async function openPageWithNotice(page) {
  await signedInWith(page);
  await simulateOverview(page, AURORA);
  await page.goto(`/overview?organization=${AURORA.id}&created=1`);
  const notice = page.getByRole('status').filter({ hasText: 'Organização criada' });
  await expect(notice).toBeVisible();
  await notice.getByRole('button', { name: 'Fechar notificação' }).focus();
  return notice;
}

test.describe('accessibility check', () => {
  // The check is the same code at every size; the phone project would only repeat it.
  test.skip(({ isMobile }) => isMobile, 'the check does not depend on the size of the screen');

  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('waits for a notice that is still fading in', async ({ page }) => {
    const devtools = await page.context().newCDPSession(page);
    await devtools.send('Animation.enable');
    await devtools.send('Animation.setPlaybackRate', { playbackRate: SLOWED_PLAYBACK_RATE });
    const notice = await openPageWithNotice(page);
    // Past the stage without opacity and into the fade: the moment an analysis must not read.
    await expect(notice).not.toHaveClass(/showing/);
    expect(Number(await notice.evaluate((node) => getComputedStyle(node).opacity))).toBeLessThan(1);

    await expectAccessible(page);

    // Read once, without waiting: the check returned only after the notice was as a person
    // reads it.
    expect(await notice.evaluate((node) => getComputedStyle(node).opacity)).toBe('1');
  });

  test('names what is still moving when the page never comes to rest', async ({ page }) => {
    const notice = await openPageWithNotice(page);
    await expect(notice).toHaveCSS('opacity', '1');
    // The stage that precedes the fade, held: the class is on the notice, which has no opacity,
    // and nothing is running. The class takes the opacity away through a transition of its own,
    // so the scenario starts once that one has ended: from then on the running animations tell
    // the check nothing, and only the class does.
    await notice.evaluate((node) => node.classList.add('showing'));
    await expect(notice).toHaveCSS('opacity', '0');
    await expect.poll(() => page.evaluate(() => document.getAnimations().length)).toBe(0);

    const outcome = await expectAccessible(page).then(
      () => 'analyzed',
      (error) => error.message,
    );

    expect(outcome).toContain('the page did not come to rest before the accessibility analysis');
    expect(outcome).toContain('nx-toast');
    expect(outcome).toContain('between two states');
  });
});
