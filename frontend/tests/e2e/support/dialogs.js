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
