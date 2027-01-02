/**
 * O que se pode pedir à trilha de auditoria, na língua da pessoa: os tipos de item e, para cada um,
 * as ações registradas sobre ele.
 *
 * O backend mantém os dois como um vocabulário fechado (docs/architecture/AUDIT.md, seção 6): uma
 * ação pertence a exatamente um tipo. Os filtros são montados a partir desta tabela, e assim uma
 * tela nunca oferece um par que só pode não encontrar nada ("Convite" com "Projeto criado"). Um
 * teste a compara com o contrato, ação por ação.
 *
 * Estes são os nomes dos filtros. O que aconteceu, dito de quem o fez ("arquivou um projeto"), fica
 * em audit-events.js.
 */
import {
  BadgeCheck,
  Building2,
  CircleHelp,
  FolderKanban,
  ListChecks,
  Mail,
  User,
  UserPlus,
} from 'lucide';
import { isResourceId } from '../../shared/utils/identifiers.js';

/**
 * @typedef {object} ResourceType
 * @property {string} code o tipo como o backend o nomeia
 * @property {string} filter como o filtro o nomeia, no plural quando há vários deles
 * @property {string} label um deles, para o item de um evento
 * @property {string | null} history as palavras do link para todos os eventos de um deles; null
 *   quando ele não mostraria nada novo: a organização é uma só, e os poucos eventos do plano dela
 *   estão todos sob o filtro do tipo
 * @property {string} historyScope o que esses eventos cobrem, dito acima deles: um item de um tipo
 *   pode ter eventos relacionados sob outro
 * @property {import('lucide').IconNode} iconNode
 * @property {Record<string, string>} actions o nome de cada ação, pelo código
 */

/** @type {ResourceType[]} */
export const RESOURCE_TYPES = [
  {
    code: 'organization',
    filter: 'Organização',
    label: 'Organização',
    history: null,
    historyScope: '',
    iconNode: Building2,
    actions: {
      'organization.provisioned': 'Organização criada',
      'organization.renamed': 'Nome da organização alterado',
      'organization.suspended': 'Organização suspensa',
      'organization.reactivated': 'Organização reativada',
    },
  },
  {
    code: 'membership',
    filter: 'Membros',
    label: 'Membro',
    history: 'Histórico deste membro',
    historyScope:
      'São as mudanças de papel e a saída da organização. O que esta pessoa fez não aparece aqui.',
    iconNode: User,
    actions: {
      'membership.role_changed': 'Papel alterado',
      'membership.removed': 'Saída ou remoção da organização',
    },
  },
  {
    code: 'invitation',
    filter: 'Convites',
    label: 'Convite',
    history: 'Histórico deste convite',
    historyScope: 'São a criação do convite e o que foi feito dele.',
    iconNode: Mail,
    actions: {
      'invitation.created': 'Convite criado',
      'invitation.accepted': 'Convite aceito',
      'invitation.revoked': 'Convite revogado',
      'invitation.revoked_on_authority_loss': 'Convite revogado automaticamente',
    },
  },
  {
    code: 'project',
    filter: 'Projetos',
    label: 'Projeto',
    history: 'Histórico deste projeto',
    historyScope:
      'São a criação, as edições e o arquivamento. Os participantes e as tarefas têm eventos próprios.',
    iconNode: FolderKanban,
    actions: {
      'project.created': 'Projeto criado',
      'project.updated': 'Projeto editado',
      'project.archived': 'Projeto arquivado',
    },
  },
  {
    code: 'project_member',
    filter: 'Participantes de projetos',
    label: 'Participante',
    history: 'Histórico desta participação',
    historyScope: 'São as entradas e as saídas desta pessoa neste projeto.',
    iconNode: UserPlus,
    actions: {
      'project.member_assigned': 'Entrada em projeto',
      'project.member_unassigned': 'Saída de projeto',
    },
  },
  {
    code: 'task',
    filter: 'Tarefas',
    label: 'Tarefa',
    history: 'Histórico desta tarefa',
    historyScope: 'São a criação, as edições e as mudanças de situação e de responsável.',
    iconNode: ListChecks,
    actions: {
      'task.created': 'Tarefa criada',
      'task.updated': 'Tarefa editada',
      'task.status_changed': 'Situação da tarefa alterada',
      'task.completed': 'Tarefa concluída',
      'task.canceled': 'Tarefa cancelada',
      'task.reopened': 'Tarefa reaberta',
      'task.assigned': 'Responsável definido',
      'task.unassigned': 'Tarefa sem responsável',
    },
  },
  {
    code: 'subscription',
    filter: 'Plano',
    label: 'Plano',
    history: null,
    historyScope: '',
    iconNode: BadgeCheck,
    actions: {
      'subscription.activated': 'Plano PRO ativado',
      'subscription.expired': 'Plano PRO encerrado',
      'subscription.suspended': 'Plano PRO interrompido',
    },
  },
];

/** O ícone de um evento cujo tipo a interface ainda não sabe nomear. */
export const UNKNOWN_RESOURCE_ICON = CircleHelp;

/**
 * Um tipo, pelo código.
 *
 * @param {unknown} code o tipo como o backend o nomeia
 * @returns {ResourceType | null} null para um tipo que esta tabela não tem
 */
export function resourceTypeOf(code) {
  return RESOURCE_TYPES.find((type) => type.code === code) ?? null;
}

/**
 * O tipo a que uma ação pertence.
 *
 * @param {unknown} action a ação como o backend a nomeia
 * @returns {ResourceType | null} null para uma ação que esta tabela não tem
 */
export function resourceTypeOfAction(action) {
  return (
    RESOURCE_TYPES.find(
      ({ actions }) => typeof action === 'string' && Object.hasOwn(actions, action),
    ) ?? null
  );
}

/**
 * Diz se um valor tem a forma do identificador de um item de um tipo: `<projeto>:<pessoa>` para um
 * participante, um identificador só para todo o resto.
 *
 * @param {ResourceType} type
 * @param {unknown} value o que um endereço ou um evento forneceu
 * @returns {value is string}
 */
export function isItemOf(type, value) {
  if (typeof value !== 'string') {
    return false;
  }
  const parts = value.split(':');
  return parts.length === (type.code === 'project_member' ? 2 : 1) && parts.every(isResourceId);
}
