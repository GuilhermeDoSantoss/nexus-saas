/**
 * O histórico de um projeto: quando foi criado, o que mudou nele e por quem.
 *
 * A lista vem de `GET /projects/{id}/history` (projects-api.js), que lê a trilha de auditoria da
 * organização: cada registro foi gravado na mesma transação da mudança que descreve. A ordem é a do
 * que aconteceu, do mais antigo ao mais recente, então a criação abre a lista. O arquivamento nem
 * sempre a encerra: quem sai da organização depois dele sai também do projeto, e isso fica
 * registrado.
 *
 * O que a trilha não guarda não é inventado aqui:
 *
 * - uma edição não diz qual campo mudou nem o que havia antes: a trilha não guarda valores;
 * - quem cria um projeto participa dele desde o começo, sem um registro de entrada;
 * - os nomes são os que as pessoas têm hoje. Quem saiu da organização, ou nunca entrou com um nome,
 *   aparece pelo final do identificador, que ainda distingue duas pessoas.
 *
 * Só proprietário, administrador e gestor recebem o histórico (permissions.js); para os outros
 * papéis a página nem cria esta parte. O backend julga de novo a cada página lida.
 */
import { Archive, CircleHelp, FolderPlus, History, Pencil, UserMinus, UserPlus } from 'lucide';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { actorName, personName } from '../../shared/utils/audit-events.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { listProjectHistory } from './projects-api.js';

/** @typedef {import('./projects-api.js').ProjectHistoryEvent} ProjectHistoryEvent */

/**
 * O que cada ação diz sobre quem a fez, com o ícone dela. Um teste compara as chaves com o
 * contrato.
 *
 * `own` é a frase de quando a pessoa agiu sobre si mesma: "Bruno Lima saiu do projeto", e não
 * "Bruno Lima retirou Bruno Lima do projeto".
 *
 * @type {Record<string, { iconNode: import('lucide').IconNode, says: (person: string) => string,
 *   own?: string }>}
 */
const ACTIONS = {
  'project.created': { iconNode: FolderPlus, says: () => 'criou o projeto' },
  'project.updated': { iconNode: Pencil, says: () => 'editou o nome ou a descrição' },
  'project.member_assigned': {
    iconNode: UserPlus,
    says: (person) => `adicionou ${person} ao projeto`,
    own: 'entrou no projeto',
  },
  'project.member_unassigned': {
    iconNode: UserMinus,
    says: (person) => `retirou ${person} do projeto`,
    own: 'saiu do projeto',
  },
  'project.archived': { iconNode: Archive, says: () => 'arquivou o projeto' },
};

/** As ações para as quais a tela tem palavras, como o backend as nomeia. */
export const KNOWN_PROJECT_ACTIONS = Object.keys(ACTIONS);

/** A definição de uma ação, ou null para uma que o backend ganhou antes desta tela. */
const definitionOf = (action) =>
  Object.hasOwn(ACTIONS, action) ? ACTIONS[/** @type {string} */ (action)] : null;

/**
 * O que aconteceu, como o predicado de quem fez.
 *
 * @param {ProjectHistoryEvent} event
 * @param {string} [signedInIdentityId] a pessoa que olha a tela, chamada de "você"
 * @returns {string} uma ação que a tela não conhece é dita como desconhecida, nunca pelo código
 */
export function describeProjectEvent({ action, actor, member }, signedInIdentityId) {
  const definition = definitionOf(action);
  if (definition === null) {
    return 'fez uma mudança que esta tela ainda não sabe descrever';
  }
  const memberId = member?.identityId;
  if (definition.own && memberId && memberId === actor?.identityId) {
    return definition.own;
  }
  return definition.says(
    memberId && memberId === signedInIdentityId ? 'você' : personName(member, 'uma pessoa'),
  );
}

/**
 * Cria a lista do histórico.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão de quem
 *   entrou: os atos da própria pessoa são ditos como dela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que a lista pede à página
 * @param {string} context.projectId o projeto na tela
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 *   `open` inicia a lista, `refresh` lê de novo a página na tela, `cancel` abandona o que está em
 *   andamento
 */
export function createProjectHistory({ session, scope, page, projectId }) {
  /**
   * Desenha um registro. Os nomes são dados digitados por pessoas, escritos como texto.
   *
   * @param {ProjectHistoryEvent} event
   * @returns {HTMLElement}
   */
  function eventItem(event) {
    return el('li', { className: 'nx-people__item' }, [
      el('span', { className: 'nx-people__icon' }, [
        icon(definitionOf(event.action)?.iconNode ?? CircleHelp),
      ]),
      el('div', { className: 'nx-people__body' }, [
        el('p', { className: 'nx-activity__text' }, [
          el('strong', { text: actorName(event, session.identityId) }),
          ` ${describeProjectEvent(event, session.identityId)}`,
        ]),
        metaLine([dateElement(event.occurredAt, { withTime: true })]),
      ]),
    ]);
  }

  const events = pagedList({
    label: 'Histórico do projeto',
    loadingLabel: 'Carregando o histórico',
    className: 'nx-people nx-timeline',
    loadPage: (position) => listProjectHistory(scope, projectId, position),
    // Uma leitura pode ser o que descobre que o projeto ou a organização não está mais lá para esta
    // pessoa: a página então troca as suas partes por esse estado.
    onFailure: page.leavesPage,
    renderItem: eventItem,
    renderEmpty: () =>
      emptyState({
        iconNode: History,
        title: 'Nenhum registro ainda',
        description: 'O que mudar neste projeto aparece aqui.',
      }),
  });

  return {
    element: events.element,
    open: () => void events.open(),
    refresh: () => void events.refresh(),
    cancel: () => events.cancel(),
  };
}
