/**
 * O nome curto de uma organização: a forma que a API aceita, e uma sugestão feita a partir do nome.
 *
 * O nome curto (a API o chama de `slug`) tem de 3 a 63 caracteres, letras minúsculas e dígitos em
 * grupos separados por um hífen, e é único na plataforma. O formulário sugere um a partir do nome
 * para que a maioria das pessoas nunca precise pensar na regra; sempre se pode digitar outro.
 *
 * As conferências daqui são uma cortesia, que responde antes de uma requisição ser feita. O backend
 * valida de novo, é a única autoridade sobre a forma, e é o único que sabe se um nome curto já está
 * em uso.
 */

/** O nome curto mais curto e o mais longo que a API aceita. */
export const SLUG_MIN_LENGTH = 3;
export const SLUG_MAX_LENGTH = 63;

/** A forma que a API aceita: grupos de letras minúsculas e dígitos, unidos por um hífen. */
const SLUG = /^[a-z0-9]+(-[a-z0-9]+)*$/;

/**
 * Diz se um nome curto tem a forma que a API aceita.
 *
 * @param {string} slug o que a pessoa digitou, já sem espaços em volta
 * @returns {boolean} true quando a forma e o comprimento são aceitáveis
 */
export function isValidSlug(slug) {
  return slug.length >= SLUG_MIN_LENGTH && slug.length <= SLUG_MAX_LENGTH && SLUG.test(slug);
}

/**
 * Sugere um nome curto para um nome.
 *
 * Os acentos são retirados, e não descartados junto com a letra ("Estúdio Ação" vira
 * `estudio-acao`), toda sequência de qualquer outra coisa vira um hífen, e o resultado é cortado no
 * maior comprimento aceito sem terminar em hífen. Um nome com pouco material (uma letra, ou só
 * símbolos) dá uma sugestão menor que o mínimo, ou nenhuma: o formulário então mostra o que a
 * pessoa precisa completar, em vez de inventar caracteres.
 *
 * @param {string} name o nome da organização, como foi digitado
 * @returns {string} uma sugestão; talvez vazia ou curta demais, nunca malformada de outro jeito
 */
export function suggestSlug(name) {
  return (
    name
      // Decomposto, para que uma letra e o acento dela sejam caracteres separados e o acento possa
      // sair.
      .normalize('NFD')
      .replace(/\p{Diacritic}/gu, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, SLUG_MAX_LENGTH)
      .replace(/-+$/, '')
  );
}
