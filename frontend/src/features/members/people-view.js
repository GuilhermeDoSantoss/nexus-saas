/**
 * O que a lista de membros e a de convites têm em comum: como uma pessoa é nomeada, como um papel é
 * escrito, e com o que cada lista é criada.
 *
 * As duas são partes de uma página (members-page.js) e mudam uma à outra: remover ou rebaixar um
 * membro revoga convites. Por isso uma lista nunca se atualiza sozinha e nunca decide o que uma
 * falha significa para a página; ela avisa a página, pelo anfitrião que toda página de uma
 * organização tem (organization-page-host.js).
 */
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

/** @typedef {import('../../shared/api/organization-members.js').Member} Member */

/**
 * Com o que toda lista da página é criada.
 *
 * @typedef {object} PeopleContext
 * @property {import('../../shared/api/session-api.js').Session} session a sessão em uso
 * @property {import('../../shared/api/organizations-api.js').MyOrganization} organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @property {import('../../shared/api/organization-scope.js').OrganizationScope} scope o escopo por
 *   que passa toda requisição da página
 * @property {import('../../shared/components/organization-page-host.js').OrganizationPageHost} page
 *   o que a lista pede à página
 */

/**
 * O nome por que um membro é mostrado.
 *
 * O nome vem do último acesso da pessoa e pode estar ausente; o fim do identificador, nesse caso,
 * distingue duas pessoas sem nome. Ele está sempre ausente em um membro que foi removido: a
 * aplicação só responde o nome de quem participa da organização naquele momento, e por isso o texto
 * diz "removido" e não sugere alguém que nunca teve nome.
 *
 * @param {Member} member
 * @returns {string}
 */
export function nameOf(member) {
  const name = typeof member.displayName === 'string' ? member.displayName.trim() : '';
  if (name) {
    return name;
  }
  const label = member.status === 'REVOKED' ? 'Pessoa removida' : 'Pessoa sem nome';
  const id = typeof member.identityId === 'string' ? member.identityId : '';
  return id ? `${label} (final ${id.slice(-4)})` : label;
}

/** Um selo neutro com o nome de um papel. */
export function roleBadge(role) {
  return el('span', { className: 'badge nx-badge', text: describeRole(role).label });
}
