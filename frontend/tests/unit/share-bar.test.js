/**
 * The proportion bar: the widths add up to the whole, a part that exists is always visible, and
 * the list under the bar says everything the bar draws.
 */
import { describe, expect, it } from 'vitest';
import { shareBar, shareWidths } from '../../src/shared/components/share-bar.js';

const sum = (widths) => widths.reduce((total, width) => total + width, 0);

describe('shareWidths', () => {
  it('splits the bar in proportion to the values', () => {
    expect(shareWidths([1, 1, 2])).toEqual([25, 25, 50]);
  });

  it('gives the whole bar to the only part there is', () => {
    expect(shareWidths([0, 7, 0])).toEqual([0, 100, 0]);
  });

  it('draws nothing when there is nothing to split', () => {
    expect(shareWidths([0, 0])).toEqual([0, 0]);
  });

  it('never draws a part that exists too thin to be seen, nor lets the bar overflow', () => {
    const widths = shareWidths([1, 5000, 1, 3000]);

    expect(widths[0]).toBe(1.5);
    expect(widths[2]).toBe(1.5);
    expect(sum(widths)).toBeCloseTo(100, 10);
    // The parts that gave up the space keep their proportion to each other.
    expect(widths[1] / widths[3]).toBeCloseTo(5 / 3, 10);
  });
});

describe('shareBar', () => {
  const parts = [
    { label: 'Concluídas', value: 1, tone: 'done' },
    { label: 'Bloqueadas', value: 0, tone: 'blocked' },
    { label: 'A fazer', value: 3000, tone: 'waiting' },
  ];

  it('lists every part with its number, the ones that are zero too', () => {
    const [, list] = shareBar(parts);

    expect([...list.children].map((item) => item.textContent)).toEqual([
      'Concluídas1',
      'Bloqueadas0',
      'A fazer3.000',
    ]);
  });

  it('draws one shape per part that exists, side by side, in the color of its mark', () => {
    const [bar, list] = shareBar(parts);
    const shapes = [...bar.querySelectorAll('rect:not(.nx-share-bar__gap)')];

    expect(shapes.map((shape) => shape.getAttribute('class'))).toEqual([
      'nx-share--done',
      'nx-share--waiting',
    ]);
    expect(shapes.map((shape) => shape.getAttribute('x'))).toEqual(['0%', '1.5%']);
    expect(shapes.map((shape) => shape.getAttribute('width'))).toEqual(['1.5%', '98.5%']);
    expect(shapes.map((shape) => shape.textContent)).toEqual(['Concluídas: 1', 'A fazer: 3.000']);
    const marks = [...list.querySelectorAll('.nx-share-list__mark')];
    expect(marks.map((mark) => mark.classList.item(1))).toEqual([
      'nx-share--done',
      'nx-share--blocked',
      'nx-share--waiting',
    ]);
  });

  it('separates two parts, and only where one part follows another', () => {
    const [bar] = shareBar(parts);

    expect(bar.querySelectorAll('.nx-share-bar__gap')).toHaveLength(1);
    expect(bar.querySelector('.nx-share-bar__gap').getAttribute('x')).toBe('1.5%');
  });

  it('keeps the drawing out of what a screen reader reads: the list already says it', () => {
    const [bar, list] = shareBar(parts);

    expect(bar.querySelector('svg').getAttribute('aria-hidden')).toBe('true');
    expect(list.querySelector('.nx-share-list__mark').getAttribute('aria-hidden')).toBe('true');
  });

  it('carries no inline style, which the content security policy would block', () => {
    for (const node of shareBar(parts)) {
      expect(node.outerHTML).not.toMatch(/\sstyle=/);
    }
  });
});
