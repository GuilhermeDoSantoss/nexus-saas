/**
 * Um item de uma lista de detalhes: o que o fato é, e o valor dele.
 *
 * Vai dentro de um `<dl class="nx-detail-list">`, cujo layout está em layout.css. O par é escrito
 * em um lugar só porque o `<div>` que o envolve importa duas vezes: é o que o layout alinha, e
 * mantém cada termo com o próprio valor para um leitor de tela.
 */
import { el } from '../utils/dom.js';

/**
 * Cria um item.
 *
 * @param {string} term o que o fato é
 * @param {Node | string | Array<Node | string | null | false>} value o valor; um texto é escrito
 *   como texto, porque pode ser algo que outra pessoa digitou
 * @param {{ className?: string }} [options] as classes de que o valor precisa além da comum
 * @returns {HTMLElement}
 */
export function detailItem(term, value, { className = '' } = {}) {
  return el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el(
      'dd',
      { className: ['nx-detail-list__value', className].filter(Boolean).join(' ') },
      [value].flat(),
    ),
  ]);
}
