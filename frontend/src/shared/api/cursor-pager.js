/**
 * Páginas de uma lista da API, uma de cada vez.
 *
 * Toda lista da API do navegador é paginada por um cursor opaco (docs/api/PAGINATION.md): uma
 * página responde `{ items, nextCursor }`, e o `nextCursor` é devolvido, intacto, para obter a
 * página seguinte. Não há número de página nem total na resposta. Este módulo guarda a posição de
 * uma lista na tela e oferece os três movimentos que uma pessoa faz: primeira página, próxima e
 * anterior.
 *
 * Regras que ele aplica para nenhuma tela precisar:
 *
 * - Um cursor nunca é montado, editado nem guardado além da lista na tela. Os das páginas já
 *   visitadas ficam só na memória, e é isso que torna "anterior" possível; nada é escrito em
 *   armazenamento nem na barra de endereço.
 * - A API pode recusar um cursor que emitiu (`400` com o código de cursor da lista): a posição não
 *   serve mais. Como o contrato determina, o cursor é descartado e a primeira página é pedida uma
 *   vez, e a página diz isso (`restarted`), para a tela poder contar por que a lista voltou ao
 *   começo.
 * - Só o último movimento conta. Pedir outra página enquanto uma carrega cancela a requisição mais
 *   antiga, cuja resposta nunca é entregue.
 *
 * Autorização não é assunto do paginador: o backend resolve a organização e a permissão de novo a
 * cada página.
 */
import { ApiError, UNEXPECTED_RESPONSE_CODE } from './problem.js';
import { createLatestOnly } from '../utils/cancellation.js';

/** Itens por página quando a tela não escolhe; a API aceita de 1 a 100 e usa 50 por padrão. */
export const DEFAULT_PAGE_SIZE = 25;

/** O máximo que qualquer lista da API responde em uma página (openapi/nexus-api.yaml, `limit`). */
export const LARGEST_PAGE = 100;

/**
 * Códigos com que as listas recusam um cursor: `project.invalid_cursor`,
 * `organization.invalid_member_cursor` e semelhantes (docs/api/ERROR_CATALOG.md).
 */
const INVALID_CURSOR_CODE = /\.invalid_(?:[a-z]+_)*cursor$/;

/**
 * @template T
 * @typedef {object} Page
 * @property {T[]} items os itens da página, na ordem da lista
 * @property {number} pageNumber a posição entre as páginas visitadas, a partir de 1
 * @property {boolean} hasPrevious se há uma página antes desta
 * @property {boolean} hasNext se a API anunciou outra página
 * @property {boolean} restarted true quando a lista voltou à primeira página porque a posição
 *   pedida não valia mais
 */

/**
 * Cria o paginador de uma lista.
 *
 * @template T
 * @param {object} options
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) =>
 *   Promise<unknown>} options.loadPage pede uma página; `cursor` é null para a primeira. Precisa
 *   passar `signal` à requisição
 * @param {number} [options.limit] itens por página, de 1 a 100; por padrão, {@link
 *   DEFAULT_PAGE_SIZE}
 * @returns {{
 *   first: () => Promise<Page<T>>,
 *   next: () => Promise<Page<T>>,
 *   previous: () => Promise<Page<T>>,
 *   reload: () => Promise<Page<T>>,
 *   cancel: () => void,
 * }} todo movimento termina com a página a que chegou, lança o `ApiError` da requisição, ou lança
 *   um cancelamento quando um movimento posterior o substituiu. `reload` pede de novo a página na
 *   tela, depois que uma mudança deixou o conteúdo dela desatualizado
 * @throws {RangeError} quando `limit` está fora da faixa que a API aceita
 */
export function createCursorPager({ loadPage, limit = DEFAULT_PAGE_SIZE }) {
  if (!Number.isInteger(limit) || limit < 1 || limit > LARGEST_PAGE) {
    throw new RangeError('A page holds 1 to 100 items');
  }
  const latest = createLatestOnly();
  /** O cursor de cada página visitada até agora; a primeira não tem. */
  let trail = /** @type {Array<string | null>} */ ([null]);
  /** A posição, em `trail`, da página na tela. */
  let position = 0;
  /** O cursor da página depois da que está na tela; null quando ela é a última. */
  let following = /** @type {string | null} */ (null);

  /**
   * Pede a página `target` de `visited` e, só quando ela chega, faz dela a página na tela. Um
   * movimento que falhou ou foi cancelado deixa a posição onde estava.
   */
  async function moveTo(visited, target) {
    return latest.run(async (signal) => {
      let reached = target;
      let restarted = false;
      let page;
      try {
        page = await read(visited[target], signal);
      } catch (error) {
        if (target === 0 || !isInvalidCursor(error)) {
          throw error;
        }
        reached = 0;
        restarted = true;
        page = await read(null, signal);
      }
      // Um movimento substituído enquanto a resposta era lida não pode mudar a posição.
      signal.throwIfAborted();
      trail = visited.slice(0, reached + 1);
      position = reached;
      following = page.nextCursor;
      return {
        items: page.items,
        pageNumber: position + 1,
        hasPrevious: position > 0,
        hasNext: following !== null,
        restarted,
      };
    });
  }

  /** Pede uma página e confere que ela é o documento que o contrato promete. */
  async function read(cursor, signal) {
    const page = /** @type {{ items?: unknown, nextCursor?: unknown }} */ (
      await loadPage({ cursor, limit, signal })
    );
    const cursorIsValid = page?.nextCursor === null || typeof page?.nextCursor === 'string';
    if (!Array.isArray(page?.items) || !cursorIsValid || page.nextCursor === '') {
      throw new ApiError({ status: 200, code: UNEXPECTED_RESPONSE_CODE });
    }
    return /** @type {{ items: T[], nextCursor: string | null }} */ (page);
  }

  return {
    first: () => moveTo([null], 0),
    next() {
      if (following === null) {
        return Promise.reject(new RangeError('The list has no next page'));
      }
      return moveTo([...trail, following], position + 1);
    },
    previous() {
      if (position === 0) {
        return Promise.reject(new RangeError('The list has no previous page'));
      }
      return moveTo(trail, position - 1);
    },
    async reload() {
      const page = await moveTo(trail, position);
      // A mudança que pediu a releitura pode ter esvaziado a última página (o único item dela foi
      // removido): uma página vazia com outras antes dela é mostrada como a anterior.
      return page.items.length === 0 && page.hasPrevious ? moveTo(trail, position - 1) : page;
    },
    cancel: () => latest.cancel(),
  };
}

/**
 * Diz se um erro é a API recusando um cursor.
 *
 * @param {unknown} error o que a requisição da página lançou
 * @returns {boolean} true para um `400` cujo código é o de cursor de uma lista
 */
function isInvalidCursor(error) {
  return error instanceof ApiError && error.status === 400 && INVALID_CURSOR_CODE.test(error.code);
}
