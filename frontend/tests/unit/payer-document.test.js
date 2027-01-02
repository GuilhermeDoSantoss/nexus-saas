/**
 * O documento de quem paga, conferido na página antes do envio. Os casos são os mesmos do backend
 * (PayerDocumentTest): uma página que aceitasse menos barraria quem pode comprar, e uma que
 * aceitasse mais só adiaria a recusa. Todos os números são sintéticos.
 */
import { describe, expect, it } from 'vitest';
import { readPayerDocument } from '../../src/features/checkout/payer-document.js';

describe('readPayerDocument', () => {
  it.each([
    ['12345678909', '12345678909'],
    ['123.456.789-09', '12345678909'],
    [' 123 456 789 09 ', '12345678909'],
    // Os dois dígitos verificadores são zero, o caso em que o resto da conta é menor do que dois.
    ['10000003700', '10000003700'],
    ['11222333000181', '11222333000181'],
    ['11.222.333/0001-81', '11222333000181'],
    // O CNPJ com letras, do exemplo publicado pela Receita Federal.
    ['12ABC34501DE35', '12ABC34501DE35'],
    ['12.abc.345/01de-35', '12ABC34501DE35'],
  ])('reads %j', (written, value) => {
    expect(readPayerDocument(written)).toBe(value);
  });

  it.each([
    '',
    '   ',
    // Só o segundo dígito verificador está errado, e depois só o primeiro.
    '12345678908',
    '12345678917',
    '11222333000180',
    '11222333000190',
    '12ABC34501DE34',
    // Um caractere só, do começo ao fim: a conta fecha, e nenhum foi emitido.
    '00000000000',
    '11111111111',
    '00000000000000',
    // Letra no lugar de um dígito verificador, ou em um CPF.
    '12ABC34501DEA5',
    '1234567890A',
    '1234567890',
    '123456789090',
    '1122233300018',
    '112223330001810',
    '١٢٣٤٥٦٧٨٩٠٩',
    '123456789_09',
    '12345678909;',
    `123.456.789-09${' '.repeat(19)}`,
    null,
    undefined,
  ])('refuses %j', (written) => {
    expect(readPayerDocument(written)).toBeNull();
  });
});
