/**
 * Moving a card of the board by dragging it to another column.
 *
 * An extra for whoever uses a mouse, never the only way: the same changes are buttons on the card
 * and in the dialog of the task, which is how they are made with a keyboard, with a screen reader
 * and, since browsers differ in whether a touch starts their drag and drop, with a finger.
 *
 * - Only the columns the life cycle allows accept the card (task-view.js). They are marked while
 *   it is in the air, and the others do not take it: a drop that could only be refused is not
 *   offered.
 * - A drop asks for the same change of state the button asks for, through the same function, with
 *   the same confirmation before a cancellation.
 * - Dropping anywhere else changes nothing.
 * - A card that is redrawn while it is in the air is no longer being dragged (`settle`): it left
 *   the page, so the browser may never say that the drag ended, and the columns would stay marked.
 */
import { movesFrom } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** Classes of the columns while a card is in the air (components.css). */
const ACCEPTS = 'nx-board__column--accepts';
const OVER = 'nx-board__column--over';
/** Class of the card in the air. */
const DRAGGED = 'nx-task--dragged';

/**
 * Creates the drag and drop of one board.
 *
 * @param {object} options
 * @param {(task: Task, to: TaskStatus, button: HTMLButtonElement) => void} options.onDrop asks
 *   for the change of state; `button` is the one of the card, which shows it is working
 * @returns {{
 *   column: (element: HTMLElement, status: TaskStatus) => void,
 *   card: (element: HTMLElement, task: Task, button: HTMLButtonElement) => void,
 *   settle: () => void,
 * }} `column` makes a column able to take cards; `card` makes a card able to be dragged; `settle`
 *   ends the drag of a card that a redraw took away
 */
export function createTaskDrag({ onDrop }) {
  /** The columns of the board, by the state each holds. */
  const columns = /** @type {Map<TaskStatus, HTMLElement>} */ (new Map());
  /** The card in the air; null when none is. */
  let dragged =
    /** @type {{ task: Task, element: HTMLElement, button: HTMLButtonElement } | null} */ (null);

  /** Whether the card in the air may go to a column. */
  const accepts = (status) =>
    dragged !== null && movesFrom(dragged.task.status).some(({ to }) => to === status);

  /** Ends a drag, wherever it ended. */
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
        // Cancelling the event is how a place says that it takes what is over it.
        event.preventDefault();
        if (event.dataTransfer) {
          event.dataTransfer.dropEffect = 'move';
        }
        element.classList.add(OVER);
      });
      element.addEventListener('dragleave', (event) => {
        // Also fired when the pointer goes from the column to something inside it.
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
        // Some browsers start no drag without data. The title is what the person sees moving.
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
