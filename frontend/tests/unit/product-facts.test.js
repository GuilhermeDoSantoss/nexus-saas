/**
 * Numbers of the product repeated in the internal pages.
 *
 * The limit of the FREE plan is stated on the landing page, where a browser test ties it to the
 * plan catalog of the backend (tests/e2e/pages/entry.spec.js). The form that creates an
 * organization repeats it; this test ties the repetition to the landing page, so the two cannot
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
