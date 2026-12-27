/**
 * Automated accessibility check (axe) against WCAG 2.1 A and AA.
 *
 * Automated rules find a share of the problems (contrast, names, roles, structure); keyboard
 * operation and focus order are tested explicitly in the specs, and reading order and wording
 * still need a person.
 */
import AxeBuilder from '@axe-core/playwright';
import { expect } from '@playwright/test';

/**
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export async function expectAccessible(page) {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'best-practice'])
    .analyze();
  const summary = results.violations.map(
    (violation) =>
      `${violation.id} (${violation.impact}): ${violation.help}\n  ` +
      violation.nodes.map((node) => node.target.join(' ')).join('\n  '),
  );
  expect(summary).toEqual([]);
}
