/**
 * Os números que abrem uma página: cada um ligado ao rótulo dele, e um problema dito em palavras e
 * nunca só pela cor.
 */
import { ListTodo } from 'lucide';
import { describe, expect, it } from 'vitest';
import { formatCount, statTiles } from '../../src/shared/components/stat-tiles.js';

const TILE = { label: 'Em uso', iconNode: ListTodo, value: 1250, note: 'Na organização inteira' };

describe('statTiles', () => {
  it('writes each number as the description of its label', () => {
    const list = statTiles([TILE, { ...TILE, label: 'Limite', value: 5 }]);

    expect(list.tagName).toBe('DL');
    const [first, second] = list.children;
    expect([...first.children].map((child) => [child.tagName, child.textContent])).toEqual([
      ['DT', 'Em uso'],
      ['DD', '1.250'],
      ['DD', 'Na organização inteira'],
    ]);
    expect(second.querySelector('dt').textContent).toBe('Limite');
  });

  it('signs only the number that asks for action, with a drawing that says nothing aloud', () => {
    const [plain, asking] = statTiles([TILE, { ...TILE, attention: true }]).children;

    const signOf = (tile) => tile.querySelector('.nx-stats__value svg');

    expect(signOf(plain)).toBeNull();
    expect(plain.classList.contains('nx-stats__item--attention')).toBe(false);
    expect(signOf(asking).getAttribute('aria-hidden')).toBe('true');
    expect(asking.classList.contains('nx-stats__item--attention')).toBe(true);
  });

  it('draws what each number is about, and leaves the drawing out of what is read', () => {
    const [tile] = statTiles([TILE]).children;

    expect(tile.querySelector('dt svg').getAttribute('aria-hidden')).toBe('true');
    expect(tile.querySelector('dt').textContent).toBe('Em uso');
  });

  it('links to what was counted when there is where to go', () => {
    const link = { label: 'Ver projetos', href: '/projects' };
    const [without, linked] = statTiles([TILE, { ...TILE, link }]).children;

    expect(without.querySelector('a')).toBeNull();
    expect(linked.querySelector('a').getAttribute('href')).toBe('/projects');
    expect(linked.querySelector('a').textContent).toBe('Ver projetos');
  });

  it('is a band between other parts of the card only when asked to be', () => {
    expect(statTiles([TILE]).className).toBe('nx-stats');
    expect(statTiles([TILE], { inset: true }).className).toBe('nx-stats nx-stats--inset');
  });
});

describe('formatCount', () => {
  it('groups the thousands as the language does', () => {
    expect([formatCount(0), formatCount(999), formatCount(12000)]).toEqual(['0', '999', '12.000']);
  });
});
