/**
 * Os nomes das pessoas da organização, para uma tela que só tem os identificadores delas.
 *
 * Um participante de um projeto é respondido como um identificador e uma data; o nome está em outra
 * leitura, a lista de colaboradores (`GET /collaborators`), que dá cada membro ativo com o nome do
 * último login e nada mais. O diretório lê essa lista página por página, só até onde é preciso para
 * nomear as pessoas pedidas, e lembra o que leu enquanto a página está aberta. Fica na memória e em
 * nenhum outro lugar.
 *
 * Os nomes são uma cortesia sobre uma lista que já está certa, então nada aqui pode quebrar essa
 * lista:
 *
 * - Uma pessoa que o diretório não sabe nomear é mostrada pelo fim do identificador, que ainda
 *   distingue duas pessoas.
 * - O papel de leitor não recebe a lista de colaboradores. Para um leitor, o diretório não pede
 *   nada e diz isso, e a tela explica por que não mostra nomes.
 * - Uma leitura que falhou deixa os nomes desconhecidos e é contada a quem os pediu; é tentada de
 *   novo na próxima vez que nomes forem pedidos. A única falha que não fica aqui é a que é novidade
 *   sobre a página inteira (a organização foi suspensa, ou não é mais da pessoa): ela é devolvida
 *   para a página reagir.
 * - Várias partes de uma página perguntam ao mesmo tempo (os participantes e cada coluna do quadro
 *   de tarefas). Elas dividem a leitura em andamento: a mesma página nunca é pedida duas vezes, e
 *   uma parte que não quer mais a resposta para de esperar sem tirar a leitura das outras.
 * - As leituras têm um limite: em uma organização com mais pessoas do que ele, as demais são
 *   mostradas pelo fim do identificador.
 */
import { isCancellation, unlessAborted } from '../utils/cancellation.js';
import { isResourceId } from '../utils/identifiers.js';
import { LARGEST_PAGE } from './cursor-pager.js';
import { listCollaborators } from './organization-collaborators.js';

/**
 * Quantas páginas de colaboradores são lidas, no máximo, enquanto a página está aberta: com a maior
 * página que a API responde, os nomes de mil pessoas. Muito abaixo do orçamento de requisições de
 * uma pessoa (docs/security/RATE_LIMITING.md), e muito acima das organizações para as quais os
 * planos foram feitos.
 */
const MOST_PAGES = 10;

/** O que uma lista diz quando os nomes das pessoas dela não puderam ser lidos. */
export const NAMES_UNAVAILABLE =
  'Os nomes não puderam ser carregados agora: cada pessoa aparece pelo final do identificador. Atualize a página para tentar de novo.';

/**
 * O que aconteceu com os nomes pedidos, que a tela pode precisar explicar.
 *
 * @typedef {'named' | 'unavailable' | 'not-offered'} DirectoryState `named`: foram procurados.
 *   `unavailable`: uma leitura falhou, e pode faltar a alguém um nome que tem. `not-offered`: o
 *   papel da pessoa não recebe os nomes.
 */

/**
 * @typedef {object} PeopleDirectory
 * @property {(identityIds: string[], signal?: AbortSignal) => Promise<DirectoryState>} resolve lê
 *   da lista o quanto for preciso para nomear estas pessoas; nunca rejeita por uma falha dos
 *   próprios nomes, e diz o que aconteceu com eles
 * @property {(collaborators: unknown) => void} learn guarda os nomes de uma página de colaboradores
 *   que uma tela leu para outro fim, para não serem pedidos de novo
 * @property {(identityId: unknown) => string} nameOf o nome a mostrar para uma pessoa
 * @property {(identityId: unknown) => string | null} knownName o nome da pessoa, ou null quando o
 *   diretório não o tem
 */

/**
 * Cria o diretório da página.
 *
 * @param {object} options
 * @param {import('./organization-scope.js').OrganizationScope} options.scope a organização na tela
 * @param {import('./session-api.js').Session} options.session a sessão da pessoa conectada: o nome
 *   dela vem daqui, para todos os papéis
 * @param {boolean} options.offered se o papel da pessoa recebe a lista de colaboradores
 *   (permissions.js)
 * @param {(error: unknown) => boolean} options.leavesPage se uma recusa encerrou o que a página
 *   pode mostrar (organization-page-host.js)
 * @returns {PeopleDirectory}
 */
