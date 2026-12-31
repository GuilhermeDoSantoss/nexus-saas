/**
 * Uma tarefa inteira: o diálogo que um clique no título dela abre.
 *
 * Ele lê a tarefa ao abrir, então o que mostra é atual e traz a etiqueta da versão, e oferece o que
 * a pessoa pode fazer com ela: toda mudança de situação que o ciclo de vida permite, e a edição.
 *
 * - Uma mudança de situação feita aqui nomeia a versão mostrada aqui. Quando ela não é mais a
 *   vigente, a mudança não é feita: o diálogo mostra a tarefa como está, diz o que aconteceu, e a
 *   pessoa decide de novo (task-move.js).
 * - Cancelar pergunta antes, neste mesmo diálogo: um segundo por cima quebraria o confinamento do
 *   foco dos dois (dialog.js).
 * - Com uma mudança em andamento o diálogo não pode ser deixado, porque a resposta aparece aqui e
 *   em mais nenhum lugar. Ler não prende nada: o diálogo pode ser fechado enquanto a tarefa
 *   carrega.
 * - A edição abre no lugar deste diálogo, sobre a versão que ele mostrava.
 * - A página é lida de novo depois que este diálogo fechou, nunca embaixo dele: depois de uma
 *   mudança, depois de uma recusa, e quando a tarefa se mostrou mais nova aqui do que na página.
 */
import { CircleAlert, Info, Pencil } from 'lucide';
import { OUTCOME_UNKNOWN_TITLE, describeError } from '../../shared/api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { openDialog } from '../../shared/components/dialog.js';
import { errorState } from '../../shared/components/error-state.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { calendarDayElement, dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { cancellationQuestion, describeSuperseded, moveTask } from './task-move.js';
import { TASK_MESSAGES, isOverdue, movesFrom, overdueBadge, taskStatusBadge } from './task-view.js';
import { readTask } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./task-view.js').TaskMove} TaskMove */

/**
 * A resposta da mudança se perdeu e a tarefa, lida em seguida, não mostrou a mudança feita
 * (task-move.js). A pessoa pode pedir de novo sem risco: um segundo pedido sobre a mesma versão é
 * recusado se o primeiro tiver valido.
 */
const MOVE_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a situação da tarefa pode ter mudado ou não. Pedir de novo é seguro: o Nexus confere a versão da tarefa antes de mudar a situação.',
};

/** Um dado da tarefa: o que ele é, e o valor. */
const fact = (term, value) => detailItem(term, value, { className: 'nx-task-details__value' });

/** Uma linha que conta o que foi feito de um pedido, anunciada quando aparece. */
const outcome = ({ variant, title, message, supportCode = null }) =>
  el(
    'div',
    {
      className: `alert alert-${variant} nx-alert mb-0`,
      attrs: { role: variant === 'danger' ? 'alert' : 'status' },
    },
    [
      icon(variant === 'danger' ? CircleAlert : Info, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('p', { className: 'alert-heading', text: title }),
        el('p', { text: message }),
        supportCode &&
          el('p', { className: 'small' }, [
            'Código de suporte: ',
            el('span', { className: 'nx-code', text: supportCode }),
          ]),
      ]),
    ],
  );

/**
 * Abre o diálogo de uma tarefa.
 *
 * @param {object} context
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope a
 *   organização na tela
 * @param {string} context.projectId identificador do projeto
 * @param {Pick<Task, 'id' | 'title' | 'updatedAt'>} context.task a tarefa, como a página a listou
 * @param {string} context.ownId identificador de quem entrou
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory os
 *   nomes das pessoas
 * @param {(task: Task) => boolean} context.mayMove se a pessoa recebe a oferta de mudar a situação
 *   de uma tarefa
 * @param {() => boolean} context.mayEdit se a pessoa recebe a oferta de editar
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que o diálogo pede à página
 * @param {(shown: { value: Task, etag: string }, stale: boolean) => void} context.onEdit chamado
 *   depois que este diálogo se foi, para editar a versão que ele mostrava; `stale` diz que a página
 *   atrás é mais antiga do que o que foi mostrado
 * @param {(error: unknown) => void} context.onRefused chamado com o motivo da recusa de uma mudança
 *   de situação, que pode ser notícia sobre o projeto ou sobre o papel da pessoa
 * @param {() => void} context.onChanged chamado depois que este diálogo se foi, quando as tarefas
 *   da página não estão mais como foram lidas
 * @returns {void}
 */
