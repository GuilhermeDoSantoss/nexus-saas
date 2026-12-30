/**
 * The events of the audit trail, in the person's language.
 *
 * The trail records what happened with a closed vocabulary (docs/architecture/AUDIT.md, section
 * 6): the action (`project.archived`), who did it, and the identifier of what it was done to. It
 * keeps no name of a project, of a task or of an invited person, on purpose, so nothing here
 * pretends to know one: an event is "arquivou um projeto", and the project is one click away.
 *
 * The sentences are the predicate of whoever acted ("Ana Souza" + "arquivou um projeto"), and none
 * of them supposes the gender of a person.
 */
import { isResourceId } from './identifiers.js';
import { describeRole } from './roles.js';

/**
 * @typedef {object} AuditEvent
 * @property {string} id identifier of the event
 * @property {string} occurredAt instant it happened
 * @property {string} action what happened, from the closed catalog of the backend
 * @property {string} resourceType what it was done to: `project`, `task`, `membership`...
 * @property {string} resourceId its identifier; for a participant, `<project>:<person>`
 * @property {{ kind: 'IDENTITY' | 'PLATFORM_OPERATOR' | 'SYSTEM', identityId: string | null, currentDisplayName: string | null }} actor
 *   who did it, with the name the person has now, when the application knows one; `SYSTEM` is the
 *   platform itself, acting without anybody asking at that moment
 * @property {string | null} previousRole the role before, only for a change of role
 * @property {string | null} newRole the role after, only for a change of role
 */

/** What each action says about whoever did it. A test compares the keys with the contract. */
const ACTIONS = {
  'organization.provisioned': 'criou a organização',
  'organization.renamed': 'alterou o nome da organização',
  'organization.suspended': 'suspendeu a organização',
  'organization.reactivated': 'reativou a organização',
  'membership.role_changed': 'alterou o papel de uma pessoa',
  'membership.removed': 'removeu uma pessoa da organização',
  'invitation.created': 'convidou uma pessoa',
  'invitation.revoked': 'revogou um convite',
  // The author is who changed the role of the inviter, or removed them; the revocation followed.
  'invitation.revoked_on_authority_loss':
    'fez um convite ser revogado: quem o criou deixou de poder concedê-lo',
  'invitation.accepted': 'aceitou um convite e entrou na organização',
  'project.created': 'criou um projeto',
  'project.updated': 'editou um projeto',
  'project.archived': 'arquivou um projeto',
  'project.member_assigned': 'adicionou uma pessoa a um projeto',
  'project.member_unassigned': 'retirou uma pessoa de um projeto',
  'task.created': 'criou uma tarefa',
  'task.updated': 'editou uma tarefa',
  'task.status_changed': 'mudou a situação de uma tarefa',
  'task.completed': 'concluiu uma tarefa',
  'task.canceled': 'cancelou uma tarefa',
  'task.reopened': 'reabriu uma tarefa',
  'task.assigned': 'definiu a pessoa responsável por uma tarefa',
  'task.unassigned': 'deixou uma tarefa sem responsável',
  // Nobody of the organization does this: the platform does, when a payment is confirmed. The
  // trail says that the plan began, and nothing about the payment.
  'subscription.activated': 'ativou o plano PRO',
  // The days that were bought are over. Nobody does this either: the platform writes it down.
  'subscription.expired': 'encerrou o plano PRO no fim do período',
  // The team that operates the platform does this, when the money of the plan went back. Not even
  // that is said here, because an ADMIN reads this too: the team tells the owner.
  'subscription.suspended': 'interrompeu o plano PRO',
};

/** What the same action says when the person it was done to is the one who did it. */
const OWN_ACTS = {
  'membership.removed': 'saiu da organização',
  'project.member_assigned': 'entrou em um projeto',
  'project.member_unassigned': 'saiu de um projeto',
};

/** The actions the interface has words for, as the backend names them. */
export const KNOWN_ACTIONS = Object.keys(ACTIONS);

/**
 * What happened, as the predicate of whoever did it.
 *
 * @param {AuditEvent} event
 * @returns {string} an action added to the backend before the interface learned its name is said
 *   to be unknown, never shown as its code
 */
export function describeAction(event) {
  if (Object.hasOwn(OWN_ACTS, event.action) && isOwnAct(event)) {
    return OWN_ACTS[/** @type {keyof typeof OWN_ACTS} */ (event.action)];
  }
  if (event.action === 'membership.role_changed' && event.previousRole && event.newRole) {
    const change = `de ${describeRole(event.previousRole).label} para ${describeRole(event.newRole).label}`;
    return isOwnAct(event)
      ? `alterou o próprio papel, ${change}`
      : `alterou o papel de uma pessoa, ${change}`;
  }
  return Object.hasOwn(ACTIONS, event.action)
    ? ACTIONS[/** @type {keyof typeof ACTIONS} */ (event.action)]
    : 'fez uma ação que esta tela ainda não sabe descrever';
}

/**
 * Whether the person an event was done to is the one who did it.
 *
 * The identifier of a membership is the person's; the one of a participant ends with it, after
 * the project (`<project>:<person>`).
 */
function isOwnAct({ actor, resourceId }) {
  return (
    typeof actor?.identityId === 'string' &&
    typeof resourceId === 'string' &&
    resourceId.split(':').at(-1) === actor.identityId
  );
}

/**
 * Who did it.
 *
 * @param {AuditEvent} event
 * @param {string} [signedInIdentityId] the person looking at the screen, called "Você"
 * @returns {string} the current name; the end of the identifier for somebody who left the
 *   organization or has no name, so that two of them are told apart
 */
export function actorName({ actor }, signedInIdentityId) {
  if (actor?.kind === 'PLATFORM_OPERATOR') {
    return 'A equipe que opera o Nexus';
  }
  if (actor?.kind === 'SYSTEM') {
    return 'O Nexus';
  }
  const identityId = typeof actor?.identityId === 'string' ? actor.identityId : '';
  if (identityId && identityId === signedInIdentityId) {
    return 'Você';
  }
  const name = typeof actor?.currentDisplayName === 'string' ? actor.currentDisplayName.trim() : '';
  if (name) {
    return name;
  }
  return identityId ? `Pessoa (final ${identityId.slice(-4)})` : 'Pessoa não identificada';
}

/**
 * The project an event is about, when the event names one.
 *
 * An event of a task names the task and not its project, so it leads nowhere.
 *
 * @param {AuditEvent} event
 * @returns {string | null} an identifier with the form of one, or null
 */
export function projectOf({ resourceType, resourceId }) {
  if (typeof resourceId !== 'string') {
    return null;
  }
  const candidate =
    resourceType === 'project'
      ? resourceId
      : resourceType === 'project_member'
        ? resourceId.split(':')[0]
        : '';
  return isResourceId(candidate) ? candidate : null;
}
