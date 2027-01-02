/**
 * O token de CSRF da sessão do navegador.
 *
 * A sessão é um cookie que o navegador anexa sozinho, então uma página de outro site poderia
 * fazê-lo enviar uma requisição que muda o estado em nome da pessoa. O backend fecha essa porta
 * exigindo, em toda requisição assim, um token que só um script desta origem pode ler: ele põe o
 * token no cookie `XSRF-TOKEN` e espera o mesmo valor de volta no cabeçalho `X-XSRF-TOKEN` (os
 * nomes são do backend; veja HttpSecurityConfiguration).
 *
 * Este cookie é o único que a interface lê. Ele não é uma credencial: não autentica ninguém e é
 * inútil sem o cookie de sessão, que continua `HttpOnly` e fora do alcance do JavaScript.
 */

/** O cabeçalho em que o token é devolvido. */
export const CSRF_HEADER = 'X-XSRF-TOKEN';

const CSRF_COOKIE = 'XSRF-TOKEN';

/**
 * Lê o token do cookie.
 *
 * @param {string} [cookies] o texto dos cookies a ler; por padrão, o do documento
 * @returns {string | null} o token, ou null quando o backend ainda não emitiu nenhum
 */
export function readCsrfToken(cookies = document.cookie) {
  for (const pair of cookies.split(';')) {
    const separator = pair.indexOf('=');
    if (separator > 0 && pair.slice(0, separator).trim() === CSRF_COOKIE) {
      return decodeURIComponent(pair.slice(separator + 1).trim());
    }
  }
  return null;
}
