import { expect } from '@playwright/test';

/**
 * Waits until a dialog has finished opening, which is when it can be closed.
 *
 * Bootstrap ignores whatever would close a dialog that is still opening (Escape, a button that
 * dismisses it), and a question never remembers a press that was ignored, on purpose
 * (confirm-dialog.js): the dialog just stays on screen. Playwright waits for a control to stand
 * still before pressing it, and that is not enough here. The opening begins with the box at rest
 * for a frame or two, and a press that falls on that moment is lost. Measured in Chromium: in 137
 * of 240 openings the button stood still about 290 ms before the dialog was open.
 *
 * Not needed where the test already waited for the focus the dialog takes when it has opened, nor
 * for the controls that work during the opening: a form is sent, and a dialog told to close by
 * its own code remembers it (dialog.js).
 *
 * @param {import('@playwright/test').Locator} dialog the only dialog on screen
 * @returns {Promise<void>}
 */
export async function waitUntilOpen(dialog) {
  // The box is drawn and its movement starts in the same task: once visible, it is either moving
  // or already open.
  await expect(dialog).toBeVisible();
  await expect
    .poll(() => dialog.evaluate(isMoving), {
      message: 'the dialog did not finish opening',
      intervals: [50, 100],
    })
    .toBe(false);
  // The end of the movement can be seen about a millisecond before Bootstrap is told of it, and a
  // key pressed in between would be lost. By the next frame it has been told.
  await dialog.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));
}

/**
 * Presses a button that closes a dialog, once the dialog answers to it (see `waitUntilOpen`): the
 * answers of a question, and the close button of any dialog.
 *
 * @param {import('@playwright/test').Locator} dialog the only dialog on screen
 * @param {string} name the accessible name of the button
 * @returns {Promise<void>}
 */
export async function pressToClose(dialog, name) {
  await waitUntilOpen(dialog);
  await dialog.getByRole('button', { name }).click();
}

/**
 * Whether something in a dialog is in the middle of a movement that ends. One that repeats for
 * ever (a spinner) is how its element rests. Runs in the browser.
 *
 * @param {Element} dialog
 * @returns {boolean}
 */
function isMoving(dialog) {
  return dialog
    .getAnimations({ subtree: true })
    .some(
      (animation) =>
        animation.playState === 'running' &&
        Number.isFinite(animation.effect?.getComputedTiming().endTime),
    );
}

/**
 * Slows the transitions of every dialog of the page down, so a test can act on a dialog that is
 * still opening or already closing.
 *
 * They are two, and Bootstrap waits for a different one on each side: the movement of the box when
 * a dialog opens, the fade of the whole when it closes. Slowing only the first leaves a closing
 * dialog on screen for the 150 ms it lasts in the product.
 *
 * Both last a fraction of a second in the product. A test that raced it would pass or fail with
 * the speed of the machine; here the moment is long enough to be reached every time.
 *
 * The rule goes in a constructed style sheet because the page forbids inline styles (its content
 * security policy), and the policy is part of what these tests run under.
 *
 * @param {import('@playwright/test').Page} page
 * @param {number} [seconds] how long a transition lasts from now on
 * @returns {Promise<void>}
 */
export async function slowDialogs(page, seconds = 2) {
  await page.evaluate((duration) => {
    const sheet = new CSSStyleSheet();
    sheet.replaceSync(
      `.modal.fade { transition: opacity ${duration}s linear !important; }
       .modal.fade .modal-dialog { transition: transform ${duration}s linear !important; }`,
    );
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
  }, seconds);
}

/**
 * Presses again, with the mouse and with the keyboard, a control of a dialog that is closing.
 *
 * The point is taken by the caller while the control could still be used. The presses are the
 * ones of a person, at that point of the screen: a click made by a script would reach the control
 * whatever state the dialog is in.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ x: number, y: number }} point where the control is
 * @returns {Promise<void>}
 */
export async function pressAgain(page, { x, y }) {
  await page.keyboard.press('Enter');
  await page.mouse.click(x, y);
}

/**
 * The middle of a control on screen.
 *
 * @param {import('@playwright/test').Locator} control
 * @returns {Promise<{ x: number, y: number }>}
 */
export async function middleOf(control) {
  const box = await control.boundingBox();
  if (box === null) {
    throw new Error('The control is not on screen.');
  }
  return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
}
