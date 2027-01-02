/**
 * Estado vazio: o que uma lista, um painel ou uma página mostra quando não há nada nele.
 *
 * Uma área vazia precisa dizer por que está vazia e o que a pessoa pode fazer em seguida; um espaço
 * em branco parece uma falha de carregamento. Ele nunca imita dados: nenhuma linha de amostra,
 * nenhum número de enfeite.
 */
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * Cria um estado vazio.
 *
 * @param {object} options
 * @param {import('lucide').IconNode} options.iconNode o ícone que representa o conteúdo ausente
 * @param {string} options.title uma frase curta sobre a situação
 * @param {string | string[]} [options.description] o que ela significa e o que fazer em seguida, em
 *   um parágrafo ou em vários
 * @param {Array<Node>} [options.actions] os botões ou links oferecidos à pessoa
 * @param {1 | 2 | 3} [options.headingLevel] o nível do título na estrutura da página: 1 quando o
 *   estado vazio é tudo o que a página tem a mostrar, e por isso o título principal dela; 2 logo
 *   abaixo do título principal; 3 dentro de uma seção que tem o próprio; por padrão, 3
 * @param {boolean} [options.attention] true quando a área está vazia por uma restrição, e não por
 *   falta de conteúdo: o ícone usa as cores de atenção
 * @returns {HTMLElement} o bloco, para ser posto onde estaria o conteúdo
 */
export function emptyState({
  iconNode,
  title,
  description,
  actions = [],
  headingLevel = 3,
  attention = false,
}) {
  const className = `nx-empty-state${attention ? ' nx-empty-state--attention' : ''}`;
  const paragraphs = [description ?? []].flat();
  return el('div', { className }, [
    el('span', { className: 'nx-empty-state__icon' }, [
      icon(iconNode, { className: 'nx-icon--lg' }),
    ]),
    el(`h${headingLevel}`, { className: 'nx-empty-state__title', text: title }),
    ...paragraphs.map((text) => el('p', { className: 'nx-empty-state__description', text })),
    actions.length > 0 && el('div', { className: 'nx-empty-state__actions' }, actions),
  ]);
}
