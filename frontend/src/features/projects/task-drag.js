/**
 * Mover um cartão do quadro arrastando-o para outra coluna.
 *
 * Um extra para quem usa mouse, nunca o único caminho: as mesmas mudanças são botões no cartão e no
 * diálogo da tarefa. É assim que se fazem pelo teclado, com um leitor de tela e, como os
 * navegadores divergem sobre se um toque inicia o arrastar e soltar, com o dedo.
 *
 * - Só as colunas que o ciclo de vida permite aceitam o cartão (task-view.js). Elas são marcadas
 *   enquanto ele está no ar, e as outras não o recebem: soltar onde só poderia haver recusa não é
 *   oferecido.
 * - Soltar pede a mesma mudança de situação que o botão pede, pela mesma função, com a mesma
 *   confirmação antes de um cancelamento.
 * - Soltar em qualquer outro lugar não muda nada.
 * - Um cartão redesenhado enquanto está no ar não está mais sendo arrastado (`settle`): ele saiu da
 *   página, o navegador pode nunca avisar que o arraste terminou, e as colunas ficariam marcadas.
 */
import { movesFrom } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** As classes das colunas enquanto um cartão está no ar (components.css). */
const ACCEPTS = 'nx-board__column--accepts';
const OVER = 'nx-board__column--over';
/** A classe do cartão que está no ar. */
const DRAGGED = 'nx-task--dragged';

/**
 * Cria o arrastar e soltar de um quadro.
 *
 * @param {object} options
 * @param {(task: Task, to: TaskStatus, button: HTMLButtonElement) => void} options.onDrop pede a
 *   mudança de situação; `button` é o do cartão, que mostra que está trabalhando
 * @returns {{
 *   column: (element: HTMLElement, status: TaskStatus) => void,
 *   card: (element: HTMLElement, task: Task, button: HTMLButtonElement) => void,
 *   settle: () => void,
 * }} `column` torna uma coluna capaz de receber cartões; `card` torna um cartão arrastável;
 *   `settle` encerra o arraste de um cartão que um redesenho levou embora
 */
export function createTaskDrag({ onDrop }) {
  /** As colunas do quadro, pela situação que cada uma guarda. */
  const columns = /** @type {Map<TaskStatus, HTMLElement>} */ (new Map());
  /** O cartão no ar; null quando não há nenhum. */
  let dragged =
    /** @type {{ task: Task, element: HTMLElement, button: HTMLButtonElement } | null} */ (null);

  /** Diz se o cartão no ar pode ir para uma coluna. */
  const accepts = (status) =>
    dragged !== null && movesFrom(dragged.task.status).some(({ to }) => to === status);

  /** Encerra um arraste, onde quer que ele tenha terminado. */
  function finish() {
    dragged?.element.classList.remove(DRAGGED);
    dragged = null;
    for (const element of columns.values()) {
      element.classList.remove(ACCEPTS, OVER);
    }
  }

  return {
    column(element, status) {
      columns.set(status, element);
      element.addEventListener('dragover', (event) => {
        if (!accepts(status)) {
          return;
        }
        // Cancelar o evento é como um lugar diz que recebe o que está sobre ele.
        event.preventDefault();
        if (event.dataTransfer) {
          event.dataTransfer.dropEffect = 'move';
        }
        element.classList.add(OVER);
      });
      element.addEventListener('dragleave', (event) => {
        // Também é disparado quando o ponteiro passa da coluna para algo dentro dela.
        if (!element.contains(/** @type {Node | null} */ (event.relatedTarget))) {
          element.classList.remove(OVER);
        }
      });
      element.addEventListener('drop', (event) => {
        if (dragged === null || !accepts(status)) {
          return;
        }
        event.preventDefault();
        const { task, button } = dragged;
        finish();
        onDrop(task, status, button);
      });
    },
    card(element, task, button) {
      element.draggable = true;
      element.addEventListener('dragstart', (event) => {
        dragged = { task, element, button };
        // Alguns navegadores não iniciam um arraste sem dados. O título é o que a pessoa vê se
        // mover.
        event.dataTransfer?.setData('text/plain', task.title);
        if (event.dataTransfer) {
          event.dataTransfer.effectAllowed = 'move';
        }
        element.classList.add(DRAGGED);
        for (const [status, column] of columns) {
          column.classList.toggle(ACCEPTS, accepts(status));
        }
      });
      element.addEventListener('dragend', finish);
    },
    settle() {
      if (dragged !== null && !dragged.element.isConnected) {
        finish();
      }
    },
  };
}