export function createPeopleDirectory({ scope, session, offered, leavesPage }) {
  /** O nome de cada pessoa lida até agora; null para uma pessoa sem nome. */
  const names = /** @type {Map<string, string | null>} */ (new Map());
  /** O cursor da próxima página a ler; null antes da primeira leitura e depois da última. */
  let cursor = /** @type {string | null} */ (null);
  let pagesRead = 0;
  /** True quando a lista foi lida até o fim, ou até o limite. */
  let exhausted = false;
  /**
   * A página sendo lida agora, para todos que perguntam nesse meio-tempo; null quando não há
   * nenhuma.
   */
  let reading = /** @type {Promise<void> | null} */ (null);

  /** Um nome como texto que vale mostrar, ou null. */
  const usable = (name) => (typeof name === 'string' && name.trim() ? name.trim() : null);

  const ownName = usable(session.displayName);

  /**
   * Guarda os nomes dos itens de uma página de colaboradores.
   *
   * @param {unknown} items os itens, como a API os respondeu
   */
  function learn(items) {
    for (const item of Array.isArray(items) ? items : []) {
      // Só um item com a forma esperada é guardado: um nome nunca fica preso a algo que não seja um
      // identificador.
      if (isResourceId(item?.identityId)) {
        names.set(item.identityId.toLowerCase(), usable(item.displayName));
      }
    }
  }

  /** Lê para o diretório a próxima página da lista. */
  async function readNextPage() {
    const page = /** @type {{ items?: unknown, nextCursor?: unknown } | null} */ (
      await listCollaborators(scope, { cursor, limit: LARGEST_PAGE })
    );
    learn(page?.items);
    pagesRead += 1;
    cursor = typeof page?.nextCursor === 'string' && page.nextCursor ? page.nextCursor : null;
    exhausted = cursor === null || pagesRead >= MOST_PAGES;
  }

  /**
   * A leitura da próxima página: a que está em andamento, quando há uma, ou uma nova.
   *
   * Ela não leva o sinal de ninguém que pediu. Termina com a página do documento, quando o escopo é
   * fechado; até lá, o que ela traz é guardado, quem quer que tenha parado de esperar.
   *
   * @returns {Promise<void>}
   */
  function nextPage() {
    if (reading === null) {
      reading = readNextPage().finally(() => {
        reading = null;
      });
      // Todos que pediram podem ter parado de esperar: aí uma falha não é de ninguém para tratar.
      reading.catch(() => {});
    }
    return reading;
  }

  /**
   * O nome da pessoa, ou null quando o diretório não o tem.
   *
   * @param {unknown} identityId
   * @returns {string | null}
   */
  function knownName(identityId) {
    if (typeof identityId !== 'string') {
      return null;
    }
    // O nome da própria pessoa vem da sessão, então todos os papéis o veem, um leitor inclusive.
    if (identityId === session.identityId && ownName) {
      return ownName;
    }
    return names.get(identityId.toLowerCase()) ?? null;
  }

  return {
    learn,
    knownName,
    async resolve(identityIds, signal) {
      if (!offered) {
        return 'not-offered';
      }
      const missing = () =>
        identityIds.some((id) => typeof id === 'string' && !names.has(id.toLowerCase()));
      try {
        while (!exhausted && missing()) {
          await unlessAborted(nextPage(), signal);
        }
      } catch (error) {
        if (isCancellation(error) || leavesPage(error)) {
          throw error;
        }
        // Os nomes continuam desconhecidos, e a lista que eles enfeitam é mostrada mesmo assim.
        return 'unavailable';
      }
      return 'named';
    },
    nameOf(identityId) {
      const known = knownName(identityId);
      if (known) {
        return known;
      }
      return typeof identityId === 'string' && identityId
        ? `Pessoa (final ${identityId.slice(-4)})`
        : 'Pessoa';
    },
  };
}
