/**
 * What the screens of projects share: how the status of a project is written, how a name and a
 * description are read from a form, and the texts of the refusals of a change to a project.
 */
import { el } from '../../shared/utils/dom.js';

/** @typedef {import('./projects-api.js').Project} Project */

/** The longest name the API accepts (openapi/nexus-api.yaml). */
export const NAME_MAX_LENGTH = 150;

/** The longest description the API accepts (openapi/nexus-api.yaml). */
export const DESCRIPTION_MAX_LENGTH = 2000;

/** Refusal of a project that does not exist for whoever asks (docs/api/ERROR_CATALOG.md). */
export const PROJECT_NOT_FOUND_CODE = 'project.not_found';

/**
 * A badge with the status of a project.
 *
 * The status is written in words and never by colour alone: "Ativo" and "Arquivado".
 *
 * @param {unknown} status the status as the API names it
 * @returns {HTMLElement}
 */
export function statusBadge(status) {
  return status === 'ARCHIVED'
    ? el('span', { className: 'badge nx-badge', text: 'Arquivado' })
    : el('span', { className: 'badge nx-badge nx-badge--success', text: 'Ativo' });
}

/**
 * The name of a project as the API stores it: composed characters, one space between words, none
 * around. Done here so that a name that only differs by spaces is not sent as a change; the
 * backend normalizes and validates again and is the only authority.
 *
 * @param {unknown} value what the field holds
 * @returns {string}
 */
export function normalizeName(value) {
  return String(value ?? '')
    .normalize('NFC')
    .replace(/\s+/gu, ' ')
    .trim();
}

/**
 * The description of a project as the API stores it: composed characters, line breaks kept, no
 * blank around, and `null` for one that is empty, which is how the API names "no description".
 *
 * @param {unknown} value what the field holds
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
 * Checks a name before it is sent, for an immediate answer.
 *
 * @param {string} name the name, already normalized
 * @returns {string | null} what to tell the person, or null when the name can be sent
 */
export function nameProblem(name) {
  if (name === '') {
    return 'Informe o nome do projeto.';
  }
  // Counted in characters as a person sees them, as the API counts them.
  if (Array.from(name).length > NAME_MAX_LENGTH) {
    return `O nome pode ter até ${NAME_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/**
 * Checks a description before it is sent, for an immediate answer.
 *
 * @param {string | null} description the description, already normalized
 * @returns {string | null} what to tell the person, or null when it can be sent
 */
export function descriptionProblem(description) {
  if (description !== null && Array.from(description).length > DESCRIPTION_MAX_LENGTH) {
    return `A descrição pode ter até ${DESCRIPTION_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/**
 * The fields the API may refuse by code, and what to tell the person about each.
 *
 * The lengths were already checked before sending, so what is usually left to refuse is a
 * character the API does not take (BoundedText in the backend): a tab pasted from a spreadsheet
 * is the common one. The texts name it, or the person would be told only of a length they kept.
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
 * Texts for the refusals of a change to a project or to its participants, by error code. Each is
 * shown in a notice over the page or above the fields of a dialog and has to be true in both.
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
