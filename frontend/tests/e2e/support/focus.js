/**
 * Keyboard focus indicator, checked the way a person sees it: the focused control has to look
 * different from the same control at rest.
 *
 * Reading the focused style alone proves nothing. A button with a resting shadow has a
 * `box-shadow` at every moment, so "the focused button has a shadow" was true while the primary
 * and secondary buttons showed no ring at all. The resting look of every control is therefore
 * recorded before the first Tab and compared at each stop.
 *
 * A control may draw its indicator on its own `::after` instead of on itself: a link stretched
 * over a whole entry of a list rings the entry, which is the target, and not the few words of the
 * link. That outline is recorded and compared in the same way.
 *
 * A control may also draw it on its label: a radio button hidden from sight (the options of a
 * segmented control) is seen only as its label, and that is where its ring appears. The label is
 * recorded and compared like the control itself, so a label that never changes proves nothing.
 * For such a control the label is the only place that counts: the outline the browser draws on
 * the control itself is clipped away with it, and nobody sees it.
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
        const after = getComputedStyle(element, '::after');
        const label = element.labels?.[0];
        return [
          element,
          {
            outline: `${style.outlineStyle} ${style.outlineWidth} ${style.outlineColor}`,
            boxShadow: style.boxShadow,
            afterOutline: `${after.outlineStyle} ${after.outlineWidth} ${after.outlineColor}`,
            labelBoxShadow: label ? getComputedStyle(label).boxShadow : null,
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
    // The indicator of a stretched link: an outline on the pseudo-element that covers its entry.
    // It counts only when that pseudo-element is drawn (it has content) and has a size.
    const after = getComputedStyle(element, '::after');
    const afterOutline = `${after.outlineStyle} ${after.outlineWidth} ${after.outlineColor}`;
    const outlinedAround =
      after.content !== 'none' &&
      after.outlineStyle !== 'none' &&
      Number.parseFloat(after.outlineWidth) > 0 &&
      Number.parseFloat(after.width) > 0 &&
      afterOutline !== resting.afterOutline;
    // The indicator of a control seen only as its label: a ring the label does not have at rest.
    const label = element.labels?.[0];
    const labelShadow = label ? getComputedStyle(label).boxShadow : 'none';
    const ringedOnLabel =
      label !== undefined && labelShadow !== 'none' && labelShadow !== resting.labelBoxShadow;
    // Clipped to a point: whatever is drawn on the control itself is not seen.
    const box = element.getBoundingClientRect();
    if (box.width <= 1 && box.height <= 1) {
      return { name: label?.textContent.trim() || name, visible: ringedOnLabel };
    }
    return { name, visible: outlined || ringed || outlinedAround || ringedOnLabel };
  });
}

/**
 * The keyboard stops recorded by `rememberRestingStyles` that `focusIndicator` never saw focused.
 * An empty list is what lets a walk say "every stop": a loop that pressed Tab too few times, or a
 * control the Tab order skips, would otherwise pass unnoticed.
 *
 * A stop is an element the Tab key reaches: in the sequential order (`tabIndex` of zero or more),
 * enabled, and rendered with its ancestors visible. A closed `details` hides its answer and keeps
 * its `summary`, so the questions of a page count and their collapsed content does not. A group
 * of radio buttons is one stop, on the option that is chosen: the others are reached with the
 * arrow keys, not with Tab, and are left out.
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
          !(
            element.type === 'radio' &&
            !element.checked &&
            document.querySelector(`input[type="radio"][name="${element.name}"]:checked`)
          ) &&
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
