/**
 * Os números que abrem uma página: uma célula por número, com o que ele conta e o que ele cobre.
 *
 * Compartilhado pela visão geral de uma organização e pela página do plano dela. Cada célula é um
 * termo e as descrições dele em uma lista de definições, e assim um leitor de tela liga o número ao
 * rótulo, em vez de ler números soltos. Um número que pede ação tem um sinal ao lado e uma nota que
 * diz qual é o problema: a cor sozinha nunca o diz.
 */
import { TriangleAlert } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * @typedef {object} Tile
 * @property {string} label o que é contado
 * @property {import('lucide').IconNode} iconNode o assunto do número, desenhado ao lado do rótulo
 * @property {number} value o número
 * @property {string} note o que o número cobre, ou o que ele significa
 * @property {boolean} [attention] true para um número que pede ação: é desenhado com um sinal de
 *   aviso, e a nota diz qual é o problema
 * @property {{ label: string, href: string }} [link] onde estão os itens contados
 */

/**
 * Uma contagem como a pessoa a escreve: "1.250".
 *
 * @param {number} count
 * @returns {string}
 */
export const formatCount = (count) => count.toLocaleString('pt-BR');

/** Um número, com o rótulo e a nota dele. */
function tile({ label, iconNode, value, note, attention, link }) {
  return el(
    'div',
    { className: `nx-stats__item${attention ? ' nx-stats__item--attention' : ''}` },
    [
      el('dt', { className: 'nx-stats__label' }, [
        label,
        el('span', { className: 'nx-stats__icon' }, [icon(iconNode)]),
      ]),
      el('dd', { className: 'nx-stats__value' }, [
        attention && icon(TriangleAlert, { className: 'nx-stats__sign' }),
        formatCount(value),
      ]),
      el('dd', { className: 'nx-stats__note', text: note }),
      link &&
        el('dd', { className: 'nx-stats__more' }, [
          el('a', { text: link.label, attrs: { href: link.href } }),
        ]),
    ],
  );
}

/**
 * As células de um cartão. O cartão que as contém precisa da classe `nx-stats-card`: a disposição
 * das células segue a largura dele (components.css).
 *
 * @param {Tile[]} tiles
 * @param {object} [options]
 * @param {boolean} [options.inset] true quando o cartão tem algo acima ou abaixo dos números: as
 *   células então são separadas disso por uma linha, e deixam os cantos do cartão em paz
 * @returns {HTMLElement}
 */
export function statTiles(tiles, { inset = false } = {}) {
  return el('dl', { className: `nx-stats${inset ? ' nx-stats--inset' : ''}` }, tiles.map(tile));
}
