/**
 * Numbers of the product repeated in the internal pages.
 *
 * The limits of the plans are stated on the landing page, where a browser test fixes them to the
 * values of the plan catalog of the backend (tests/e2e/pages/entry.spec.js). The form that
 * creates an organization repeats the limit of FREE, and the usage card of the projects page
 * repeats the limit of PRO; these tests tie each repetition to the landing page, so they cannot
 * come to disagree.
 *
 * Runs in the Node environment: it reads files of the project and needs no DOM.
 *
 * @vitest-environment node
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const read = (path) => readFileSync(fileURLToPath(new URL(path, import.meta.url)), 'utf8');

describe('the limit of the FREE plan', () => {
  it('is the same on the landing page and in the form that creates an organization', () => {
    const [, landingLimit] =
      read('../../index.html').match(
        /Toda organização começa no plano FREE, com até (\d+) projetos ativos\./,
      ) ?? [];
    const [, formLimit] =
      read('../../src/features/organizations/new-organization-page.js').match(
        /Ela começa no plano FREE, com até (\d+) projetos ativos\./,
      ) ?? [];

    expect(landingLimit).toBeDefined();
    expect(formLimit).toBe(landingLimit);
  });
});

describe('the limit of the PRO plan', () => {
  it('is the same on the landing page and in the usage card of the projects page', () => {
    const limits = [
      ...read('../../index.html').matchAll(
        /<p class="nx-entry__plan-limit">Até (\d+) projetos ativos<\/p>/g,
      ),
    ].map(([, limit]) => limit);
    const [, cardLimit] =
      read('../../src/features/projects/plan-usage.js').match(
        /const PRO_ACTIVE_PROJECT_LIMIT = (\d+);/,
      ) ?? [];

    // Two plans on the landing page, FREE first: the second limit is the one of PRO.
    expect(limits).toHaveLength(2);
    expect(cardLimit).toBe(limits[1]);
  });
});
