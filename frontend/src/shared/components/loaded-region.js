/**
 * Uma região de uma página que lê os próprios dados: o uso do plano, os indicadores de uma
 * organização, as atividades recentes.
 *
 * Uma página feita de leituras independentes não pode esperar pela mais lenta, nem perder tudo
 * quando uma delas falha. Por isso cada região tem vida própria, a mesma para todas:
 *
 *   carregando  um esqueleto e uma frase para o leitor de tela;
 *   conteúdo    o que quem chama desenha a partir da resposta;
 *   erro        o estado de erro compartilhado, com um jeito de tentar de novo que lê só esta
 *               região.
 *
 * O que toda região precisa acertar, e está escrito só aqui:
 *
 * - Uma leitura mais nova substitui a que está a caminho, e uma resposta antiga nunca é desenhada
 *   sobre uma nova.
 * - Uma falha que é novidade sobre a página inteira (a organização foi suspensa, ou não é mais da
 *   pessoa) é entregue à página, que troca todas as regiões de uma vez (organization-page-host.js).
 *   Uma sessão que terminou é anunciada pela página como um todo: a região só diz que não pôde ser
 *   lida, e mantém o jeito de lê-la de novo, porque a pessoa entra em outra aba e volta a esta.
 * - Uma resposta sem o que a região precisa é uma falha, nunca uma região com "undefined" dentro:
 *   quem decide é o `accepts` de quem chama.
 * - Um redesenho mantém o foco do teclado na região quando ele estava lá: o controle que o tinha
 *   ("Tentar novamente") sai com o que é trocado, e o foco cairia no documento.
 * - Ela fica fora da região da página que anuncia o próprio conteúdo (`aria-live`), porque é
 *   desenhada de novo depois de cada mudança, e um leitor de tela leria tudo a cada vez.
 */
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { createLatestOnly, isCancellation } from '../utils/cancellation.js';
import { el, render } from '../utils/dom.js';
import { errorState, retryButton } from './error-state.js';

/**
 * @template [T=unknown]
 * @typedef {object} LoadedRegion
 * @property {HTMLElement} element a região, para ser posta na página
 * @property {() => void} open mostra o esqueleto e lê pela primeira vez
 * @property {() => void} refresh lê de novo, mantendo o que está na tela até a resposta chegar
 * @property {(data: T) => void} show desenha dados que uma mudança desta página trouxe, sem
 *   pedi-los; uma leitura a caminho é abandonada, porque pode trazer algo mais antigo
 * @property {() => void} cancel abandona o que está em andamento
 */

/**
 * Cria uma região.
 *
 * @template T
 * @param {object} options
 * @param {string} [options.className] as classes da região
 * @param {string} options.loadingLabel o que o leitor de tela ouve enquanto a região carrega
 * @param {string} options.unavailableText o que a região diz quando a sessão terminou antes de ela
 *   poder ser lida, ao lado do botão que a lê de novo
 * @param {(signal: AbortSignal) => Promise<unknown>} options.read pede os dados
 * @param {(answer: unknown) => boolean} options.accepts se a resposta tem tudo o que `draw` escreve
 * @param {(data: T) => Array<Node | null | false>} options.draw o conteúdo, a partir de uma
 *   resposta aceita
 * @param {(state: Node) => Node[]} [options.frame] o que envolve o esqueleto e a falha, para uma
 *   região cujo título ou cartão faz parte do que `draw` devolve; por padrão, nada
 * @param {import('./organization-page-host.js').OrganizationPageHost} options.page a página a que a
 *   região pertence
 * @returns {LoadedRegion<T>}
 */
export function createLoadedRegion({
  className = '',
  loadingLabel,
  unavailableText,
  read,
  accepts,
  draw,
  frame = (state) => [state],
  page,
}) {
  // Capaz de receber o foco só por script: é onde ele descansa quando um redesenho remove o
  // controle que o tinha.
  const element = el('div', {
    className: ['nx-loaded-region', className].filter(Boolean).join(' '),
    attrs: { tabindex: '-1', 'aria-live': 'off' },
  });
  const latest = createLatestOnly();

  /**
   * Troca o conteúdo da região e mantém o foco nela quando ele estava lá.
   *
   * @param {Array<Node | null | false>} nodes o novo conteúdo
   */
  function replace(nodes) {
    const heldFocus = element.contains(document.activeElement);
    render(element, ...nodes);
    if (heldFocus && !element.contains(document.activeElement)) {
      element.focus({ preventScroll: true });
    }
  }

  function showLoading() {
    replace(
      frame(
        el(
          'div',
          { className: 'placeholder-glow nx-stack nx-stack--sm', attrs: { role: 'status' } },
          [
            el('span', { className: 'visually-hidden', text: loadingLabel }),
            el('span', {
              className: 'placeholder nx-skeleton nx-skeleton--short',
              attrs: { 'aria-hidden': 'true' },
            }),
            el('span', {
              className: 'placeholder nx-skeleton nx-skeleton--text',
              attrs: { 'aria-hidden': 'true' },
            }),
          ],
        ),
      ),
    );
  }

  /**
   * Lê de novo depois de uma falha, a partir do esqueleto: o que falhou não deixou nada a manter.
   */
  function retry() {
    showLoading();
    void load();
  }

  /** Lê e desenha; uma leitura mais nova substitui a que está a caminho. */
  async function load() {
    try {
      const answer = await latest.run(read);
      if (!accepts(answer)) {
        throw new TypeError(`Unexpected answer for "${loadingLabel}"`);
      }
      replace(draw(/** @type {T} */ (answer)));
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return;
      }
      replace(
        frame(
          isAnnouncedSessionLoss(error)
            ? el('div', { className: 'nx-stack nx-stack--sm' }, [
                el('p', { className: 'text-secondary mb-0', text: unavailableText }),
                el('div', {}, [retryButton(retry)]),
              ])
            : errorState(error, { headingLevel: 3, onRetry: retry }),
        ),
      );
    }
  }

  return {
    element,
    open() {
      showLoading();
      void load();
    },
    refresh: () => void load(),
    show(data) {
      latest.cancel();
      replace(draw(data));
    },
    cancel: () => latest.cancel(),
  };
}
