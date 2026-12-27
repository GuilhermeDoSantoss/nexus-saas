/**
 * Keyboard focus indicator, checked the way a person sees it: the focused control has to look
 * different from the same control at rest.
 *
 * Reading the focused style alone proves nothing. A button with a resting shadow has a
 * `box-shadow` at every moment, so "the focused button has a shadow" was true while the primary
 * and secondary buttons showed no ring at all. The resting look of every control is therefore
 * recorded before the first Tab and compared at each stop.
 */

/** Everything the keyboard can stop at in these pages. */
const FOCUSABLE = 'a[href], button, input, select, textarea, summary, [tabindex]';

/**
 * Records how every focusable element looks before anything is focused. Call it once the page is
 * ready and before the first Tab; a control created later has no record and is reported by
 * `focusIndicator` as having no indicator, so it cannot slip through unchecked.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export async function rememberRestingStyles(page) {
  await page.evaluate((selector) => {
    window.nxRestingStyles = new Map(
      [...document.querySelectorAll(selector)].map((element) => {
        const style = getComputedStyle(element);
        return [
          element,
          {
            outline: `${style.outlineStyle} ${style.outlineWidth} ${style.outlineColor}`,
            boxShadow: style.boxShadow,
          },
        ];
      }),
    );
  }, FOCUSABLE);
}

/**
 * The element that has the keyboard focus and whether it shows an indicator: an outline or a
 * ring (`box-shadow`) that it does not have at rest. `null` when the focus is on no element of
 * the page (the browser's own controls, between the last stop and the first).
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<{name: string, visible: boolean} | null>}
 */
export async function focusIndicator(page) {
  return page.evaluate(async () => {
    // The ring fades in; read the style once the transition has finished, not its first frame.
    // Transitions only: a spinner or a skeleton animates forever.
    const transitions = document
      .getAnimations()
      .filter((animation) => animation instanceof CSSTransition);
    // `allSettled`: a transition replaced by a newer one rejects, and that is not a failure.
    await Promise.allSettled(transitions.map((transition) => transition.finished));
    const element = document.activeElement;
    if (!element || element === document.body) {
      return null;
    }
    window.nxFocusVisited ??= new Set();
    window.nxFocusVisited.add(element);
    const name =
      element.textContent.trim().replace(/\s+/g, ' ').slice(0, 40) || element.id || element.tagName;
    const resting = window.nxRestingStyles?.get(element);
    if (!resting) {
      return { name: `${name} (resting style not recorded)`, visible: false };
    }
    const style = getComputedStyle(element);
    const outline = `${style.outlineStyle} ${style.outlineWidth} ${style.outlineColor}`;
    const outlined =
      style.outlineStyle !== 'none' &&
      Number.parseFloat(style.outlineWidth) > 0 &&
      outline !== resting.outline;
    const ringed = style.boxShadow !== 'none' && style.boxShadow !== resting.boxShadow;
    return { name, visible: outlined || ringed };
  });
}

/**
 * The keyboard stops recorded by `rememberRestingStyles` that `focusIndicator` never saw focused.
 * An empty list is what lets a walk say "every stop": a loop that pressed Tab too few times, or a
 * control the Tab order skips, would otherwise pass unnoticed.
 *
 * A stop is an element the Tab key reaches: in the sequential order (`tabIndex` of zero or more),
 * enabled, and rendered with its ancestors visible. A closed `details` hides its answer and keeps
 * its `summary`, so the questions of a page count and their collapsed content does not.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<string[]>}
 */
export async function stopsNeverFocused(page) {
  return page.evaluate(() =>
    [...(window.nxRestingStyles?.keys() ?? [])]
      .filter(
        (element) =>
          element.tabIndex >= 0 &&
          !element.disabled &&
          element.checkVisibility({ visibilityProperty: true }) &&
          !window.nxFocusVisited?.has(element),
      )
      .map(
        (element) =>
          element.textContent.trim().replace(/\s+/g, ' ').slice(0, 40) ||
          element.id ||
          element.tagName,
      ),
  );
}
