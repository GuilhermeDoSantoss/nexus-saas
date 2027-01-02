/**
 * A linha de detalhes abaixo do nome de um item de uma lista: quando alguém entrou, quando um
 * projeto foi criado, quem emitiu um convite.
 *
 * Toda lista escreve essa linha do mesmo jeito: partes curtas separadas por um ponto médio que o
 * leitor de tela não lê, e toda data escrita para uma pessoa e guardada para uma máquina
 * (dates.js).
 */
import { dateElement } from '../utils/dates.js';
import { el } from '../utils/dom.js';

/**
 * Uma linha de texto secundário feita de partes separadas por um ponto médio; as ausentes ficam de
 * fora.
 *
 * @param {Array<Node | string | null | false>} parts
 * @returns {HTMLElement}
 */
export function metaLine(parts) {
  const present = parts.filter((part) => part !== null && part !== false);
  const children = present.flatMap((part, index) =>
    index === 0 ? [part] : [el('span', { text: ' · ', attrs: { 'aria-hidden': 'true' } }), part],
  );
  return el('p', { className: 'nx-meta-line' }, children);
}

/**
 * Uma data com as palavras que dizem o que ela é ("Entrou em 12 de jan. de 2027"), ou null.
 *
 * @param {string} prefix as palavras antes da data
 * @param {unknown} instant um instante ISO 8601, como a API o envia
 * @param {{ withTime?: boolean }} [options] `withTime` escreve também a hora (dates.js)
 * @returns {HTMLElement | null}
 */
export function dated(prefix, instant, options) {
  const date = dateElement(instant, options);
  return date && el('span', {}, [`${prefix} `, date]);
}