export function openTaskDetails({
  scope,
  projectId,
  task: listed,
  ownId,
  directory,
  mayMove,
  mayEdit,
  page,
  onEdit,
  onRefused,
  onChanged,
}) {
  /** A versão na tela; null até a tarefa ser lida. */
  let shown = /** @type {{ value: Task, etag: string } | null} */ (null);
  /** Se já se sabe que as tarefas atrás do diálogo são antigas. */
  let stale = false;
  /** Se o diálogo foi deixado pela edição, que então cuida da página. */
  let editing = false;
  const latest = createLatestOnly();

  const dialog = openDialog({ title: listed.title, content: [loading()] });

  /**
   * Prende o diálogo enquanto uma mudança está em andamento, e o solta: nada mais pode ser pedido
   * nesse meio tempo, e a resposta tem onde aparecer.
   */
  function hold(held) {
    dialog.setDismissible(!held);
    for (const button of dialog.element.querySelectorAll('.modal-body button')) {
      /** @type {HTMLButtonElement} */ (button).disabled = held;
    }
  }

  /** O que aparece enquanto a tarefa é lida. */
  function loading() {
    return el('div', { className: 'placeholder-glow', attrs: { role: 'status' } }, [
      el('span', { className: 'visually-hidden', text: 'Carregando a tarefa' }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
    ]);
  }

  /** Quem é uma pessoa, em um dado da tarefa. */
  const person = (identityId) =>
    `${directory.nameOf(identityId)}${identityId === ownId ? ' (você)' : ''}`;

  /**
   * Os dados da tarefa.
   *
   * @param {Task} task
   */
  const facts = (task) =>
    el('dl', { className: 'nx-detail-list nx-task-details__facts' }, [
      fact('Situação', [taskStatusBadge(task.status), isOverdue(task) && overdueBadge()]),
      fact('Responsável', task.assigneeId === null ? 'Sem responsável' : person(task.assigneeId)),
      fact('Prazo', calendarDayElement(task.dueDate) ?? 'Sem prazo'),
      fact('Criada em', [dateElement(task.createdAt), ` por ${person(task.createdBy)}`]),
      task.updatedAt !== task.createdAt &&
        fact('Atualizada em', dateElement(task.updatedAt, { withTime: true })),
    ]);

  /**
   * Mostra a última versão lida, e o que foi feito do último pedido quando há algo a dizer sobre
   * ele.
   *
   * @param {{ variant: 'info' | 'danger', title: string, message: string, supportCode?: string |
   *   null } | null} [news]
   */
  function draw(news = null) {
    const { value: task } = /** @type {{ value: Task }} */ (shown);
    const moves = mayMove(task) ? movesFrom(task.status) : [];
    const buttons = moves.map((move, index) => moveButton(move, index === 0));
    dialog.replace({
      title: task.title,
      content: [
        el('div', { className: 'nx-stack' }, [
          news && outcome(news),
          facts(task),
          // Não é uma região: a página atrás tem uma chamada "Descrição", que é a do projeto.
          el('div', {}, [
            el('h3', { className: 'nx-task-details__title', text: 'Descrição' }),
            // Dado digitado por uma pessoa: escrito como texto, com as quebras de linha com que foi
            // digitado.
            task.description
              ? el('p', { className: 'nx-project__description-text', text: task.description })
              : el('p', {
                  className: 'text-secondary mb-0',
                  text: 'Esta tarefa não tem descrição.',
                }),
          ]),
          // As mudanças de situação separadas da edição: as primeiras são feitas na hora.
          buttons.length > 0 &&
            el('div', { attrs: { role: 'group', 'aria-labelledby': 'task-moves-title' } }, [
              el('h3', {
                className: 'nx-task-details__title',
                text: 'Mudar a situação',
                attrs: { id: 'task-moves-title' },
              }),
              el('div', { className: 'nx-form-actions' }, buttons),
            ]),
          mayEdit() && el('div', { className: 'nx-task-details__edit' }, [editButton()]),
        ]),
      ],
      // No diálogo, e não no primeiro botão dele, que muda a tarefa: um segundo Enter no título que
      // o abriu iniciaria ou concluiria a tarefa.
      initialFocus: dialog.element,
    });
  }

  /** Lê a tarefa e a mostra; uma falha aparece no lugar dela, com um jeito de tentar de novo. */
  async function read() {
    dialog.replace({
      title: listed.title,
      content: [loading()],
      // "Tentar novamente" foi embora com o erro de que fazia parte: o foco fica no diálogo.
      initialFocus: dialog.element,
    });
    try {
      shown = await latest.run(async (signal) => {
        const answer = await readTask(scope, projectId, listed.id, { signal });
        // Quem a criou pode ser alguém que a página ainda não nomeou.
        await directory.resolve(
          [answer.value.assigneeId, answer.value.createdBy].filter((id) => id !== null),
          signal,
        );
        return answer;
      });
      // Alguém mudou a tarefa depois que a página a listou.
      stale ||= shown.value.updatedAt !== listed.updatedAt;
      draw();
    } catch (error) {
      if (isCancellation(error)) {
        return;
      }
      if (page.leavesPage(error)) {
        dialog.close();
        return;
      }
      dialog.replace({
        title: listed.title,
        content: [
          errorState(error, {
            headingLevel: 3,
            messages: TASK_MESSAGES,
            onRetry: () => void read(),
          }),
        ],
      });
    }
  }

  /** O botão de uma mudança de situação. */
  function moveButton(move, usual) {
    const destructive = move.to === 'CANCELED';
    const className = usual ? 'btn-primary' : destructive ? 'btn-outline-danger' : 'btn-secondary';
    const button = /** @type {HTMLButtonElement} */ (
      el('button', { className: `btn ${className}`, text: move.label, attrs: { type: 'button' } })
    );
    button.addEventListener('click', () => (destructive ? ask(move) : void send(move, button)));
    return button;
  }

  /** O botão que troca este diálogo pela edição. */
  function editButton() {
    const button = el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(Pencil),
      el('span', { text: 'Editar tarefa' }),
    ]);
    button.addEventListener('click', () => {
      editing = true;
      dialog.close();
    });
    return button;
  }

  /**
   * Pergunta antes da mudança de situação que não tem volta.
   *
   * @param {TaskMove} move
   */
  function ask(move) {
    const { value: task } = /** @type {{ value: Task }} */ (shown);
    const { title, message, confirmLabel, cancelLabel } = cancellationQuestion(task);
    const confirm = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-danger',
        text: confirmLabel,
        attrs: { type: 'button' },
      })
    );
    const back = el('button', {
      className: 'btn btn-secondary',
      text: cancelLabel,
      attrs: { type: 'button' },
    });
    confirm.addEventListener('click', () => void send(move, confirm));
    back.addEventListener('click', () => draw());
    dialog.replace({
      title,
      content: [
        el('div', { className: 'nx-stack' }, [
          el('p', { className: 'mb-0', text: message }),
          el('div', { className: 'nx-form-actions' }, [back, confirm]),
        ]),
      ],
      // A escolha segura, como em toda confirmação.
      initialFocus: back,
    });
  }

  /**
   * Faz uma mudança de situação sobre a versão mostrada.
   *
   * @param {TaskMove} move
   * @param {HTMLButtonElement} button o controle que foi acionado
   */
  async function send(move, button) {
    const { value: task, etag } = /** @type {{ value: Task, etag: string }} */ (shown);
    /** @type {import('./task-move.js').MoveOutcome | undefined} */
    let answer;
    hold(true);
    // O botão que foi acionado é o que mostra a espera (busy-button.js).
    button.disabled = false;
    const sent = await attempt(
      button,
      async () => {
        answer = await moveTask(scope, projectId, { task, etag, to: move.to });
      },
      report,
    );
    if (!sent || !answer) {
      return;
    }
    stale = true;
    if (answer.moved) {
      showToast({ variant: 'success', title: move.done, message: task.title });
      dialog.close();
      return;
    }
    shown = { value: answer.value, etag: answer.etag };
    draw(describeSuperseded(task, answer.value, move.to));
  }

  /**
   * Diz à pessoa por que uma mudança de situação não foi feita, ou que não se sabe se foi.
   *
   * @param {unknown} error o que a requisição lançou
   */
  function report(error) {
    hold(false);
    if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
      return;
    }
    if (page.leavesPage(error)) {
      dialog.close();
      return;
    }
    if (error instanceof ApiError && error.code === 'project.archived') {
      // Não há mais o que fazer com a tarefa: a página diz por quê, e a mostra. Dizer isso lê a
      // página inteira de novo; por isso o fechamento não pede mais nada.
      stale = false;
      dialog.close();
      void dialog.closed.then(() => page.reportFailure(error, TASK_MESSAGES));
      return;
    }
    onRefused(error);
    // Seja qual for a recusa, o que está na página pode ser o que levou a pessoa a pedir.
    stale = true;
    draw({
      variant: 'danger',
      ...describeError(error, { messages: TASK_MESSAGES, unknownOutcome: MOVE_UNCONFIRMED }),
    });
  }

  dialog.closed.then(() => {
    latest.cancel();
    if (editing && shown) {
      onEdit(shown, stale);
    } else if (stale) {
      onChanged();
    }
  });
  void read();
}
