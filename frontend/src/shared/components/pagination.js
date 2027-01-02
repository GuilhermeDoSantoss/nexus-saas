/**
 * O anterior e o próximo de uma lista paginada.
 *
 * As listas da API são paginadas por cursor (docs/api/PAGINATION.md): há uma próxima página ou não
 * há, e não existe total. Por isso o controle oferece dois movimentos e diz que página está na
 * tela; ele nunca mostra números de página para onde saltar, porque a API não poderia atendê-los.
 *
 * - Dois botões de verdade dentro de um `nav` com nome: eles agem sobre a página, e não navegam.
 * - Um movimento que não existe é um botão desabilitado, e não escondido, para o controle manter a
 *   forma enquanto a pessoa passa as páginas.
 * - Enquanto uma página carrega, os dois botões ficam desabilitados e o que foi apertado mostra que
 *   está trabalhando: um segundo clique não pode pedir a página depois da que ainda carrega.
 * - A página na tela é anunciada quando muda (`role="status"`), que é como quem usa leitor de tela
 *   descobre que a lista abaixo foi trocada.
 * - O foco é mantido: quando o botão apertado fica desabilitado (chegou-se à última página), o foco
 *   vai para o outro botão, em vez de cair no topo do documento.
 * - Uma lista que cabe em uma página não mostra controle nenhum. Quando o controle some enquanto
 *   tem o foco (a lista encolheu para uma página), o foco vai para a lista que ele paginava.
 *
 * O controle não guarda dados e não decide nada: o paginador (cursor-pager.js) sabe a posição, e a
 * tela desenha os itens.
 */
import { ChevronLeft, ChevronRight } from 'lucide';
import { el } from '../utils/dom.js';
import { setButtonBusy } from './busy-button.js';
import { icon } from './icon.js';

/**
 * Cria o controle de uma lista.
 *
 * @param {object} options
 * @param {string} options.label o nome acessível da navegação, que nomeia a lista ("Páginas da
 *   lista de projetos")
 * @param {() => void} options.onPrevious chamada quando a pessoa quer a página anterior
 * @param {() => void} options.onNext chamada quando a pessoa quer a página seguinte
 * @param {HTMLElement} [options.list] a lista que este controle pagina, capaz de receber o foco
 *   (`tabindex="-1"`): para onde o foco vai quando o controle some enquanto o tem
 * @returns {{
 *   element: HTMLElement,
 *   update: (page: { pageNumber: number, hasPrevious: boolean, hasNext: boolean }) => void,
 *   setBusy: (busy: boolean) => void,
 * }} `update` mostra a posição de uma página que chegou e encerra o estado de ocupado;
 *   `setBusy(false)` o encerra depois de um movimento que falhou, deixando a posição como estava
 */
export function paginationControl({ label, onPrevious, onNext, list }) {
  const previous = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(ChevronLeft),
      el('span', { text: 'Anterior' }),
    ])
  );
  const next = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      el('span', { text: 'Próxima' }),
      icon(ChevronRight),
    ])
  );
  const status = el('p', { className: 'nx-pagination__status', attrs: { role: 'status' } });
  const element = el('nav', { className: 'nx-pagination', attrs: { 'aria-label': label } }, [
    status,
    el('div', { className: 'nx-pagination__actions' }, [previous, next]),
  ]);
  element.hidden = true;

  /** O que a última página que chegou permite; restaurado quando um movimento falha. */
  let available = { hasPrevious: false, hasNext: false };
  /** O botão cujo movimento está em andamento, para o foco poder ficar onde a pessoa estava. */
  let pressed = /** @type {HTMLButtonElement | null} */ (null);

  /**
   * Inicia um movimento: as duas direções ficam bloqueadas até a página chegar ou o movimento
   * falhar.
   */
  function start(button, move) {
    pressed = button;
    setButtonBusy(button, true);
    previous.disabled = true;
    next.disabled = true;
    move();
  }

  /**
   * Encerra o estado de ocupado e devolve o foco a um botão que possa recebê-lo.
   *
   * O foco só é restaurado quando ainda está onde o movimento o deixou: no botão apertado, ou em
   * lugar nenhum, que é onde alguns navegadores o põem quando o botão focado é desabilitado. Uma
   * pessoa que foi para outro controle enquanto a página carregava mantém o foco lá.
   */
  function settle() {
    setButtonBusy(previous, false);
    setButtonBusy(next, false);
    previous.disabled = !available.hasPrevious;
    next.disabled = !available.hasNext;
    if (pressed) {
      const focused = document.activeElement;
      if (focused === pressed || focused === document.body || focused === null) {
        const target = [pressed, pressed === next ? previous : next].find(
          (button) => !button.disabled,
        );
        target?.focus();
      }
      pressed = null;
    }
  }

  previous.addEventListener('click', () => start(previous, onPrevious));
  next.addEventListener('click', () => start(next, onNext));

  return {
    element,
    update({ pageNumber, hasPrevious, hasNext }) {
      available = { hasPrevious, hasNext };
      const gone = !hasPrevious && !hasNext;
      // Perguntado antes de o controle ser escondido: um elemento escondido não pode ter o foco, e
      // um navegador pode já tê-lo soltado quando o botão apertado foi desabilitado.
      const focused = document.activeElement;
      const heldFocus =
        element.contains(focused) ||
        (pressed !== null && (focused === document.body || focused === null));
      element.hidden = gone;
      status.textContent = `Página ${pageNumber}`;
      settle();
      if (gone && heldFocus) {
        list?.focus();
      }
    },
    setBusy(busy) {
      if (busy) {
        previous.disabled = true;
        next.disabled = true;
      } else {
        settle();
      }
    },
  };
}
