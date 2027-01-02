/**
 * Uma tarefa, como o quadro e a lista a mostram: o título, quem a faz, quando vence, e o próximo
 * passo usual em um clique.
 *
 * - O título é um botão: ele abre a tarefa (task-details.js), onde está tudo sobre ela e onde toda
 *   mudança de situação é oferecida. Um cartão oferece só o próximo passo usual, para que terminar
 *   uma tarefa seja um clique e uma coluna de cartões não vire uma parede de botões.
 * - Esse botão diz o que faz e com que tarefa ("Concluir", com o nome "Concluir Revisar o
 *   contrato"): um leitor de tela lista vários deles, e o controle por voz encontra cada um pelas
 *   palavras escritas nele.
 * - A situação é escrita em um item da lista. No quadro, quem a diz é a coluna, e a palavra "Prazo"
 *   fica a cargo do calendário ao lado da data: um cartão tem pouca largura. O leitor de tela ouve
 *   a palavra nos dois.
 * - Títulos e nomes são dados digitados por pessoas, escritos como texto.
 */
import { CalendarDays, UserRound } from 'lucide';
import { avatar } from '../../shared/components/avatar.js';
import { icon } from '../../shared/components/icon.js';
import { calendarDayElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { isOverdue, movesFrom, overdueBadge, taskStatusBadge } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * O que um cartão pede à tela em que está.
 *
 * @typedef {object} TaskActions
 * @property {string} ownId o identificador da pessoa conectada
 * @property {import('../../shared/api/people-directory.js').PeopleDirectory} directory os nomes das
 *   pessoas
 * @property {(task: Task) => boolean} mayMove se a pessoa recebe a oferta de mudar a situação desta
 *   tarefa (permissions.js)
 * @property {(task: Task) => void} open mostra a tarefa inteira
 * @property {(task: Task, to: TaskStatus, button: HTMLButtonElement) => void} move pede uma mudança
 *   de situação; `button` mostra que está trabalhando
 * @property {(task: Task) => boolean} justMoved se a tarefa acabou de mudar de situação nesta tela, e
 *   o item dela chega com um destaque (motion.css)
 */

/**
 * Quem faz a tarefa: o avatar e o nome, ou que ninguém a faz.
 *
 * @param {Task} task
 * @param {TaskActions} actions
 * @returns {HTMLElement}
 */
function assigneeLine({ assigneeId }, { ownId, directory }) {
  if (assigneeId === null) {
    return el('p', { className: 'nx-task__fact' }, [
      icon(UserRound),
      el('span', { text: 'Sem responsável' }),
    ]);
  }
  const name = directory.nameOf(assigneeId);
  return el('p', { className: 'nx-task__fact' }, [
    avatar({ name: directory.knownName(assigneeId), size: 'sm' }),
    el('span', {}, [
      el('span', { className: 'visually-hidden', text: 'Responsável: ' }),
      assigneeId === ownId ? `${name} (você)` : name,
    ]),
  ]);
}

/**
 * Quando a tarefa vence, com destaque quando o dia passou e o trabalho não terminou; null para uma
 * tarefa sem prazo.
 *
 * @param {Task} task
 * @param {boolean} inList se há espaço para escrever o que a data é
 * @returns {HTMLElement | null}
 */
function dueLine(task, inList) {
  const day = calendarDayElement(task.dueDate);
  return (
    day &&
    el('p', { className: 'nx-task__fact' }, [
      icon(CalendarDays),
      el('span', { className: 'nx-task__due' }, [
        el('span', {}, [
          el('span', { className: inList ? '' : 'visually-hidden', text: 'Prazo: ' }),
          day,
        ]),
        isOverdue(task) && overdueBadge(),
      ]),
    ])
  );
}

/**
 * Desenha uma tarefa.
 *
 * @param {Task} task a tarefa, como a lista a respondeu
 * @param {TaskActions} actions
 * @param {object} [options]
 * @param {boolean} [options.inList] se o item é uma linha da lista, com a situação escrita nele, e
 *   não um cartão do quadro; por padrão, false
 * @returns {{ element: HTMLElement, move: HTMLButtonElement | null }} o item, um `<li>`, e o botão
 *   do próximo passo usual, null quando a pessoa não recebe nenhum
 */
export function taskEntry(task, actions, { inList = false } = {}) {
  const title = el('button', {
    className: 'nx-task__title',
    text: task.title,
    attrs: { type: 'button' },
  });
  title.addEventListener('click', () => actions.open(task));

  const [next] = actions.mayMove(task) ? movesFrom(task.status) : [];
  let move = /** @type {HTMLButtonElement | null} */ (null);
  if (next) {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-sm btn-secondary',
        text: next.label,
        attrs: { type: 'button', 'aria-label': `${next.label} ${task.title}` },
      })
    );
    button.addEventListener('click', () => actions.move(task, next.to, button));
    move = button;
  }

  const arrived = actions.justMoved(task);
  const classes = [
    'nx-task',
    arrived && 'nx-task--arrived',
    arrived && task.status === 'DONE' && 'nx-task--completed',
  ];
  const element = el('li', { className: classes.filter(Boolean).join(' ') }, [
    el('div', { className: 'nx-task__body' }, [
      title,
      el('div', { className: 'nx-task__facts' }, [
        dueLine(task, inList),
        assigneeLine(task, actions),
      ]),
    ]),
    (inList || move) &&
      el('div', { className: 'nx-task__aside' }, [inList && taskStatusBadge(task.status), move]),
  ]);
  return { element, move };
}
