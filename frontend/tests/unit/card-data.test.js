/**
 * Os dados do cartão, conferidos na página antes de ela os cifrar. Os números são os de teste que
 * as bandeiras publicam, ou calculados: nenhum é de uma pessoa.
 */
import { describe, expect, it } from 'vitest';
import {
  cardProblems,
  formatCardNumber,
  formatExpiry,
  readCard,
} from '../../src/features/checkout/card-data.js';

const NOW = new Date(2027, 0, 20);

const CARD = {
  cardNumber: '4242 4242 4242 4242',
  cardExpiry: '12/30',
  cardSecurityCode: '123',
  cardHolder: 'Ana Prado',
};

/** Os campos recusados, com um deles trocado. */
const refused = (change) => Object.keys(cardProblems({ ...CARD, ...change }, NOW));

describe('cardProblems', () => {
  it('accepts a complete card', () => {
    expect(cardProblems(CARD, NOW)).toEqual({});
  });

  it.each([
    '',
    '4242 4242 4242 4241',
    '4242',
    '0000 0000 0000 0000',
    '42424242424242424242',
    '4242-4242-4242-4242x',
    '٤٢٤٢٤٢٤٢٤٢٤٢٤٢٤٢',
  ])('refuses the number %j', (cardNumber) => {
    expect(refused({ cardNumber })).toEqual(['cardNumber']);
  });

  it.each(['4000000000000002', '5555-5555-5555-4444', '378282246310005', '6011111111111117'])(
    'accepts the number %j',
    (cardNumber) => {
      expect(refused({ cardNumber })).toEqual([]);
    },
  );

  it.each(['', '13/30', '00/30', '12', '1/30', '12/2', 'aa/bb', '12/26', '12/1999', '12/203'])(
    'refuses the expiry %j',
    (cardExpiry) => {
      expect(refused({ cardExpiry })).toEqual(['cardExpiry']);
    },
  );

  // Um cartão vale até o fim do mês impresso nele.
  it.each(['01/27', '01/2027', '02/27', '12/2030'])('accepts the expiry %j', (cardExpiry) => {
    expect(refused({ cardExpiry })).toEqual([]);
  });

  it('refuses an expiry too far away to be a card', () => {
    expect(refused({ cardExpiry: '01/2060' })).toEqual(['cardExpiry']);
  });

  it.each(['', '12', '12345', 'abc', '12 3'])(
    'refuses the security code %j',
    (cardSecurityCode) => {
      expect(refused({ cardSecurityCode })).toEqual(['cardSecurityCode']);
    },
  );

  it('accepts a security code of four digits', () => {
    expect(refused({ cardSecurityCode: '1234' })).toEqual([]);
  });

  it.each(['', '   ', '4242 4242 4242 4242', 'Ana 3', '-Ana', 'A'.repeat(31), 'Ana; Prado'])(
    'refuses the name %j',
    (cardHolder) => {
      expect(refused({ cardHolder })).toEqual(['cardHolder']);
    },
  );

  it.each(["Joana D'Arc", 'Joana D’Arc', 'José Ávila Neto', 'M. & Cia', 'A'.repeat(30)])(
    'accepts the name %j',
    (cardHolder) => {
      expect(refused({ cardHolder })).toEqual([]);
    },
  );

  it('never repeats what was typed', () => {
    const problems = cardProblems(
      {
        cardNumber: '4242424242424241',
        cardExpiry: '13/29',
        cardSecurityCode: '98765',
        cardHolder: 'Ana 7',
      },
      NOW,
    );
    expect(Object.keys(problems)).toHaveLength(4);
    expect(Object.values(problems).join(' ')).not.toMatch(/4242|13\/29|98765|Ana/);
  });
});

describe('readCard', () => {
  it('gives the fields in the form the library of the provider takes', () => {
    expect(readCard({ ...CARD, cardHolder: '  Joana D’Arc ' })).toEqual({
      number: '4242424242424242',
      expMonth: '12',
      expYear: '2030',
      securityCode: '123',
      holder: "Joana D'Arc",
    });
  });

  it('gives the month with two digits, as the library takes it', () => {
    expect(readCard({ ...CARD, cardExpiry: '01/2031' })).toMatchObject({
      expMonth: '01',
      expYear: '2031',
    });
  });
});

describe('what the fields write while the person types', () => {
  it.each([
    ['4', '4'],
    ['42424', '4242 4'],
    ['4242424242424242', '4242 4242 4242 4242'],
    ['4242-4242', '4242 4242'],
    ['4242 ', '4242'],
  ])('groups the number %j', (typed, shown) => {
    expect(formatCardNumber(typed)).toBe(shown);
  });

  it.each([
    ['1', '1'],
    ['12', '12'],
    ['123', '12/3'],
    ['1230', '12/30'],
    ['12/', '12'],
    ['12/30', '12/30'],
    // O preenchimento automático do navegador escreve o ano com quatro algarismos.
    ['12/2030', '12/2030'],
    ['122030', '12/2030'],
    ['12 / 30', '12/30'],
  ])('separates the month from the year of %j', (typed, shown) => {
    expect(formatExpiry(typed)).toBe(shown);
  });
});
