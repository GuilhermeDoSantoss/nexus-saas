/**
 * Automated accessibility check (axe) against WCAG 2.1 A and AA.
 *
 * Automated rules find a share of the problems (contrast, names, roles, structure); keyboard
 * operation and focus order are tested explicitly in the specs, and reading order and wording
 * still need a person.
 *
 * The page is analyzed at rest, never in the middle of a change of state (see `stillMoving`): a
 * notice that is fading in is fainter than its colors say, and a reading taken at that moment
 * reports a contrast the person never has to read.
 */
import AxeBuilder from '@axe-core/playwright';
import { expect } from '@playwright/test';

/**
 * Longest wait for the page to come to rest. The slowest transition of the interface lasts about
 * a third of a second (a panel sliding in); a page still moving after this long is stuck, and
 * that is reported instead of analyzed.
 */
const REST_TIMEOUT_MILLISECONDS = 5_000;

/**
 * Fails on every violation axe reports and on every text whose contrast axe left undecided and
 * that turns out to be too low, or impossible to measure, when measured (see `measureContrast`).
 *
 * Waits first for what is on the page to finish appearing or disappearing, and fails, naming what
 * is still moving, when that does not happen. The caller still has to wait for what it expects to
 * be on the page: the check cannot know that a notice is about to be created.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export async function expectAccessible(page) {
  // Short first intervals: a transition of the interface ends within a few hundred milliseconds,
  // and the analysis should start as soon as it does.
  await expect
    .poll(() => page.evaluate(stillMoving), {
      message: 'the page did not come to rest before the accessibility analysis',
      intervals: [50, 100, 250],
      timeout: REST_TIMEOUT_MILLISECONDS,
    })
    .toEqual([]);

  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'])
    .analyze();
  const summary = results.violations.map(
    (violation) =>
      `${violation.id} (${violation.impact}): ${violation.help}\n  ` +
      violation.nodes.map((node) => node.target.join(' ')).join('\n  '),
  );

  const undecided = results.incomplete
    .filter((rule) => rule.id === 'color-contrast')
    .flatMap((rule) => rule.nodes)
    .map((node) => ({
      // One plain selector addresses a node of this document. A longer target crosses a frame and
      // a nested one enters a shadow tree: joining the parts would select nothing, or another
      // element, so such a node is reported as not measurable instead.
      selector:
        node.target.length === 1 && typeof node.target[0] === 'string' ? node.target[0] : null,
      name: node.target.flat().join(' '),
      required: requiredRatio(node),
    }));
  const measured = await page.evaluate(measureContrast, undecided);
  for (const { name, required, ratio, against } of measured) {
    if (ratio === null) {
      summary.push(`color-contrast: cannot be measured (${against})\n  ${name}`);
    } else if (ratio < required) {
      summary.push(
        `color-contrast: ${ratio.toFixed(2)}:1 against ${against}, ` +
          `${required}:1 required\n  ${name}`,
      );
    }
  }

  expect(summary).toEqual([]);
}

/**
 * What is still changing state on the page, one line per element; empty when the page is at rest.
 *
 * A component that appears or disappears is, for a moment, neither hidden nor shown: Bootstrap
 * draws a notice with no opacity, waits the length of a transition and only then fades it in.
 * Playwright already calls the notice visible at the first of those moments (an element without
 * opacity has a box), so a check that follows `toBeVisible` may read any of them. Measured on the
 * notice of this interface: about 150 ms without opacity and 150 ms of fade.
 *
 * Two signals are needed, because neither covers both stages:
 *
 * - the classes Bootstrap keeps on a component between its two states (`showing`, `hiding`,
 *   `collapsing`). During the wait that precedes the fade no transition is running, so the class
 *   is the only sign that the notice is not yet as it will be read;
 * - a transition or an animation that is running and has an end. One that repeats forever (a
 *   spinner, a loading skeleton) is how that element rests, and is not waited for.
 *
 * Runs in the browser, so it cannot use anything from this module.
 *
 * @returns {string[]} what is moving and why, for the message of a page that never rests
 */
