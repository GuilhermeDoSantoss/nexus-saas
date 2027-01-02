/** A troca do esqueleto de uma página pelo conteúdo dela. */
import { describe, expect, it } from 'vitest';
import { showContent } from '../../src/shared/components/app-page.js';
import { el } from '../../src/shared/utils/dom.js';

describe('showContent', () => {
  it('replaces the skeleton, and only the content arrives with movement', () => {
    const content = el('div', { attrs: { 'aria-busy': 'true' } }, [el('p', { text: 'Esqueleto' })]);
    expect(content.classList.contains('nx-page-content')).toBe(false);

    showContent(content, el('h1', { text: 'Projetos' }), el('p', { text: 'Dois projetos.' }));

    expect([...content.children].map(({ textContent }) => textContent)).toEqual([
      'Projetos',
      'Dois projetos.',
    ]);
    expect(content.classList.contains('nx-page-content')).toBe(true);
    expect(content.hasAttribute('aria-busy')).toBe(false);
  });
});
