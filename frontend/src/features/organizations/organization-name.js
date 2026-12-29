/**
 * The name of an organization, for the two forms that ask for it: the creation
 * (new-organization-page.js) and the settings (settings-page.js).
 *
 * The rule belongs to the backend, which validates again and is the only authority. What is here
 * is the check made before sending, for an immediate answer, and the text for the refusals of the
 * name, so the same name is not accepted by one form and refused by the other, nor refused with
 * two different explanations.
 */
import { nameLength } from '../../shared/utils/names.js';

/** Longest name the API accepts, counted in characters as a person counts them. */
export const NAME_MAX_LENGTH = 150;

/**
 * The refusal of a name by the API, by error code and with the field it is about.
 *
 * The backend refuses a name for its length and also for control characters and characters that
 * change the direction of the text, which arrive unseen in a pasted name. The code is the same
 * for both, so the text covers both and says what to do about the second.
 */
export const NAME_FIELDS_BY_CODE = {
  'organization.invalid_name': {
    field: 'name',
    message: `O nome precisa ter até ${NAME_MAX_LENGTH} caracteres e não pode ter caracteres de controle. Se ele foi colado, digite-o de novo.`,
  },
};

/** The same text for a name refused by the validation of the body, which names the field. */
export const NAME_FIELD_MESSAGES = {
  name: NAME_FIELDS_BY_CODE['organization.invalid_name'].message,
};

/**
 * Checks a name before it is sent.
 *
 * @param {string} name the name, already normalized (names.js)
 * @returns {string | null} what to tell the person, or null when the name can be sent
 */
export function organizationNameProblem(name) {
  if (name === '') {
    return 'Informe o nome da organização.';
  }
  return nameLength(name) > NAME_MAX_LENGTH
    ? `Use até ${NAME_MAX_LENGTH} caracteres no nome.`
    : null;
}
