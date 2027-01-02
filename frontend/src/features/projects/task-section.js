/**
 * As tarefas do projeto na tela: as duas formas de vê-las, os filtros e o que cada papel faz com
 * elas.
 *
 * Parte da página do projeto (project-page.js), que explica as regras da página. O que é próprio
 * desta parte:
 *
 *   quem enxerga o projeto          vê todas as tarefas dele, em quadro (task-board.js) ou em lista
 *                                   (task-list.js), e abre cada uma (task-details.js)
 *   proprietário, administrador,    criam, editam e atribuem tarefas (task-form.js) e mudam a
 *   gestor                          situação de qualquer uma (task-move.js)
 *   membro                          muda a situação das tarefas atribuídas a ele
 *   leitor                          não altera nada
 *
 * - O que é oferecido é uma cortesia (permissions.js); o backend julga cada requisição.
 * - Mudar uma tarefa não muda mais nada na página, então só as tarefas são lidas de novo; depois de
 *   uma mudança de situação pedida em um cartão, só as colunas envolvidas. Uma recusa pode ser
 *   novidade sobre o próprio projeto (arquivado) ou sobre o papel da pessoa, e aí a página inteira
 *   é lida de novo.
 * - A seção fica fora da região viva da página, como as listas (paged-list.js): uma mudança de
 *   situação faria os números de duas colunas serem lidos em voz alta junto do aviso que já diz o
 *   que aconteceu.
 * - A página nunca reenvia nada. Uma tarefa que mudou antes de uma requisição chegar a ela é
 *   mostrada como está agora, e a pessoa decide.
 * - Um projeto arquivado é só leitura: as tarefas dele são mostradas, e nada é oferecido.
 */
import { Plus } from 'lucide';
import { NAMES_UNAVAILABLE } from '../../shared/api/people-directory.js';
import { holdUntilRedrawn } from '../../shared/components/busy-button.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { canChangeTaskStatus, canManageTasks } from '../../shared/utils/permissions.js';
import { readParticipantIds } from './project-people.js';
import { createTaskBoard } from './task-board.js';
import { openTaskDetails } from './task-details.js';
import {
  MINE,
  assigneeFilter,
  keepTaskSelection,
  statusFilter,
  taskSelectionInAddress,
  viewSwitch,
} from './task-filters.js';
import { askTaskCreation, openTaskEdition } from './task-form.js';
import { createTaskList } from './task-list.js';
import { confirmMove, describeSuperseded, moveTask } from './task-move.js';
import { TASK_MESSAGES, movesFrom } from './task-view.js';
import { listTasks } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */
/** @typedef {import('./projects-api.js').Project} Project */

/** O que se diz, a um papel que não administra as tarefas, sobre o que ele pode fazer com elas. */
const ROLE_NOTES = {
  MEMBER:
    'Com o papel de membro, você muda a situação das tarefas atribuídas a você. As demais alterações ficam com quem administra o projeto.',
  // A lista de participantes, na mesma página, diz por que este papel não recebe os nomes.
  VIEWER:
    'Com o papel de leitor, você acompanha as tarefas sem alterá-las, e cada responsável aparece pelo final do identificador.',
};

/**
 * Cria a seção de tarefas da página.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão da pessoa
 *   conectada
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que a seção pede à página
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory os
 *   nomes das pessoas da organização
 * @param {() => Project} context.project o projeto como a página o leu por último; perguntado a
 *   cada vez, porque a página o relê depois de cada mudança
 * @returns {{
 *   element: HTMLElement,
 *   create: HTMLButtonElement | null,
 *   showProject: () => void,
 *   open: () => void,
 *   refresh: () => void,
 *   cancel: () => void,
 * }} `create` é o botão que inicia uma criação, já na seção, para a página escondê-lo com os outros
 *   controles; `showProject` põe o que a seção diz de acordo com a situação do projeto; `open` lê
 *   as tarefas, `refresh` as lê de novo, `cancel` abandona o que está em andamento
 */
