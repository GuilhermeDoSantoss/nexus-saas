/**
 * Facts of the plans repeated in a static document.
 *
 * The scripts read the offer of each plan from one module (src/shared/utils/plans.js). The landing
 * page is a document without data, so its numbers are typed in it: these tests tie each of them to
 * the module, so that the public page and the internal ones cannot come to disagree about what a
 * plan offers or costs. The values themselves are fixed here, because they are a decision of the
 * product (GOV-38) and not a choice of the code.
 *
 * Runs in the Node environment: it reads files of the project and needs no DOM.
 *
 * @vitest-environment node
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { formatReais } from '../../src/shared/utils/money.js';
import { PLANS } from '../../src/shared/utils/plans.js';

const landing = readFileSync(
  fileURLToPath(new URL('../../index.html', import.meta.url)),
  'utf8',
).replaceAll('&nbsp;', '\u00a0');

/** What the groups of a pattern found in the landing page, one entry per occurrence. */
const found = (pattern) => [...landing.matchAll(pattern)].map(([, value]) => value);

describe('the offer of the plans', () => {
  it('is the one the product decided', () => {
    expect(PLANS).toEqual({
      FREE: { activeProjectLimit: 5, priceInCents: 0, periodInDays: null },
      PRO: { activeProjectLimit: 50, priceInCents: 4990, periodInDays: 30 },
    });
  });

  it('cannot be changed by a page', () => {
    expect(() => {
      PLANS.PRO.priceInCents = 1;
    }).toThrow(TypeError);
    expect(() => {
      PLANS.PRO = PLANS.FREE;
    }).toThrow(TypeError);
  });
});

describe('the landing page', () => {
  it('states the limit of each plan', () => {
    // Two plans in the section, FREE first.
    expect(found(/<p class="nx-entry__plan-limit">Até (\d+) projetos ativos<\/p>/g)).toEqual([
      String(PLANS.FREE.activeProjectLimit),
      String(PLANS.PRO.activeProjectLimit),
    ]);
  });

  it('says with how many projects an organization starts', () => {
    expect(
      found(/Toda organização começa no plano FREE, com até (\d+) projetos ativos\./g),
    ).toEqual([String(PLANS.FREE.activeProjectLimit)]);
  });

  it('states the price and the period of PRO, and no other price', () => {
    // Every amount on the page but the one of FREE, which is zero.
    const amounts = found(/(R\$\s?[\d.,]*\d)/g).filter((amount) => !/^R\$\s?0(,00)?$/.test(amount));

    expect(amounts).toEqual([formatReais(PLANS.PRO.priceInCents)]);
    expect(found(/por (\d+) dias, em pagamento único/g)).toEqual([String(PLANS.PRO.periodInDays)]);
  });
});
