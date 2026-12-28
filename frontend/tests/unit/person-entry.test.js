/**
 * The entry of a person in a list (src/shared/components/person-entry.js).
 */
import { describe, expect, it } from 'vitest';
import { personEntry } from '../../src/shared/components/person-entry.js';
import { el } from '../../src/shared/utils/dom.js';

describe('personEntry', () => {
  it('writes the name as text and draws the initials of the known name', () => {
    const entry = personEntry({ name: '<b>Ana</b> Souza', knownName: 'Ana Souza', self: false });

    expect(entry.localName).toBe('li');
    expect(entry.querySelector('.nx-people__name').textContent).toBe('<b>Ana</b> Souza');
    expect(entry.querySelector('b')).toBeNull();
    expect(entry.querySelector('.nx-avatar').getAttribute('data-initials')).toBe('AS');
  });

  it('draws no initials for a stand-in, which is not the name of anybody', () => {
    const entry = personEntry({ name: 'Pessoa (final 1a2b)', knownName: null, self: false });

    expect(entry.querySelector('.nx-avatar').hasAttribute('data-initials')).toBe(false);
  });

  it('marks the entry of the signed-in person, and no other', () => {
    const of = (self) => personEntry({ name: 'Ana', knownName: 'Ana', self }).textContent;

    expect(of(true)).toBe('AnaVocê');
    expect(of(false)).toBe('Ana');
  });

  it('puts the details under the name and the rest at the end, in order', () => {
    const entry = personEntry({
      name: 'Ana',
      knownName: 'Ana',
      self: false,
      details: el('p', { text: 'Participa desde ontem' }),
      aside: [el('span', { text: 'Gestor' }), false, el('button', { text: 'Remover' })],
    });

    expect(entry.querySelector('.nx-people__body').textContent).toBe('AnaParticipa desde ontem');
    const aside = entry.querySelector('.nx-people__aside');
    expect(Array.from(aside.children, (child) => child.textContent)).toEqual(['Gestor', 'Remover']);
  });

  it('leaves out the place at the end when there is nothing to put in it', () => {
    for (const aside of [undefined, [], [undefined], [null, false]]) {
      const entry = personEntry({ name: 'Ana', knownName: 'Ana', self: false, aside });

      expect(entry.querySelector('.nx-people__aside')).toBeNull();
    }
  });
});
