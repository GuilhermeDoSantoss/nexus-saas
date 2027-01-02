/**
 * O que as telas de projetos compartilham: como a situação de um projeto é escrita, como um nome e
 * uma descrição são lidos de um formulário, e os textos das recusas de uma mudança em um projeto.
 */
import { el } from '../../shared/utils/dom.js';
import { nameLength } from '../../shared/utils/names.js';

/** @typedef {import('./projects-api.js').Project} Project */

/** O nome mais longo que a API aceita (openapi/nexus-api.yaml). */
export const NAME_MAX_LENGTH = 150;

/** A descrição mais longa que a API aceita (openapi/nexus-api.yaml). */
export const DESCRIPTION_MAX_LENGTH = 2000;

/** A recusa de um projeto que não existe para quem pergunta (docs/api/ERROR_CATALOG.md). */
export const PROJECT_NOT_FOUND_CODE = 'project.not_found';

/**
 * Um selo com a situação de um projeto.
 *
 * A situação é escrita em palavras, e nunca só pela cor: "Ativo" e "Arquivado".
 *
 * @param {unknown} status a situação, com o nome da API
 * @returns {HTMLElement}
 */
export function statusBadge(status) {
  return status === 'ARCHIVED'
    ? el('span', { className: 'badge nx-badge', text: 'Arquivado' })
    : el('span', { className: 'badge nx-badge nx-badge--success', text: 'Ativo' });
}

/**
 * A descrição de um projeto como a API a guarda: caracteres compostos, quebras de linha mantidas,
 * nenhum espaço em volta, e `null` para uma vazia, que é como a API diz "sem descrição".
 *
 * @param {unknown} value o que o campo contém
 * @returns {string | null}
 */
export function normalizeDescription(value) {
  const text = String(value ?? '')
    .normalize('NFC')
    .replace(/\r\n?/g, '\n')
    .trim();
  return text === '' ? null : text;
}

/**
 * Confere um nome antes de ele ser enviado, para responder na hora.
 *
 * @param {string} name o nome, já normalizado
 * @returns {string | null} o que dizer à pessoa, ou null quando o nome pode ser enviado
 */
export function nameProblem(name) {
  if (name === '') {
    return 'Informe o nome do projeto.';
  }
  if (nameLength(name) > NAME_MAX_LENGTH) {
    return `O nome pode ter até ${NAME_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/**
 * Confere uma descrição antes de ela ser enviada, para responder na hora.
 *
 * @param {string | null} description a descrição, já normalizada
 * @returns {string | null} o que dizer à pessoa, ou null quando ela pode ser enviada
 */
export function descriptionProblem(description) {
  if (description !== null && Array.from(description).length > DESCRIPTION_MAX_LENGTH) {
    return `A descrição pode ter até ${DESCRIPTION_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/**
 * Os campos que a API pode recusar por código, e o que dizer à pessoa sobre cada um.
 *
 * Os tamanhos já foram conferidos antes do envio. O que costuma sobrar para recusar é um caractere
 * que a API não aceita (BoundedText no backend): uma tabulação colada de uma planilha é o caso
 * comum. Os textos o nomeiam, ou a pessoa só ouviria falar de um tamanho que respeitou.
 */
export const PROJECT_FIELDS_BY_CODE = {
  'project.invalid_name': {
    field: 'name',
    message: `Use um nome de 1 a ${NAME_MAX_LENGTH} caracteres, em uma só linha e sem caracteres de controle.`,
  },
  'project.invalid_description': {
    field: 'description',
    message: `Use uma descrição de até ${DESCRIPTION_MAX_LENGTH} caracteres, sem tabulações nem outros caracteres de controle.`,
  },
};

/**
 * Textos das recusas de uma mudança em um projeto ou nos participantes dele, por código de erro.
 * Cada um aparece em um aviso sobre a página ou acima dos campos de um diálogo, e tem de ser
 * verdadeiro nos dois.
 */
export const PROJECT_MESSAGES = {
  'project.archived': {
    title: 'Este projeto está arquivado',
    message:
      'Um projeto arquivado fica só para consulta: nada nele pode ser alterado. Nada foi alterado.',
  },
  'project.version_mismatch': {
    title: 'O projeto mudou antes da sua alteração',
    message:
      'Outra pessoa alterou este projeto. Nada do que você pediu foi aplicado: confira a versão atual antes de tentar de novo.',
  },
  'project.member_not_found': {
    title: 'Esta pessoa não participa mais da organização',
    message: 'Só quem é membro ativo da organização participa de um projeto. Nada foi alterado.',
  },
  'authorization.permission_denied': {
    title: 'Seu papel não permite esta alteração',
    message:
      'Nada foi alterado. O seu papel, ou a sua participação neste projeto, pode ter mudado: atualize a página para ver o que você pode fazer agora.',
  },
};
