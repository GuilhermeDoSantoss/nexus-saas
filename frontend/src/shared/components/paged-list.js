/**
 * Uma lista lida da API uma página por vez, com os quatro estados dela.
 *
 * Toda lista do produto se comporta do mesmo jeito, e é aqui que esse comportamento mora. Uma tela
 * só diz de onde vem uma página e como um item é desenhado:
 *
 *   carregando  um esqueleto, anunciado como carregando, enquanto a primeira página está a caminho;
 *   conteúdo    os itens, em uma lista nomeada para a tecnologia assistiva, com anterior e próximo
 *               quando há mais de uma página (pagination.js);
 *   vazia       o que a tela diz de uma lista sem nada;
 *   erro        o estado de erro compartilhado, com uma nova tentativa que recomeça a lista.
 *
 * Regras que importam ao mudar isto:
 *
 * - O paginador (cursor-pager.js) é o único que sabe a posição. Um movimento que falha deixa a
 *   página que estava na tela, diz isso em um aviso, e pode ser pedido de novo.
 * - `refresh` pede de novo a página na tela depois que uma mudança a deixou desatualizada. Quando
 *   isso falha, os itens são trocados pelo estado de erro: sabe-se que estão desatualizados, e
 *   mostrá-los seria mostrar algo falso.
 * - Redesenhar remove o controle que a pessoa acabou de usar (o botão de um item, a nova tentativa
 *   do estado de erro). Quando o foco estava dentro da lista, ele continua ali depois de todo
 *   redesenho: na lista de itens quando há uma; senão, na região que mostra o estado. Quem usa o
 *   teclado continua de onde estava, e não do topo do documento.
 * - Um redesenho nunca é lido em voz alta. As páginas desenham dentro de uma região que anuncia o
 *   que chega nela (`aria-live`), o que é certo para o primeiro conteúdo e errado para uma lista:
 *   depois de cada mudança, filtro e troca de página, todos os itens seriam lidos de novo. A lista
 *   sai dessa região (`aria-live="off"`) e diz ela mesma o que importa: o carregamento (um status),
 *   uma falha (um alerta) e o que um movimento mudou (a paginação).
 * - Uma falha pode significar mais do que esta lista consegue saber: a organização de que ela lê
 *   foi suspensa, ou não é mais da pessoa. A tela é perguntada primeiro (`onFailure`), e quando
 *   assume a falha, tendo trocado aquilo de que a lista fazia parte, a lista não desenha nada.
 * - Uma sessão que terminou é anunciada pela página (session-recovery.js). Um movimento que a
 *   encontra encerrada não acrescenta aviso; uma primeira página ou uma releitura ainda desenha o
 *   estado de erro, que nesse caso não se anuncia uma segunda vez (error-state.js) e cuja nova
 *   tentativa é como a pessoa continua depois de entrar de novo.
 */
import { createCursorPager } from '../api/cursor-pager.js';
import { describeError } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { el, render } from '../utils/dom.js';
import { errorState } from './error-state.js';
import { paginationControl } from './pagination.js';
import { showToast } from './toast.js';

/** O que ocupa o lugar enquanto a primeira página carrega. */
function skeleton(loadingLabel) {
  return el(
    'div',
    { className: 'placeholder-glow nx-stack nx-stack--sm', attrs: { role: 'status' } },
    [
      el('span', { className: 'visually-hidden', text: loadingLabel }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--short',
        attrs: { 'aria-hidden': 'true' },
      }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
    ],
  );
}

