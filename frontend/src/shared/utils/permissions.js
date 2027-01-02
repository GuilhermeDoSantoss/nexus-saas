/**
 * O que a interface oferece a cada papel, para as pessoas, os projetos e as tarefas de uma
 * organização.
 *
 * Isto é uma cópia, para a tela, de regras que pertencem ao backend (a matriz de permissões em
 * docs/product/ACCESS_CONTROL_MATRIX.md, aplicada pelo módulo `access`). Existe para que ninguém
 * veja um botão que só pode ser recusado, e para que uma página que um papel não lê não seja pedida
 * só para desenhar a recusa.
 *
 * Ela não concede nada. Toda requisição é julgada de novo pelo backend com o papel que a pessoa tem
 * naquele momento, que pode não ser mais o de quando a página abriu: um botão oferecido aqui ainda
 * pode ser recusado, e as telas tratam essa recusa. Uma regra errada aqui mostra ou esconde um
 * controle; não abre nada.
 *
 * As regras:
 *
 *   lista de membros      proprietário, administrador, gestor
 *   mudar papel, remover  proprietário, qualquer pessoa; administrador, quem não é proprietário
 *   papéis concedidos     proprietário, qualquer um; administrador, todos menos proprietário
 *   convites              proprietário e administrador listam e criam; um administrador não cria
 *                         nem revoga convite para o papel de proprietário
 *   ler projetos          todos os papéis. Proprietário e administrador leem todos; os outros,
 *                         os de que participam. Quais são é a resposta do backend, nunca decidida
 *                         aqui
 *   criar um projeto      proprietário, administrador, gestor
 *   editar e arquivar um  proprietário e administrador, qualquer projeto; gestor, os de que
 *   projeto, gerenciar    participa, que são os únicos que um gestor recebe
 *   os participantes
 *   criar, editar e       os papéis que gerenciam o projeto; uma tarefa só é atribuída a um
 *   atribuir uma tarefa   participante que não é leitor, o que o backend decide
 *   ler o histórico de    os papéis que gerenciam o projeto
 *   um projeto
 *   mudar a situação de   os papéis que gerenciam o projeto, em qualquer tarefa; membro, nas
 *   uma tarefa            tarefas atribuídas a ele, e nada mais nelas; leitor, nunca
 *   nomes das pessoas     todos os papéis menos leitor (a lista de colaboradores)
 *   contratar o plano e   proprietário
 *   ver os pagamentos
 *   ler a trilha de       proprietário e administrador
 *   auditoria
 *   página de             proprietário e administrador. Os dados dela são legíveis por todo
 *   configurações         papel, e a visão geral os mostra: a página é para quem administra
 *   mudar o nome da       proprietário
 *   organização
 */
import { ROLE_CODES } from './roles.js';

/** @typedef {import('./roles.js').RoleCode} RoleCode */

/** Papéis que veem a lista administrativa de membros (papel, situação e datas). */
const MEMBER_LIST_ROLES = new Set(['OWNER', 'ADMIN', 'MANAGER']);

/**
 * Papéis que mudam papéis, removem membros, trabalham com convites, abrem as configurações e leem
 * todos os projetos e a trilha de auditoria.
 */
const ADMINISTRATION_ROLES = new Set(['OWNER', 'ADMIN']);

/** Papéis que criam projetos e gerenciam os que podem ler. */
const PROJECT_MANAGEMENT_ROLES = new Set(['OWNER', 'ADMIN', 'MANAGER']);

/**
 * Se a lista de membros é oferecida a um papel.
 *
 * @param {unknown} role o papel da pessoa na organização, como a API o nomeia
 * @returns {boolean}
 */
