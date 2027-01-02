/**
 * O token de um convite, como ele viaja no link do convite.
 *
 * O link de um convite é `/invitation#token=<token>`. O token fica no fragmento, a parte de um
 * endereço que o navegador nunca envia a um servidor: ele não chega a nenhum log de acesso, proxy,
 * trace ou `Referer`, e o único lugar em que é transmitido é o corpo da requisição que aceita o
 * convite. Um token no caminho ou na consulta seria escrito em todos esses lugares no momento em
 * que o link fosse aberto.
 *
 * O token não fica em nenhum outro lugar. Ele permanece no endereço da aba, e é por isso que uma
 * recarga o mantém, e nunca é gravado no armazenamento do navegador (as regras de lint recusam
 * isso) nem em um cookie.
 *
 * A mesma regra vale do lado de quem emite o convite (invitation-list.js): o token chega uma vez,
 * na resposta da criação, vira o link aqui, é mostrado a quem convidou, e some com o diálogo que o
 * mostrou.
 *
 * Ter o token não basta para aceitar: o backend também exige que o e-mail da pessoa conectada,
 * verificado pelo provedor de identidade, seja aquele para o qual o convite foi emitido
 * (docs/architecture/INVITATIONS.md). A forma conferida aqui é uma cortesia que evita uma
 * requisição por um link cortado ao meio; a autoridade é o backend.
 */

import { INVITATION_PATH } from '../../shared/utils/app-routes.js';

/** O parâmetro do fragmento que leva o token. */
const TOKEN_PARAMETER = 'token';

/**
 * A forma de um token: 43 caracteres seguros para URL (32 bytes aleatórios em base64url, sem
 * preenchimento).
 */
const TOKEN = /^[A-Za-z0-9_-]{43}$/;

/**
 * O token de convite do endereço atual.
 *
 * @param {string} [hash] o fragmento do endereço, com ou sem o `#` inicial; por padrão, o atual
 * @returns {string | null} o token, ou null quando o fragmento não traz nenhum, traz mais de um, ou
 *   traz algo que não tem a forma de um token
 */
export function invitationTokenIn(hash = window.location.hash) {
  const values = new URLSearchParams(hash.replace(/^#/, '')).getAll(TOKEN_PARAMETER);
  return values.length === 1 && TOKEN.test(values[0]) ? values[0] : null;
}

/**
 * O link que leva um convite à pessoa convidada.
 *
 * Montado só a partir de algo que tem a forma de um token: o valor vem de uma resposta e termina em
 * um endereço que alguém vai abrir, e qualquer outra coisa nunca pode ser vestida de link.
 *
 * @param {unknown} token o token do convite, como a criação o respondeu
 * @param {string} [origin] a origem desta aplicação; por padrão, a atual
 * @returns {string | null} o link absoluto, com o token no fragmento, ou null quando o valor não
 *   tem a forma de um token
 */
export function invitationLink(token, origin = window.location.origin) {
  if (typeof token !== 'string' || !TOKEN.test(token)) {
    return null;
  }
  return `${origin}${INVITATION_PATH}#${new URLSearchParams({ [TOKEN_PARAMETER]: token })}`;
}
