/**
 * Construção segura do DOM: a propriedade que impede um texto fornecido por uma pessoa de virar
 * marcação.
 */
import { describe, expect, it } from 'vitest';
import { el, render } from '../../src/shared/utils/dom.js';

const PAYLOAD = '<img src=x onerror="window.pwned = true"><script>window.pwned = true</script>';

describe('el', () => {
  it('writes untrusted text as text, never as markup', () => {
    const node = el('p', { text: PAYLOAD });

    expect(node.children).toHaveLength(0);
    expect(node.textContent).toBe(PAYLOAD);
    expect(node.querySelector('img, script')).toBeNull();
  });

  it('writes a string child as a text node', () => {
    const node = el('p', {}, ['Olá, ', PAYLOAD]);

    expect(node.children).toHaveLength(0);
    expect(node.textContent).toBe(`Olá, ${PAYLOAD}`);
  });

  it('writes an untrusted attribute value as a value', () => {
    const node = el('a', { attrs: { title: '"><script>alert(1)</script>' } });

    expect(node.getAttribute('title')).toBe('"><script>alert(1)</script>');
    expect(node.children).toHaveLength(0);
  });

  it.each(['onclick', 'ONLOAD', 'onerror', 'style', 'srcdoc'])(
    'refuses the %s attribute',
    (name) => {
      expect(() => el('div', { attrs: { [name]: 'x' } })).toThrow(TypeError);
    },
  );

  it('writes true as an empty attribute and skips false, null and undefined', () => {
    const node = el('button', {
      attrs: { disabled: true, hidden: false, title: null, lang: undefined },
    });

    expect(node.getAttribute('disabled')).toBe('');
    expect(node.hasAttribute('hidden')).toBe(false);
    expect(node.hasAttribute('title')).toBe(false);
    expect(node.hasAttribute('lang')).toBe(false);
  });

  it('sets the class and skips empty children', () => {
    const child = el('span', { text: 'a' });
    const node = el('div', { className: 'nx-stack' }, [null, undefined, false, child]);

    expect(node.className).toBe('nx-stack');
    expect(Array.from(node.childNodes)).toEqual([child]);
  });

  it('writes the number zero as text instead of dropping it', () => {
    expect(el('span', { text: 0 }).textContent).toBe('0');
  });
});

describe('render', () => {
  it('replaces the previous content in one operation', () => {
    const target = el('div', {}, [el('p', { text: 'old' })]);

    render(target, el('p', { text: 'new' }), 'tail');

    expect(target.textContent).toBe('newtail');
    expect(target.children).toHaveLength(1);
  });

  it('skips empty values, so that no page ever shows the word "false"', () => {
    const target = el('div', {}, ['old']);

    render(target, null, 'kept', undefined, false);

    expect(target.textContent).toBe('kept');
    expect(target.childNodes).toHaveLength(1);
  });
});
