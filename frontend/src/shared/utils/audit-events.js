/**
 * Os eventos da trilha de auditoria, na língua da pessoa.
 *
 * A trilha registra o que aconteceu com um vocabulário fechado (docs/architecture/AUDIT.md, seção
 * 6): a ação (`project.archived`), quem a fez e o identificador daquilo em que foi feita. Ela não
 * guarda nome de projeto, de tarefa nem de pessoa convidada, de propósito, então nada aqui finge
 * saber um: um evento é "arquivou um projeto", e o projeto está a um clique.
 *
 * As frases são o predicado de quem agiu ("Ana Souza" + "arquivou um projeto"), e nenhuma supõe o
 * gênero de uma pessoa.
 */
import { isResourceId } from './identifiers.js';
import { describeRole } from './roles.js';

/**
 * @typedef {object} AuditActor quem fez o que um registro conta
 * @property {'IDENTITY' | 'PLATFORM_OPERATOR' | 'SYSTEM'} kind `SYSTEM` é a própria plataforma,
 *   agindo sem que alguém tenha pedido naquele momento
 * @property {string | null} identityId a pessoa; null para `SYSTEM`
 * @property {string | null} currentDisplayName o nome que a pessoa tem hoje, quando a aplicação
 *   conhece um
 */

/**
 * @typedef {object} AuditEvent
 * @property {string} id identificador do evento
 * @property {string} occurredAt instante em que aconteceu
 * @property {string} action o que aconteceu, do catálogo fechado do backend
 * @property {string} resourceType em que foi feito: `project`, `task`, `membership`...
 * @property {string} resourceId o identificador disso; para um participante, `<projeto>:<pessoa>`
 * @property {AuditActor} actor quem fez
 * @property {string | null} previousRole o papel anterior, só em uma mudança de papel
 * @property {string | null} newRole o papel novo, só em uma mudança de papel
 */

/** O que cada ação diz sobre quem a fez. Um teste compara as chaves com o contrato. */
const ACTIONS = {
  'organization.provisioned': 'criou a organização',
  'organization.renamed': 'alterou o nome da organização',
  'organization.suspended': 'suspendeu a organização',
  'organization.reactivated': 'reativou a organização',
  'membership.role_changed': 'alterou o papel de uma pessoa',
  'membership.removed': 'removeu uma pessoa da organização',
  'invitation.created': 'convidou uma pessoa',
  'invitation.revoked': 'revogou um convite',
  // Quem fez é quem mudou o papel de quem convidou, ou o removeu; a revogação veio em seguida.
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
  // Ninguém da organização faz isto: a plataforma faz, quando um pagamento é confirmado. A trilha
  // diz que o plano começou, e nada sobre o pagamento.
  'subscription.activated': 'ativou o plano PRO',
  // Os dias comprados acabaram. Também não é ninguém que faz: a plataforma registra.
  'subscription.expired': 'encerrou o plano PRO no fim do período',
  // A equipe que opera a plataforma faz isto, quando o dinheiro do plano voltou. Nem isso é dito
  // aqui, porque um ADMIN também lê: a equipe conta ao proprietário.
  'subscription.suspended': 'interrompeu o plano PRO',
};

/** O que a mesma ação diz quando a pessoa que a sofreu é a que a fez. */
const OWN_ACTS = {
  'membership.removed': 'saiu da organização',
  'project.member_assigned': 'entrou em um projeto',
  'project.member_unassigned': 'saiu de um projeto',
};

/** As ações para as quais a interface tem palavras, como o backend as nomeia. */
export const KNOWN_ACTIONS = Object.keys(ACTIONS);

/**
 * O que aconteceu, como o predicado de quem fez.
 *
 * @param {AuditEvent} event
 * @returns {string} uma ação que entrou no backend antes de a interface aprender o nome dela é dita
 *   como desconhecida, nunca mostrada pelo código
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
 * Se a pessoa em que a ação foi feita é a que a fez.
 *
 * O identificador de uma membership é o da pessoa; o de um participante termina com ele, depois do
 * projeto (`<projeto>:<pessoa>`).
 */
function isOwnAct({ actor, resourceId }) {
  return (
    typeof actor?.identityId === 'string' &&
    typeof resourceId === 'string' &&
    resourceId.split(':').at(-1) === actor.identityId
  );
}

/**
 * O nome de uma pessoa que um registro cita.
 *
 * @param {{ identityId?: unknown, currentDisplayName?: unknown } | null | undefined} person
 * @param {string} unidentified o que dizer quando o registro não traz nem o identificador
 * @returns {string} o nome atual; o final do identificador para quem saiu da organização ou não tem
 *   nome, para que duas pessoas assim se distingam
 */
export function personName(person, unidentified) {
  const name =
    typeof person?.currentDisplayName === 'string' ? person.currentDisplayName.trim() : '';
  if (name) {
    return name;
  }
  const identityId = typeof person?.identityId === 'string' ? person.identityId : '';
  return identityId ? `Pessoa (final ${identityId.slice(-4)})` : unidentified;
}

/**
 * Quem fez.
 *
 * @param {{ actor?: AuditActor }} event
 * @param {string} [signedInIdentityId] a pessoa que olha a tela, chamada de "Você"
 * @returns {string} o nome atual, ou o final do identificador ({@link personName})
 */
export function actorName({ actor }, signedInIdentityId) {
  if (actor?.kind === 'PLATFORM_OPERATOR') {
    return 'A equipe que opera o Nexus';
  }
  if (actor?.kind === 'SYSTEM') {
    return 'O Nexus';
  }
  if (actor?.identityId && actor.identityId === signedInIdentityId) {
    return 'Você';
  }
  return personName(actor, 'Pessoa não identificada');
}

/**
 * O projeto de que um evento trata, quando o evento nomeia um.
 *
 * Um evento de tarefa nomeia a tarefa e não o projeto dela, então não leva a lugar nenhum.
 *
 * @param {AuditEvent} event
 * @returns {string | null} um identificador com a forma de um, ou null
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