export function canListMembers(role) {
  return MEMBER_LIST_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se os convites são oferecidos a um papel: a lista, a criação e a revogação.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canManageInvitations(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Os papéis que uma pessoa pode dar a outra, por convite ou por mudança de papel.
 *
 * @param {unknown} actorRole o papel de quem age
 * @returns {RoleCode[]} da autoridade mais ampla à mais estreita; vazio para um papel que não
 *   concede nenhum
 */
export function grantableRoles(actorRole) {
  if (actorRole === 'OWNER') {
    return [...ROLE_CODES];
  }
  if (actorRole === 'ADMIN') {
    return ROLE_CODES.filter((role) => role !== 'OWNER');
  }
  return [];
}

/**
 * Se a mudança de papel e a remoção de um membro são oferecidas a uma pessoa.
 *
 * @param {unknown} actorRole o papel de quem age
 * @param {unknown} targetRole o papel que o membro tem agora
 * @returns {boolean}
 */
export function canAdministerMember(actorRole, targetRole) {
  return actorRole === 'OWNER' || (actorRole === 'ADMIN' && targetRole !== 'OWNER');
}

/**
 * Se a revogação de um convite é oferecida a uma pessoa.
 *
 * @param {unknown} actorRole o papel de quem age
 * @param {unknown} invitationRole o papel que o convite concede
 * @returns {boolean}
 */
export function canRevokeInvitation(actorRole, invitationRole) {
  // A mesma condição de um membro: o que um administrador não pode tocar é o proprietário.
  return canAdministerMember(actorRole, invitationRole);
}

/**
 * Se a criação de um projeto é oferecida a um papel.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canCreateProject(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se as mudanças em um projeto que o papel lê são oferecidas a ele: o nome e a descrição, o
 * arquivamento e os participantes.
 *
 * Um gestor gerencia só os projetos de que participa, e esses são os únicos que a API lhe responde:
 * um projeto na tela é um a que esta regra se aplica. Retirado dele nesse meio tempo, o gestor é
 * recusado como qualquer pessoa, e a página trata a recusa.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canManageProject(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se um papel recebe o histórico de um projeto que ele lê: quando foi criado, o que mudou e por
 * quem.
 *
 * Os mesmos papéis que gerenciam o projeto, com uma permissão própria na matriz. Um membro ou um
 * leitor é recusado, participe ou não do projeto.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canReadProjectHistory(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se a criação, a edição e a atribuição das tarefas de um projeto que o papel lê são oferecidas a
 * ele.
 *
 * Os mesmos papéis que gerenciam o projeto, com uma permissão própria na matriz.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canManageTasks(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se a mudança de situação de uma tarefa é oferecida a uma pessoa.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @param {boolean} assigned se a tarefa está atribuída a essa pessoa
 * @returns {boolean}
 */
export function canChangeTaskStatus(role, assigned) {
  return canManageTasks(role) || (role === 'MEMBER' && assigned);
}

/**
 * Se um papel recebe os nomes das pessoas da organização (a lista de colaboradores), que é onde um
 * projeto encontra o nome de um participante.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canListCollaborators(role) {
  return ROLE_CODES.includes(/** @type {RoleCode} */ (role)) && role !== 'VIEWER';
}

/**
 * Se um papel recebe todos os projetos da organização, e não só os de que a pessoa participa.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function readsAllProjects(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se um papel recebe a trilha de auditoria da organização: quem fez o quê, e quando.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canReadAudit(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se as configurações da organização são oferecidas a um papel.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canOpenSettings(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Se a mudança do nome da organização é oferecida a um papel: só um proprietário a faz.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canRenameOrganization(role) {
  return role === 'OWNER';
}

/**
 * Se um papel vê o caminho para contratar um plano: só um proprietário contrata.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canContractPlan(role) {
  return role === 'OWNER';
}

/**
 * Se um papel vê os pagamentos da organização: tudo o que é financeiro é de quem é proprietário, e
 * um administrador não o recebe.
 *
 * @param {unknown} role o papel da pessoa na organização
 * @returns {boolean}
 */
export function canReadPayments(role) {
  return role === 'OWNER';
}