export function createTaskSection({ session, organization, scope, page, directory, project }) {
  const { role } = organization;
  const { identityId: ownId } = session;
  const manages = canManageTasks(role);
  const projectId = project().id;
  const active = () => project().status === 'ACTIVE';
  const mayMove = (task) => active() && canChangeTaskStatus(role, task.assigneeId === ownId);
  const people = createLatestOnly();
  let selection = taskSelectionInAddress();

  /** De quem são as tarefas pedidas à API; null para as de todos. */
  const assigneeId = () => (selection.assignee === MINE ? ownId : selection.assignee);

  // Linhas acima das tarefas: o que o papel pode fazer, e por que há itens sem nome.
  const roleNote = el('p', { className: 'nx-people__note', text: ROLE_NOTES[role] });
  const namesNote = el('p', {
    className: 'nx-people__note',
    text: NAMES_UNAVAILABLE,
    attrs: { hidden: true },
  });

  /**
   * As leituras cujas tarefas na tela têm um responsável sem nome, cada uma pela situação que pediu
   * (null para todas). Guardadas em separado porque as colunas do quadro são lidas em separado: uma
   * cujas tarefas não têm responsável nada sabe dos nomes que faltam em outra.
   *
   * @type {Set<TaskStatus | null>}
   */
  const unnamed = new Set();

  /** Lê uma página de tarefas, com os nomes de quem as faz. */
  async function loadPage({ status, cursor, limit, signal }) {
    const result = /** @type {{ items?: unknown } | null} */ (
      await listTasks(scope, projectId, {
        status,
        assigneeId: assigneeId(),
        cursor,
        limit,
        signal,
      })
    );
    const assignees = (Array.isArray(result?.items) ? result.items : [])
      .map((task) => task?.assigneeId)
      .filter((id) => typeof id === 'string');
    const missing = (await directory.resolve(assignees, signal)) === 'unavailable';
    // Uma leitura abandonada no meio do caminho nada diz sobre o que está na tela.
    if (!signal.aborted) {
      if (missing) {
        unnamed.add(status);
      } else {
        unnamed.delete(status);
      }
      namesNote.hidden = unnamed.size === 0;
    }
    return result;
  }

  /**
   * Lê de novo as tarefas que uma mudança tocou.
   *
   * @param {TaskStatus[]} [statuses] as situações envolvidas; todas, quando não informadas
   * @returns {Promise<void>} termina quando elas estão desenhadas
   */
  async function refreshTasks(statuses) {
    // Uma mudança pode terminar depois de a página mostrar que não há mais nada a mostrar.
    if (!page.hasLeft()) {
      await view.refresh(statuses);
    }
  }

  /**
   * O que um diálogo pede à página: depois de uma mudança, só as tarefas são lidas de novo; depois
   * de uma recusa, a página inteira, porque o motivo pode estar no projeto ou no papel da pessoa.
   */
  function dialogContext() {
    let refused = false;
    return {
      scope,
      projectId,
      ownId,
      directory,
      page: {
        refresh: () => (refused ? page.refresh() : void refreshTasks()),
        leavesPage: page.leavesPage,
      },
      onRefused() {
        refused = true;
      },
    };
  }

  /**
   * As tarefas cuja mudança acabou de ser feita, enquanto as colunas delas são lidas de novo: o cartão
   * é desenhado com um destaque no lugar a que chegou. Várias, porque a pessoa pode mudar outra
   * antes de a primeira ser redesenhada.
   *
   * @type {Set<string>}
   */
  const justMoved = new Set();

  /**
   * Faz uma mudança de situação pedida em um cartão, pelo botão dele ou ao soltá-lo em outra
   * coluna.
   *
   * @param {Task} task a tarefa como o cartão a mostra
   * @param {TaskStatus} to a situação pedida
   * @param {HTMLButtonElement} button o botão do cartão, que mostra que está trabalhando
   */
  async function move(task, to, button) {
    // Um cartão que está sendo mudado, ou que foi e está para ser redesenhado, não aceita outro
    // pedido: seria sobre uma situação que a tarefa já deixou. Soltar um cartão não passa pelo
    // botão, então o botão ocupado não o impede.
    if (button.getAttribute('aria-busy') === 'true' || !(await confirmMove(task, to))) {
      return;
    }
    /** @type {import('./task-move.js').MoveOutcome | undefined} */
    let answer;
    await attempt(
      button,
      async () => {
        answer = await moveTask(scope, projectId, { task, to });
      },
      (error) => page.reportFailure(error, TASK_MESSAGES),
    );
    if (!answer) {
      return;
    }
    if (answer.moved) {
      justMoved.add(task.id);
      const made = movesFrom(task.status).find((offered) => offered.to === to);
      showToast({
        variant: 'success',
        title: made?.done ?? 'Tarefa atualizada',
        // O título que ela tem agora: alguém pode tê-la renomeado depois que o cartão foi
        // desenhado.
        message: answer.value.title,
      });
    } else {
      showToast(describeSuperseded(task, answer.value, to));
    }
    await holdUntilRedrawn(button, refreshTasks([task.status, answer.value.status]));
    justMoved.delete(task.id);
  }

  /** Abre o diálogo de uma tarefa, e a edição quando é para lá que a pessoa segue. */
  function open(task) {
    // Um contexto para os dois: uma recusa recebida no primeiro ainda é novidade quando o segundo
    // fecha.
    const context = dialogContext();
    openTaskDetails({
      scope,
      projectId,
      task,
      ownId,
      directory,
      mayMove,
      mayEdit: () => manages && active(),
      page,
      onEdit: (shown, pageIsStale) =>
        openTaskEdition(context, shown, {
          pageIsStale,
          onSaved: () => showToast({ variant: 'success', title: 'Tarefa atualizada' }),
        }),
      onRefused: context.onRefused,
      onChanged: context.page.refresh,
    });
  }

  const actions = {
    ownId,
    directory,
    mayMove,
    open,
    move,
    justMoved: (/** @type {Task} */ task) => justMoved.has(task.id),
  };

  /** Diz se uma tarefa está entre as que os filtros em uso deixam passar. */
  const isShown = (task) =>
    (selection.assignee === null || task.assigneeId === assigneeId()) &&
    (selection.view === 'board' || selection.status === null || task.status === selection.status);

  /** Abre o formulário que cria uma tarefa. */
  function askCreation() {
    askTaskCreation(dialogContext(), (created) =>
      showToast({
        variant: 'success',
        title: 'Tarefa criada',
        message: isShown(created)
          ? created.title
          : `${created.title}. Ela não aparece com os filtros em uso.`,
      }),
    );
  }

  /** Volta a mostrar todas as tarefas, a partir do estado vazio de uma lista filtrada. */
  function clearFilters() {
    assignees.clear();
    select({ status: null, assignee: null }, { cleared: true });
    // O botão usado some com o estado vazio: o foco vai para os filtros que a pessoa acabou de
    // limpar, e não para o topo do documento.
    assignees.element.querySelector('select')?.focus();
  }

  /** O que está na tela para a seleção atual: o quadro ou a lista, ainda sem leitura. */
  function createView() {
    if (selection.view === 'board') {
      return createTaskBoard({ loadPage, actions, onFailure: page.leavesPage });
    }
    const { status } = selection;
    return createTaskList({
      loadPage: (request) => loadPage({ status, ...request }),
      actions,
      onFailure: page.leavesPage,
      filtered: status !== null || selection.assignee !== null,
      emptyText: () =>
        manages && active()
          ? 'Crie a primeira tarefa e escolha quem vai cuidar dela.'
          : 'Quando houver tarefas, elas aparecem aqui.',
      onClearFilters: clearFilters,
    });
  }

  let view = createView();
  const holder = el('div', {}, [view.element]);

  const assignees = assigneeFilter({
    selected: selection.assignee,
    ownId,
    nameOf: directory.nameOf,
    onChange: (assignee) => select({ assignee }),
  });
  const filters = el('div', { className: 'nx-filters' });
  /** O filtro por situação é da lista: o quadro tem uma coluna para cada uma. */
  const drawFilters = () =>
    render(
      filters,
      assignees.element,
      selection.view === 'list' && statusFilter(selection.status, (status) => select({ status })),
    );
  drawFilters();

  /**
   * Muda o que está sendo visto: guarda no endereço e lê as tarefas correspondentes.
   *
   * @param {Partial<import('./task-filters.js').TaskSelection>} change
   * @param {object} [options]
   * @param {boolean} [options.cleared] se a mudança não veio dos filtros, que nesse caso ainda
   *   mostram o que estava escolhido antes
   */
  function select(change, { cleared = false } = {}) {
    selection = { ...selection, ...change };
    keepTaskSelection(selection);
    // Um filtro que a pessoa está usando nunca é redesenhado: ele tem o foco.
    if ('view' in change || cleared) {
      drawFilters();
    }
    unnamed.clear();
    // Uma vista nova para a seleção nova: a que está na tela é descartada com o que tinha em
    // andamento.
    view.cancel();
    view = createView();
    render(holder, view.element);
    view.open();
  }

  /**
   * Oferece no filtro todas as pessoas que participam do projeto.
   *
   * Uma cortesia ao lado de uma lista que já está certa: quando os participantes não podem ser
   * lidos, o filtro mantém as opções que tem e nada é dito.
   */
  async function readPeople() {
    try {
      const ids = await people.run(async (signal) => {
        const { ids: participants } = await readParticipantIds(scope, projectId, signal);
        await directory.resolve(Array.from(participants), signal);
        return participants;
      });
      assignees.offer(ids);
    } catch (error) {
      if (!isCancellation(error)) {
        page.leavesPage(error);
      }
    }
  }

  let create = /** @type {HTMLButtonElement | null} */ (null);
  if (manages) {
    create = /** @type {HTMLButtonElement} */ (
      el('button', { className: 'btn btn-primary', attrs: { type: 'button' } }, [
        icon(Plus),
        el('span', { text: 'Nova tarefa' }),
      ])
    );
    create.addEventListener('click', askCreation);
  }

  const element = el(
    'section',
    {
      className: 'nx-stack nx-stack--sm',
      attrs: { 'aria-labelledby': 'tasks-title', 'aria-live': 'off' },
    },
    [
      el('div', { className: 'nx-section-header' }, [
        el('h2', { className: 'card-title mb-0', text: 'Tarefas', attrs: { id: 'tasks-title' } }),
        create,
      ]),
      el('div', { className: 'nx-section-header' }, [
        filters,
        viewSwitch(selection.view, (chosen) => select({ view: chosen })),
      ]),
      el('div', {}, [roleNote, namesNote]),
      holder,
    ],
  );

  /** O que o papel pode fazer só é dito enquanto há algo a fazer. */
  const showProject = () => {
    roleNote.hidden = !ROLE_NOTES[role] || !active();
  };
  showProject();

  return {
    element,
    create,
    showProject,
    open() {
      view.open();
      void readPeople();
    },
    refresh() {
      void view.refresh();
      void readPeople();
    },
    cancel() {
      view.cancel();
      people.cancel();
    },
  };
}
