/**
 * What the audit trail can be asked for, in the person's language: the types of item and, for
 * each, the actions that are recorded on it.
 *
 * The backend keeps both as a closed vocabulary (docs/architecture/AUDIT.md, section 6): an action
 * belongs to exactly one type. The filters are built from this table, so a screen never offers a
 * pair that can only find nothing ("Convite" with "Projeto criado"). A test compares it with the
 * contract, action by action.
 *
 * These are the names of the filters. What happened, said of whoever did it ("arquivou um
 * projeto"), is in audit-events.js.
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
 * @property {string} code the type as the backend names it
 * @property {string} filter how the filter names it, in the plural when there are many of them
 * @property {string} label one of them, for the entry of an event
 * @property {string | null} history the words of the link to every event of one of them; null when
 *   it would show nothing new: the organization is only one, and the few events of its plan are
 *   all under the filter of the type
 * @property {string} historyScope what those events cover, said above them: an item of one type
 *   may have related events under another
 * @property {import('lucide').IconNode} iconNode
 * @property {Record<string, string>} actions the name of each action, by its code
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

/** The icon of an event whose type the interface has no name for yet. */
export const UNKNOWN_RESOURCE_ICON = CircleHelp;

/**
 * A type by its code.
 *
 * @param {unknown} code the type as the backend names it
 * @returns {ResourceType | null} null for a type this table does not have
 */
export function resourceTypeOf(code) {
  return RESOURCE_TYPES.find((type) => type.code === code) ?? null;
}

/**
 * The type an action belongs to.
 *
 * @param {unknown} action the action as the backend names it
 * @returns {ResourceType | null} null for an action this table does not have
 */
export function resourceTypeOfAction(action) {
  return (
    RESOURCE_TYPES.find(
      ({ actions }) => typeof action === 'string' && Object.hasOwn(actions, action),
    ) ?? null
  );
}

/**
 * Whether a value has the form of the identifier of an item of a type: `<project>:<person>` for a
 * participant, one identifier for everything else.
 *
 * @param {ResourceType} type
 * @param {unknown} value what an address or an event supplied
 * @returns {value is string}
 */
export function isItemOf(type, value) {
  if (typeof value !== 'string') {
    return false;
  }
  const parts = value.split(':');
  return parts.length === (type.code === 'project_member' ? 2 : 1) && parts.every(isResourceId);
}
