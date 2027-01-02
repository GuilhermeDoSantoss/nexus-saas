/**
 * Os cinco papéis de uma organização, na língua da pessoa.
 *
 * A API nomeia um papel pelo código (`OWNER`). Uma tela nunca mostra o código: mostra o nome que o
 * produto usa e, onde a pessoa precisa saber o que pode fazer, uma frase que o diz. Os dois estão
 * escritos aqui, uma vez, para que a lista de organizações, a página de uma organização e o aceite
 * de um convite não descrevam o mesmo papel de três jeitos.
 *
 * As descrições são as que a página pública dá (index.html, "O que cada papel pode fazer"), palavra
 * por palavra; um teste compara as duas. Elas descrevem a matriz de permissões que o backend impõe
 * (docs/product/ACCESS_CONTROL_MATRIX.md). Nada aqui concede ou esconde coisa alguma: um papel
 * mostrado na tela é informação, e toda ação é decidida pelo backend quando é tentada.
 */

/**
 * @typedef {'OWNER' | 'ADMIN' | 'MANAGER' | 'MEMBER' | 'VIEWER'} RoleCode
 */

/**
 * @typedef {object} RoleText
 * @property {string} label o nome do papel, como o produto o escreve
 * @property {string} description o que o papel permite, em uma frase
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

/** Os códigos dos papéis, da autoridade mais ampla para a mais restrita. */
export const ROLE_CODES = /** @type {RoleCode[]} */ (Object.keys(ROLES));

/**
 * O que mostrar para um código que a interface não conhece. Um papel acrescentado ao backend antes
 * de a interface aprender o nome dele é mostrado como uma participação sem papel nomeado, nunca
 * como o código cru e nunca como um dos papéis conhecidos.
 *
 * @type {RoleText}
 */
const UNKNOWN_ROLE = { label: 'Participante', description: '' };

/**
 * Os textos de um papel.
 *
 * Só contam os itens da própria tabela: o código vem de uma resposta, e uma leitura simples de
 * propriedade também responderia pelos nomes que todo objeto herda (`constructor`).
 *
 * @param {unknown} code o papel como a API o nomeia
 * @returns {RoleText} o nome e a descrição; um nome neutro para um código desconhecido
 */
export function describeRole(code) {
  return typeof code === 'string' && Object.hasOwn(ROLES, code)
    ? ROLES[/** @type {RoleCode} */ (code)]
    : UNKNOWN_ROLE;
}