/**
 * Cria uma lista paginada.
 *
 * @template T
 * @param {object} options
 * @param {string} options.label o nome acessível da lista ("Membros ativos"); também nomeia a
 *   paginação dela
 * @param {string} options.loadingLabel o que é anunciado enquanto a primeira página carrega
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) =>
 *   Promise<unknown>} options.loadPage pede uma página; precisa passar `signal` à requisição
 * @param {(item: T) => HTMLElement} options.renderItem desenha um item como um `<li>`
 * @param {() => HTMLElement} options.renderEmpty desenha o estado vazio
 * @param {(error: unknown) => boolean} [options.onFailure] chamada com toda leitura que falhou,
 *   antes de a lista a informar; responde true quando a tela assumiu a falha e trocou aquilo de que
 *   a lista fazia parte, e então a lista não desenha nada
 * @param {number} [options.limit] itens por página; por padrão, o do paginador
 * @param {string} [options.className] as classes do `<ul>`
 * @returns {{
 *   element: HTMLElement,
 *   open: () => Promise<void>,
 *   refresh: () => Promise<void>,
 *   cancel: () => void,
 * }} `open` começa a lista na primeira página, mostrando o esqueleto; `refresh` pede de novo a
 *   página na tela; `cancel` abandona o que estiver em andamento. Nenhuma lança: todo desfecho é
 *   desenhado
 */
export function pagedList({
  label,
  loadingLabel,
  loadPage,
  renderItem,
  renderEmpty,
  onFailure,
  limit,
  className = '',
}) {
  const pager = createCursorPager(limit === undefined ? { loadPage } : { loadPage, limit });
  const list = el('ul', { className, attrs: { tabindex: '-1', 'aria-label': label } });
  // Capaz de receber o foco só por script: é onde ele descansa quando um redesenho removeu o
  // controle que o tinha e não há lista de itens para recebê-lo.
  const region = el('div', { className: 'nx-paged-list__region', attrs: { tabindex: '-1' } });
  const control = paginationControl({
    label: `Páginas: ${label}`,
    onPrevious: () => move(pager.previous()),
    onNext: () => move(pager.next()),
    list,
  });
  // Fora da região viva da página: veja a nota sobre redesenhos no alto deste módulo.
  const element = el('div', { className: 'nx-paged-list', attrs: { 'aria-live': 'off' } }, [
    region,
    control.element,
  ]);

  /**
   * Muda o que a região mostra e mantém o foco dentro dela quando ele estava lá.
   *
   * @param {() => void} change troca o conteúdo da região
   * @param {HTMLElement} [resting] o que recebe o foco quando a mudança removeu o controle que o
   *   tinha
   */
  function redraw(change, resting = region) {
    const heldFocus = region.contains(document.activeElement);
    change();
    if (heldFocus && !region.contains(document.activeElement)) {
      resting.focus();
    }
  }

  /**
   * Desenha uma página que chegou.
   *
   * @param {import('../api/cursor-pager.js').Page<T>} page
   */
  function draw(page) {
    if (page.items.length === 0) {
      redraw(() => render(region, renderEmpty()));
    } else {
      redraw(() => {
        render(list, ...page.items.map(renderItem));
        render(region, list);
      }, list);
    }
    region.removeAttribute('aria-busy');
    control.update(page);
    if (page.restarted) {
      showToast({
        title: 'A lista voltou para a primeira página',
        message: 'A posição em que você estava deixou de valer.',
      });
    }
  }

  /** Troca a lista pelo estado de erro; tentar de novo a recomeça. */
  function fail(error) {
    if (isCancellation(error)) {
      return;
    }
    region.removeAttribute('aria-busy');
    if (onFailure?.(error)) {
      return;
    }
    control.update({ pageNumber: 1, hasPrevious: false, hasNext: false });
    redraw(() => render(region, errorState(error, { headingLevel: 3, onRetry: () => open() })));
  }

  /** Segue um movimento da paginação; um que falha deixa a página que estava na tela. */
  async function move(moving) {
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await moving);
    } catch (error) {
      if (isCancellation(error)) {
        return;
      }
      region.removeAttribute('aria-busy');
      control.setBusy(false);
      if (onFailure?.(error)) {
        return;
      }
      if (!isAnnouncedSessionLoss(error)) {
        const { title, message } = describeError(error);
        showToast({ variant: 'danger', title, message });
      }
    }
  }

  async function open() {
    redraw(() => render(region, skeleton(loadingLabel)));
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await pager.first());
    } catch (error) {
      fail(error);
    }
  }

  async function refresh() {
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await pager.reload());
    } catch (error) {
      fail(error);
    }
  }

  return { element, open, refresh, cancel: () => pager.cancel() };
}
