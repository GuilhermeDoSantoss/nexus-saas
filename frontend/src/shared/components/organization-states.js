/**
 * Os dois estados que toda página de uma organização compartilha quando ela mesma não pode ser
 * mostrada: está suspensa, ou o endereço não nomeia nenhuma que a pessoa possa ver.
 *
 * Uma definição só, para o texto ser o mesmo em todas as páginas e, acima de tudo, para nenhuma
 * distinguir "não existe" de "não é sua": um identificador digitado à mão não pode descobrir nada.
 */
import { CirclePause, SearchX } from 'lucide';
import { el } from '../utils/dom.js';
import { organizationsLink } from './app-page.js';
import { emptyState } from './empty-state.js';

/** A recusa de uma organização suspensa (docs/api/ERROR_CATALOG.md). */
export const SUSPENDED_CODE = 'tenant.suspended';

/** A recusa de uma organização que não existe para quem pergunta (sem membership ativa). */
const NOT_FOUND_CODE = 'tenant.not_found';

/**
 * A recusa de um identificador que o backend não reconhece como tal; mostrada exatamente como "não
 * encontrada".
 */
const INVALID_IDENTIFIER_CODE = 'tenant.invalid_identifier';

/**
 * Diz se uma requisição que falhou quer dizer que a organização não existe para esta pessoa.
 *
 * Decidido pelo código, e nunca só pelo status: dentro de uma organização, um `404` também é como
 * se recusa um membro, um convite ou um projeto que não existe mais, e nenhum desses quer dizer que
 * a organização não exista. Tomar qualquer `404` pela organização trocaria uma página inteira por
 * "não encontrada" porque outra pessoa removeu um item de uma lista.
 *
 * @param {unknown} error o que a requisição lançou
 * @returns {boolean} true para a recusa da própria organização e para um identificador recusado
 */
export function isOrganizationNotFound(error) {
  const { code } = /** @type {{ code?: unknown }} */ (error ?? {});
  return code === NOT_FOUND_CODE || code === INVALID_IDENTIFIER_CODE;
}

/**
 * O estado de uma organização suspensa.
 *
 * O nome vem da lista da própria pessoa, em que uma organização suspensa ainda aparece; a recusa
 * não traz nada sobre ela.
 *
 * É um alerta, e não um estado vazio comum: a página pode estar aberta quando a suspensão chega, e
 * quem usa leitor de tela precisa saber na hora por que o conteúdo saiu.
 *
 * @param {import('../api/organizations-api.js').MyOrganization | undefined} listed o item da lista
 *   da pessoa para esta organização, quando há um
 * @returns {Node[]} o que a página mostra, com o título como título principal
 */
export function organizationSuspended(listed) {
  const title = listed ? `${listed.name} está suspensa` : 'Esta organização está suspensa';
  return [
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body', attrs: { role: 'alert' } }, [
        emptyState({
          iconNode: CirclePause,
          title,
          description: [
            'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão. Nada pode ser consultado ou alterado até a reativação.',
            // Dito de um modo verdadeiro para todos os papéis: o proprietário que lê isto é "quem
            // administra", e quem pode levantar a suspensão é o operador da plataforma, e não alguém
            // da organização (docs/operations/runbooks/organization-suspension.md).
            'Só a equipe que opera o Nexus suspende e reativa uma organização: quem administra esta pode pedir a ela o motivo e a reativação.',
          ],
          actions: [organizationsLink()],
          headingLevel: 1,
          attention: true,
        }),
      ]),
    ]),
  ];
}

/**
 * O estado de um endereço que não nomeia nenhuma organização que esta pessoa possa ver.
 *
 * @returns {Node[]} o que a página mostra, com o título como título principal
 */
export function organizationNotFound() {
  return [
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: SearchX,
          title: 'Não encontramos esta organização',
          description:
            'O endereço pode estar incompleto, ou você não participa dela. Se alguém convidou você, abra o link do convite.',
          actions: [organizationsLink()],
          headingLevel: 1,
        }),
      ]),
    ]),
  ];
}
