/**
 * Os dados que o banco pede para confirmar um cartão de débito: o que é aceito, o que é recusado no
 * campo certo, e a forma em que saem daqui.
 */
import { describe, expect, it } from 'vitest';
import {
  CARDHOLDER_FIELDS,
  cardholderProblems,
  formatPhone,
  formatPostalCode,
  readCardholder,
  STATES,
} from '../../src/features/checkout/cardholder-data.js';

const FIELDS = {
  cardHolder: 'Ana Teste',
  payerEmail: ' ana@exemplo.com ',
  payerPhone: '(11) 98765-4321',
  billingPostalCode: '01311-300',
  billingState: 'SP',
  billingCity: ' São Paulo ',
  billingStreet: ' Avenida de Exemplo ',
  billingNumber: ' 100 ',
};
const withField = (name, value) => ({ ...FIELDS, [name]: value });
const refused = (name, value) => Object.keys(cardholderProblems(withField(name, value)));

describe('what the bank receives', () => {
  it('has the documented form, without the punctuation and the spaces around', () => {
    expect(cardholderProblems(FIELDS)).toEqual({});
    expect(readCardholder(FIELDS)).toEqual({
      name: 'Ana Teste',
      email: 'ana@exemplo.com',
      phone: { area: '11', number: '987654321' },
      address: {
        street: 'Avenida de Exemplo',
        number: '100',
        city: 'São Paulo',
        state: 'SP',
        postalCode: '01311300',
      },
    });
  });

  it.each([
    ["Maria D'Ávila", 'Maria D Ávila'],
    ['ANA  C. TESTE', 'ANA C TESTE'],
    ['José da Silva-Lima', 'José da Silva Lima'],
  ])('writes the name %s without signs, which the provider refuses', (written, sent) => {
    const fields = withField('cardHolder', written);
    expect(cardholderProblems(fields)).toEqual({});
    expect(readCardholder(fields).name).toBe(sent);
  });

  it('drops the country code of a whole number, and only then', () => {
    const phone = (written) => readCardholder(withField('payerPhone', written)).phone;
    expect(phone('+55 11 98765-4321')).toEqual({ area: '11', number: '987654321' });
    // 55 é também o DDD de uma região do Rio Grande do Sul.
    expect(phone('(55) 98765-4321')).toEqual({ area: '55', number: '987654321' });
  });
});

describe('what is refused, at its field', () => {
  it.each([
    ['cardHolder', ['', 'Ana', ' Ana ', 'Ana-', "'"]],
    [
      'payerEmail',
      [
        '',
        'ana',
        'ana@',
        '@exemplo.com',
        'ana@exemplo',
        'ana@@exemplo.com',
        'a na@exemplo.com',
        'ana@exemplo..com',
        `${'a'.repeat(250)}@b.co`,
      ],
    ],
    [
      'payerPhone',
      [
        '',
        '98765-4321',
        '(11) 3456-7890',
        '(01) 98765-4321',
        '(10) 98765-4321',
        '(11) 88765-4321',
        '(11) 98765-43210',
        '+54 11 98765-4321',
      ],
    ],
    ['billingPostalCode', ['', '0131130', '013113000', 'abcdefgh']],
    ['billingState', ['', 'XX', 'sp', 'São Paulo']],
    ['billingCity', ['', '   ']],
    ['billingStreet', ['', '   ']],
    ['billingNumber', ['', '   ']],
  ])('%s', (name, values) => {
    for (const value of values) {
      expect(refused(name, value), value).toEqual([name]);
    }
  });

  it('every problem at once, in the order of the screen, and none repeats what was typed', () => {
    const empty = Object.fromEntries(Object.keys(FIELDS).map((name) => [name, '<x>@']));
    const problems = cardholderProblems({
      ...empty,
      billingCity: '',
      billingStreet: '',
      billingNumber: '',
    });
    expect(Object.keys(problems)).toEqual(['cardHolder', ...CARDHOLDER_FIELDS]);
    expect(Object.values(problems).join(' ')).not.toContain('<x>@');
  });

  it('answers a long hostile text at once', () => {
    const started = performance.now();
    for (const piece of ['a@a.', 'a.', '@', ' a', '5', "'"]) {
      const text = piece.repeat(200_000);
      cardholderProblems(Object.fromEntries(Object.keys(FIELDS).map((name) => [name, text])));
      formatPhone(text);
      formatPostalCode(text);
    }
    expect(performance.now() - started).toBeLessThan(2000);
  });
});

it('offers the 27 states once each, by name', () => {
  const names = STATES.map(([, name]) => name);
  expect(new Set(STATES.map(([code]) => code)).size).toBe(27);
  expect(names).toEqual([...names].sort((a, b) => a.localeCompare(b, 'pt-BR')));
});

describe('what is typed', () => {
  it.each([
    ['1', '1'],
    ['11', '11'],
    ['119', '(11) 9'],
    ['1198765', '(11) 98765'],
    ['11987654', '(11) 98765-4'],
    ['11987654321', '(11) 98765-4321'],
    ['551198765432', '(55) 11987-65432'],
    ['5511987654321', '(11) 98765-4321'],
  ])('a phone: %s', (typed, shown) => {
    expect(formatPhone(typed)).toBe(shown);
    expect(formatPhone(shown)).toBe(shown);
  });

  it.each([
    ['01311', '01311'],
    ['013113', '01311-3'],
    ['01311300', '01311-300'],
  ])('a postal code: %s', (typed, shown) => {
    expect(formatPostalCode(typed)).toBe(shown);
  });

  it('can be erased to the end, one key at a time', () => {
    for (const [format, whole] of [
      [formatPhone, '(11) 98765-4321'],
      [formatPostalCode, '01311-300'],
    ]) {
      let text = whole;
      for (let keys = 0; text !== '' && keys < 40; keys += 1) {
        const before = text;
        text = format(text.slice(0, -1));
        expect(text.length).toBeLessThan(before.length);
      }
      expect(text).toBe('');
    }
  });
});
