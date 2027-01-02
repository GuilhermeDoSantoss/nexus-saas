/**
 * O QR Code desenhado na página. A prova é a leitura: o desenho é transformado em pontos e lido por
 * uma biblioteca independente da que o gerou. Um desenho bonito que nenhum banco lê não serviria.
 */
import jsQR from 'jsqr';
import { describe, expect, it } from 'vitest';
import { qrCode } from '../../src/features/checkout/pix-qr-code.js';

/** Um código no formato que o provedor devolve, com valores inventados: não pode ser pago. */
const CODE =
  '00020101021226850014br.gov.bcb.pix2563example.invalid/pix/v2/00000000-0000-4000-8000-0000000000005204899953039865802BR5913Nexus Exemplo6009SAO PAULO62070503***63040000';

/** Pontos por módulo na leitura. */
const SCALE = 4;

/** Transforma o desenho em pontos, só com as instruções que ele usa (`M x y h n v 1 h -n z`). */
function pixelsOf(svg) {
  const size = Number(svg.getAttribute('viewBox').split(' ')[2]);
  const width = size * SCALE;
  const pixels = new Uint8ClampedArray(width * width * 4).fill(255);
  const drawn = svg.querySelector('path').getAttribute('d');
  for (const [, x, y, length] of drawn.matchAll(/M(\d+) (\d+)h(\d+)v1h-\d+z/g)) {
    for (let row = Number(y) * SCALE; row < (Number(y) + 1) * SCALE; row += 1) {
      for (let col = Number(x) * SCALE; col < (Number(x) + Number(length)) * SCALE; col += 1) {
        pixels.fill(0, (row * width + col) * 4, (row * width + col) * 4 + 3);
      }
    }
  }
  return { pixels, width };
}

describe('qrCode', () => {
  it.each([CODE, `${CODE}${'x'.repeat(300)}`, 'PIX SIMULADO Aprovação: não pode ser pago'])(
    'is read back as the text it was made from: %#',
    (text) => {
      const { pixels, width } = pixelsOf(qrCode(text, { label: 'QR Code do Pix' }));

      expect(jsQR(pixels, width, width)?.data).toBe(text);
    },
  );

  it('keeps the clear margin a reader needs around the drawing', () => {
    const svg = qrCode(CODE, { label: 'QR Code do Pix' });
    const size = Number(svg.getAttribute('viewBox').split(' ')[2]);
    const starts = [
      ...svg
        .querySelector('path')
        .getAttribute('d')
        .matchAll(/M(\d+) (\d+)h(\d+)/g),
    ].map(([, x, y, length]) => [Number(x), Number(y), Number(x) + Number(length)]);

    expect(Math.min(...starts.map(([x]) => x))).toBe(4);
    expect(Math.min(...starts.map(([, y]) => y))).toBe(4);
    expect(Math.max(...starts.map(([, , end]) => end))).toBe(size - 4);
  });

  it('is an image with a name, and says nothing of the code in it', () => {
    const svg = qrCode(CODE, { label: 'QR Code do Pix' });

    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe('QR Code do Pix');
    expect(svg.outerHTML).not.toContain('br.gov.bcb');
  });
});
