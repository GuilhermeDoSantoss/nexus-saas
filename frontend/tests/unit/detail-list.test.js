/**
 * Um item de uma lista de detalhes: um termo com o próprio valor, e o valor escrito como texto.
 */
import { describe, expect, it } from 'vitest';
import { detailItem } from '../../src/shared/components/detail-list.js';
import { el } from '../../src/shared/utils/dom.js';

describe('detailItem', () => {
  it('pairs a term with its value, in one group a description list accepts', () => {
    const item = detailItem('Validade', 'Sem prazo');

    expect(item.tagName).toBe('DIV');
    expect([...item.children].map((part) => [part.tagName, part.textContent])).toEqual([
      ['DT', 'Validade'],
      ['DD', 'Sem prazo'],
    ]);
  });

  it('takes a node, or several parts of which some may be missing', () => {
    const time = el('time', { text: '12 de jan.' });

    expect(detailItem('Início', time).querySelector('dd').firstChild).toBe(time);
    expect(detailItem('Prazo', [time, false, ' (atrasada)']).textContent).toBe(
      'Prazo12 de jan. (atrasada)',
    );
  });

  it('writes what somebody typed as text', () => {
    const item = detailItem('Nome', '<img src=x>');

    expect(item.querySelector('img')).toBeNull();
    expect(item.querySelector('dd').textContent).toBe('<img src=x>');
  });

  it('adds the classes of the value to the shared one', () => {
    const value = (options) => detailItem('Nome', 'Portal', options).querySelector('dd').className;

    expect(value()).toBe('nx-detail-list__value');
    expect(value({ className: 'nx-task-details__value' })).toBe(
      'nx-detail-list__value nx-task-details__value',
    );
  });
});