function stillMoving() {
  const nameOf = (element) => {
    // `className` of an SVG element is not a string; the attribute always is.
    const classes = (element.getAttribute('class') ?? '').trim().split(/\s+/).filter(Boolean);
    return [element.localName, ...classes].join('.');
  };
  const moving = new Set();
  for (const element of document.querySelectorAll('.showing, .hiding, .collapsing')) {
    moving.add(`${nameOf(element)}: between two states`);
  }
  for (const animation of document.getAnimations()) {
    const ends = Number.isFinite(animation.effect?.getComputedTiming().endTime);
    if (animation.playState === 'running' && ends) {
      // The target of an effect on `::after` is the element; the pseudo-element is named apart.
      const { target, pseudoElement } = animation.effect;
      const where = target ? `${nameOf(target)}${pseudoElement ?? ''}` : 'no element';
      const what = animation.transitionProperty ?? animation.animationName ?? 'animation';
      moving.add(`${where}: ${what} in progress`);
    }
  }
  return [...moving];
}

/**
 * The ratio axe expects for a node: 3:1 for large text, 4.5:1 otherwise. axe states it in the data
 * of the check it could not finish; the stricter value is assumed when it does not.
 *
 * @param {import('axe-core').NodeResult} node
 * @returns {number}
 */
function requiredRatio(node) {
  const stated = node.any.map((check) => check.data?.expectedContrastRatio).find(Boolean);
  return stated ? Number.parseFloat(stated) : 4.5;
}

/**
 * Measures, inside the page, the texts whose contrast axe left undecided.
 *
 * axe decides nothing when something it cannot analyze may sit behind a text (a gradient, a
 * background image, a pseudo element, an overlapping element), and it also declines to call a
 * text that has the very color of its background a violation. A check that reads only
 * `violations` lets all of that through, a heading in the color of its own band included.
 *
 * Each such text is measured against the colors known to be behind it: the nearest opaque
 * background color, or the colors of the nearest gradient. A gradient is walked from stop to stop
 * in small steps, because its darkest point may lie between two stops: the channels change
 * linearly and luminance does not, so black text over a red-to-green gradient passes at both ends
 * and fails in the middle. The lowest ratio found is the one reported.
 *
 * What cannot be measured is reported as a failure (`ratio: null`), never assumed to be fine: a
 * translucent color or layer, reduced opacity on the element or on an ancestor, a background
 * picture that may sit behind the text, a gradient outside sRGB or with a stop that cannot be
 * read, and a node inside a frame or a shadow tree. Two things are not looked for at all and stay
 * with the manual review: an element drawn between a text and its background, and the small mark
 * of a control (see `onlySmallMarks`).
 *
 * Runs in the browser, so it cannot use anything from this module.
 *
 * @param {{selector: string | null, name: string, required: number}[]} nodes
 * @returns {{name: string, required: number, ratio: number | null, against: string}[]}
 */
