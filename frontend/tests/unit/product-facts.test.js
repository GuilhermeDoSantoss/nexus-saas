/**
 * Fatos dos planos repetidos em um documento estático.
 *
 * Os scripts leem a oferta de cada plano de um módulo só (src/shared/utils/plans.js). A landing
 * page é um documento sem dados, então os números dela são digitados nele: estes testes amarram
 * cada um ao módulo, para que a página pública e as internas não possam divergir sobre o que um
 * plano oferece ou custa. Os próprios valores são fixados aqui, porque são uma decisão do produto
 * (GOV-38) e não uma escolha do código.
 *
 * Roda no ambiente Node: lê arquivos do projeto e não precisa de DOM.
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

/** O que os grupos de um padrão encontraram na landing page, um item por ocorrência. */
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
    // Dois planos na seção, o FREE primeiro.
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
    // Todo valor da página, menos o do FREE, que é zero.
    const amounts = found(/(R\$\s?[\d.,]*\d)/g).filter((amount) => !/^R\$\s?0(,00)?$/.test(amount));

    expect(amounts).toEqual([formatReais(PLANS.PRO.priceInCents)]);
    expect(found(/por (\d+) dias, em pagamento único/g)).toEqual([String(PLANS.PRO.periodInDays)]);
  });
});
