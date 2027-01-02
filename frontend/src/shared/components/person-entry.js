/**
 * Uma pessoa em uma lista de pessoas: os membros de uma organização, os participantes de um
 * projeto, quem pode ser adicionado a um.
 *
 * Toda lista escreve uma pessoa do mesmo jeito: o avatar, o nome, uma marca no item de quem está
 * olhando, uma linha de detalhes quando há uma e, no fim, o que a lista diz da pessoa ou se oferece
 * para fazer.
 */
import { el } from '../utils/dom.js';
import { avatar } from './avatar.js';

/**
 * Cria o item de uma pessoa.
 *
 * @param {object} options
 * @param {string} options.name o nome por que a pessoa é mostrada; pode vir da API e é inserido
 *   como texto
 * @param {string | null | undefined} options.knownName o nome de exibição da pessoa quando há um,
 *   para as iniciais do avatar: um substituto como "Pessoa (final 1a2b)" não tem nenhuma
 * @param {boolean} options.self se o item é o da pessoa conectada
 * @param {Node | null} [options.details] a linha abaixo do nome
 * @param {Array<Node | null | undefined | false>} [options.aside] o que vem no fim do item; o lugar
 *   fica de fora quando nada é dado
 * @returns {HTMLElement} o `<li>` do item
 */
export function personEntry({ name, knownName, self, details = null, aside = [] }) {
  const present = aside.filter(Boolean);
  return el('li', { className: 'nx-people__item' }, [
    avatar({ name: knownName }),
    el('div', { className: 'nx-people__body' }, [
      el('p', { className: 'nx-people__name' }, [
        el('span', { text: name }),
        self && el('span', { className: 'badge nx-badge nx-badge--primary', text: 'Você' }),
      ]),
      details,
    ]),
    present.length > 0 && el('div', { className: 'nx-people__aside' }, present),
  ]);
}
