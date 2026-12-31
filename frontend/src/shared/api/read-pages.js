/**
 * A leitura de uma lista página a página, para quem precisa dela inteira ou procura algo nela.
 *
 * As telas que mostram uma lista usam a paginação de `cursor-pager.js`, uma página por vez e a
 * pedido da pessoa. Aqui ninguém vê as páginas: a leitura segue até o fim, até o limite, ou até
 * quem lê ter o que queria.
 */

/**
 * Quantas páginas de uma lista são lidas no máximo: com a maior página que a API responde, mil
 * itens. Muito acima das organizações a que os planos se destinam, e um limite mesmo assim: uma
 * lista que nunca terminasse seria lida para sempre.
 */
const MOST_PAGES = 10;

/**
 * Os itens de uma página, seja o que for que veio no lugar dela.
 *
 * @param {any} result uma página, como a API a respondeu
 * @returns {any[]}
 */
export const itemsOf = (result) => (Array.isArray(result?.items) ? result.items : []);

/**
 * Lê uma lista página a página até o fim, até o limite, ou até quem lê ter o bastante.
 *
 * @param {(cursor: string | null) => Promise<unknown>} readPage lê a página de um cursor
 * @param {(result: unknown) => boolean} keep guarda o que interessa de uma página; responde false
 *   quando nada mais é necessário
 * @returns {Promise<boolean>} false quando o limite foi atingido com páginas ainda por ler
 */
export async function readPages(readPage, keep) {
  let cursor = /** @type {string | null} */ (null);
  for (let pages = 0; pages < MOST_PAGES; pages += 1) {
    const result = /** @type {{ nextCursor?: unknown } | null} */ (await readPage(cursor));
    if (!keep(result)) {
      return true;
    }
    cursor = typeof result?.nextCursor === 'string' && result.nextCursor ? result.nextCursor : null;
    if (cursor === null) {
      return true;
    }
  }
  return false;
}