function measureContrast(nodes) {
  /** Steps between two color stops. Luminance is convex along a segment, so a few are enough. */
  const STEPS = 32;

  /** `rgb(r, g, b)` or `rgba(r, g, b, a)`, as the browser serializes a computed sRGB color. */
  const parse = (color) => {
    const parts = color.match(/[\d.]+/g)?.map(Number);
    return parts && parts.length >= 3 && /^rgba?\(/.test(color)
      ? { channels: parts.slice(0, 3), alpha: parts[3] ?? 1 }
      : null;
  };
  const luminance = (channels) => {
    const [red, green, blue] = channels.map((value) => {
      const share = value / 255;
      return share <= 0.03928 ? share / 12.92 : ((share + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
  };
  const contrast = (first, second) => {
    const [lighter, darker] = [luminance(first), luminance(second)].sort((a, b) => b - a);
    return (lighter + 0.05) / (darker + 0.05);
  };

  /**
   * Every color a gradient shows, or `null` when that cannot be known from its computed value: a
   * picture among the layers, a stop that is not an opaque sRGB color, or another color space.
   */
  const colorsOfGradient = (image) => {
    const stops = (image.match(/rgba?\([^)]+\)/g) ?? []).map(parse);
    // What is left once the readable stops are taken out must be only the gradients themselves
    // and their lengths: any other function is a color in another notation or a picture.
    const others = image.replace(/rgba?\([^)]+\)/g, '').match(/[a-z-]+\(/g) ?? [];
    const readable = others.every((name) =>
      /^(?:(?:repeating-)?(?:linear|radial|conic)-gradient|calc)\($/.test(name),
    );
    const space = image.match(/\bin ([a-z0-9-]+)/)?.[1] ?? 'srgb';
    if (!readable || space !== 'srgb' || stops.length === 0) {
      return null;
    }
    if (!stops.every((stop) => stop?.alpha === 1)) {
      return null;
    }
    const colors = [stops[0].channels];
    for (let index = 1; index < stops.length; index += 1) {
      const from = stops[index - 1].channels;
      const to = stops[index].channels;
      for (let step = 1; step <= STEPS; step += 1) {
        colors.push(from.map((value, channel) => value + ((to[channel] - value) * step) / STEPS));
      }
    }
    return colors;
  };

  /**
   * Whether every picture of a background is a small mark in a corner (the arrow of a select, a
   * validation icon): not repeated and covering less than a quarter of the element. A control
   * lays its text out beside such a mark, so the color underneath is what the text is read
   * against. A larger or repeated picture may sit behind the text and cannot be measured.
   */
  const onlySmallMarks = (node, style) => {
    const box = node.getBoundingClientRect();
    const quarter = (box.width * box.height) / 4;
    const repeats = style.backgroundRepeat.split(',').map((value) => value.trim());
    const sizes = style.backgroundSize.split(',').map((value) => value.trim());
    return (
      quarter > 0 &&
      repeats.every((repeat) => repeat === 'no-repeat') &&
      sizes.every((size) => {
        const lengths = size.match(/^([\d.]+)px ([\d.]+)px$/);
        return lengths !== null && Number(lengths[1]) * Number(lengths[2]) < quarter;
      })
    );
  };

  /** The colors behind an element, or `null` when a layer hides the answer. */
  const backgroundsOf = (element) => {
    for (let node = element; node; node = node.parentElement) {
      const style = getComputedStyle(node);
      const image = style.backgroundImage;
      // A gradient paints over the background color of its element, so it is the answer or there
      // is none: falling through to the color underneath would measure a surface it covers.
      if (image.includes('gradient(')) {
        return colorsOfGradient(image);
      }
      if (image !== 'none' && !onlySmallMarks(node, style)) {
        return null;
      }
      const solid = parse(style.backgroundColor);
      if (solid?.alpha === 1) {
        return [solid.channels];
      }
      if (!solid || solid.alpha > 0) {
        return null;
      }
    }
    // Nothing painted up to the root: the canvas, white in the light scheme the pages use.
    return [[255, 255, 255]];
  };

  /** The computed color of a text is opaque even when `opacity` makes the text itself fainter. */
  const isFaded = (element) => {
    for (let node = element; node; node = node.parentElement) {
      if (Number(getComputedStyle(node).opacity) < 1) {
        return true;
      }
    }
    return false;
  };

  return nodes.map(({ selector, name, required }) => {
    const unmeasured = (against) => ({ name, required, ratio: null, against });
    if (!selector) {
      return unmeasured('inside a frame or a shadow tree');
    }
    const element = document.querySelector(selector);
    if (!element) {
      return unmeasured('element not found');
    }
    const foreground = parse(getComputedStyle(element).color);
    if (!foreground || foreground.alpha !== 1 || isFaded(element)) {
      return unmeasured('translucent text');
    }
    const backgrounds = backgroundsOf(element);
    if (!backgrounds) {
      return unmeasured('translucent, pictured or unreadable background');
    }
    const lowest = backgrounds
      .map((background) => ({
        ratio: contrast(foreground.channels, background),
        against: `rgb(${background.map(Math.round).join(', ')})`,
      }))
      .reduce((worst, current) => (current.ratio < worst.ratio ? current : worst));
    return { name, required, ...lowest };
  });
}
