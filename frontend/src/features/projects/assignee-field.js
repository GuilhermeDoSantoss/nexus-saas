/**
 * The choice of who does a task, in the forms that create and edit one.
 *
 * Who may be chosen takes two reads to know (project-people.js), and a form must not wait for
 * them: it opens at once, with nobody and whoever does the task today, and the others arrive.
 * When they cannot be read the form still works, keeps the assignee as it is and says why there
 * is no choice to make; the rest of the task can be saved.
 *
 * Whoever does the task today stays among the choices even when they could no longer be chosen
 * (the assignee of a finished task who became a leitor). Taken out, the field would show another
 * value, and saving the title would silently change the assignee.
 */
import { selectField, selectOption } from '../../shared/components/fields.js';
import { isResourceId } from '../../shared/utils/identifiers.js';

const READY_HELP =
  'Participantes deste projeto que podem receber tarefas. O papel de leitor não recebe.';
const LOADING_HELP = 'Carregando quem pode receber a tarefa.';
const UNAVAILABLE_HELP =
  'Não foi possível carregar quem pode receber a tarefa. O resto pode ser salvo: escolha o responsável depois.';

/**
 * Creates the field.
 *
 * @param {object} options
 * @param {string} options.idPrefix prefix of the identifiers, unique in the page
 * @param {(identityId: string) => string} options.nameOf the name a person is shown by
 * @param {string} options.ownId identifier of the signed-in person, marked as such
 * @returns {{
 *   group: HTMLElement,
 *   input: HTMLSelectElement,
 *   read: () => string | null,
 *   show: (identityId: string | null) => void,
 *   describe: (identityId: string | null) => string,
 *   fill: (reading: Promise<Array<{ identityId: string }>>) => Promise<void>,
 * }} `read` and `show` work with the identifier of the person, null for nobody; `fill` offers
 *   the people a read brings, keeping what is chosen, and rejects with what the read threw after
 *   saying in the field that there is no choice to make
 */
export function assigneeField({ idPrefix, nameOf, ownId }) {
  const { group, input } = selectField({
    idPrefix,
    name: 'assigneeId',
    label: 'Responsável',
    help: LOADING_HELP,
    choices: [],
  });
  const help = /** @type {HTMLElement} */ (group.querySelector('.form-text'));
  /** Everybody offered so far, whoever does the task today included. */
  const offered = /** @type {Set<string>} */ (new Set());

  const describe = (identityId) =>
    identityId === null
      ? 'Sem responsável'
      : `${nameOf(identityId)}${identityId === ownId ? ' (você)' : ''}`;

  /** Writes the choices, with one of them taken. */
  function draw(chosen) {
    const people = Array.from(offered, (id) => ({ value: id, label: describe(id) })).sort((a, b) =>
      a.label.localeCompare(b.label, 'pt-BR'),
    );
    input.replaceChildren(
      ...[{ value: '', label: describe(null) }, ...people].map((choice) => selectOption(choice)),
    );
    input.value = chosen ?? '';
  }
  draw(null);

  const read = () => input.value || null;
  return {
    group,
    input,
    read,
    show(identityId) {
      if (identityId !== null) {
        offered.add(identityId);
      }
      draw(identityId);
    },
    describe,
    async fill(reading) {
      try {
        for (const { identityId } of await reading) {
          if (isResourceId(identityId)) {
            offered.add(identityId);
          }
        }
        draw(read());
        help.textContent = READY_HELP;
      } catch (error) {
        help.textContent = UNAVAILABLE_HELP;
        throw error;
      }
    },
  };
}
