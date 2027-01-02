/**
 * O que uma página de uma organização mostra a alguém cujo papel não a abre.
 *
 * A navegação não oferece a página a esse papel, então quem chega aqui digitou o endereço, seguiu
 * um link que alguém enviou, ou teve o papel mudado. É dito com clareza: de quem é a página, que
 * papel a pessoa tem, e o caminho de volta. Não é uma falha, e nada é pedido à API para descobrir
 * isso; o backend recusaria a requisição com o papel em vigor naquele momento.
 */
import { Lock } from 'lucide';
import { overviewAddress } from '../utils/app-routes.js';
import { el } from '../utils/dom.js';
import { describeRole } from '../utils/roles.js';
import { emptyState } from './empty-state.js';

/**
 * Cria o estado.
 *
 * @param {object} options
 * @param {import('../api/organizations-api.js').MyOrganization} options.organization a organização
 *   na tela, com o papel da pessoa nela
 * @param {string} options.title o que o papel não abre; o título principal da página
 * @param {string} options.whoHas de quem é a página, em uma frase
 * @returns {HTMLElement}
 */
export function roleWithoutAccess({ organization, title, whoHas }) {
  return el('div', { className: 'card' }, [
    el('div', { className: 'card-body' }, [
      emptyState({
        iconNode: Lock,
        title,
        description: `${whoHas} Seu papel aqui é ${describeRole(organization.role).label}.`,
        actions: [
          el('a', {
            className: 'btn btn-secondary',
            text: 'Voltar à visão geral',
            attrs: { href: overviewAddress(organization.id) },
          }),
        ],
        headingLevel: 1,
      }),
    ]),
  ]);
}
