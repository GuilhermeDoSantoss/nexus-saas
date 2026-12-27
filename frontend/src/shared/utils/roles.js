/**
 * The five roles of an organization, in the person's language.
 *
 * The API names a role by its code (`OWNER`). A screen never shows the code: it shows the name the
 * product uses for it and, where the person needs to know what they can do, a sentence that says
 * it. Both are written here, once, so the organization list, the page of an organization and the
 * acceptance of an invitation cannot describe the same role in three ways.
 *
 * The descriptions are the ones the public page gives (index.html, "O que cada papel pode fazer"),
 * word for word; a test compares the two. They describe the permission matrix the backend enforces
 * (docs/product/ACCESS_CONTROL_MATRIX.md). Nothing here grants or hides anything: a role shown on
 * screen is information, and every action is decided by the backend when it is attempted.
 */

/**
 * @typedef {'OWNER' | 'ADMIN' | 'MANAGER' | 'MEMBER' | 'VIEWER'} RoleCode
 */

/**
 * @typedef {object} RoleText
 * @property {string} label name of the role, as the product writes it
 * @property {string} description what the role allows, in one sentence
 */

/** @type {Record<RoleCode, RoleText>} */
const ROLES = {
  OWNER: {
    label: 'Proprietário',
    description:
      'Administra tudo na organização: configurações, pessoas, projetos, plano e auditoria.',
  },
  ADMIN: {
    label: 'Administrador',
    description:
      'Cuida de convites, de membros que não são proprietários e de todos os projetos, e consulta a auditoria. Não contrata plano nem torna alguém proprietário.',
  },
  MANAGER: {
    label: 'Gestor',
    description:
      'Cria projetos e conduz os projetos de que participa: tarefas, responsáveis e participantes.',
  },
  MEMBER: {
    label: 'Membro',
    description:
      'Vê os projetos de que participa e atualiza a situação das tarefas pelas quais é responsável.',
  },
  VIEWER: {
    label: 'Leitor',
    description: 'Acompanha os projetos de que participa, sem alterar nada.',
  },
};

/** The codes of the roles, from the widest authority to the narrowest. */
export const ROLE_CODES = /** @type {RoleCode[]} */ (Object.keys(ROLES));

/**
 * What to show for a code the interface does not know. A role added to the backend before the
 * interface learned its name is shown as a participation without a named role, never as the raw
 * code and never as one of the known roles.
 *
 * @type {RoleText}
 */
const UNKNOWN_ROLE = { label: 'Participante', description: '' };

/**
 * The texts of a role.
 *
 * Only the table's own entries count: the code comes from a response, and a plain property read
 * would also answer for the names every object inherits (`constructor`).
 *
 * @param {unknown} code the role as the API names it
 * @returns {RoleText} the name and the description; a neutral name for an unknown code
 */
export function describeRole(code) {
  return typeof code === 'string' && Object.hasOwn(ROLES, code)
    ? ROLES[/** @type {RoleCode} */ (code)]
    : UNKNOWN_ROLE;
}
