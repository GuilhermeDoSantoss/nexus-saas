/**
 * O nome de uma organização, para os dois formulários que o pedem: a criação
 * (new-organization-page.js) e as configurações (settings-page.js).
 *
 * A regra é do backend, que valida de novo e é a única autoridade. O que está aqui é a conferência
 * feita antes do envio, para uma resposta imediata, e o texto das recusas do nome. Assim o mesmo
 * nome não é aceito por um formulário e recusado pelo outro, nem recusado com duas explicações
 * diferentes.
 */
import { nameLength } from '../../shared/utils/names.js';

/** O nome mais longo que a API aceita, contado em caracteres como uma pessoa os conta. */
export const NAME_MAX_LENGTH = 150;

/**
 * A recusa de um nome pela API, por código de erro e com o campo de que ela trata.
 *
 * O backend recusa um nome pelo comprimento e também por caracteres de controle e por caracteres
 * que mudam a direção do texto, que chegam sem ser vistos em um nome colado. O código é o mesmo
 * para os dois, então o texto cobre ambos e diz o que fazer com o segundo.
 */
export const NAME_FIELDS_BY_CODE = {
  'organization.invalid_name': {
    field: 'name',
    message: `O nome precisa ter até ${NAME_MAX_LENGTH} caracteres e não pode ter caracteres de controle. Se ele foi colado, digite-o de novo.`,
  },
};

/** O mesmo texto para um nome recusado pela validação do corpo, que nomeia o campo. */
export const NAME_FIELD_MESSAGES = {
  name: NAME_FIELDS_BY_CODE['organization.invalid_name'].message,
};

/**
 * Confere um nome antes do envio.
 *
 * @param {string} name o nome, já normalizado (names.js)
 * @returns {string | null} o que dizer à pessoa, ou null quando o nome pode ser enviado
 */
export function organizationNameProblem(name) {
  if (name === '') {
    return 'Informe o nome da organização.';
  }
  return nameLength(name) > NAME_MAX_LENGTH
    ? `Use até ${NAME_MAX_LENGTH} caracteres no nome.`
    : null;
}
