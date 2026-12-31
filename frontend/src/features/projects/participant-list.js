/**
 * Os participantes do projeto na tela: quem participa, e as duas mudanças que um proprietário, um
 * administrador ou um gestor faz neles.
 *
 * Parte da página do projeto (project-page.js), que explica as regras da página. O que é próprio
 * desta parte:
 *
 * - A API responde um participante como um identificador e uma data. Os nomes vêm do diretório da
 *   página (people-directory.js) e são uma cortesia: uma pessoa que o diretório não sabe nomear
 *   aparece pelo final do identificador, e a lista diz por quê quando há um motivo (o papel de
 *   leitor não recebe nomes; uma leitura dos nomes falhou).
 * - Adicionar é escolher entre as pessoas da organização, em um diálogo que continua aberto para
 *   várias poderem ser adicionadas uma após a outra. Adicionar quem já participa não muda nada (é a
 *   API que diz), e o diálogo marca quem já participa quando pôde ler a lista inteira de
 *   participantes.
 * - Por isso uma adição cuja resposta se perdeu pode ser pedida de novo sem risco. A lista do
 *   diálogo e a dos participantes são lidas outra vez, e a marca mostra se a pessoa entrou.
 * - Remover é confirmado antes, com a consequência na pergunta: as tarefas que a pessoa tinha neste
 *   projeto ficam sem responsável, na mesma transação.
 * - Uma pessoa pode remover a si mesma. Um gestor que faz isso deixa de receber o projeto, e o
 *   navegador vai para a lista de projetos; um proprietário ou um administrador continua a lê-lo.
 * - Um projeto arquivado é só para consulta: os participantes são listados e nada é oferecido.
 */
import { UserPlus, Users } from 'lucide';
import { OUTCOME_UNKNOWN_TITLE, describeError } from '../../shared/api/error-messages.js';
import { listCollaborators } from '../../shared/api/organization-collaborators.js';
import { NAMES_UNAVAILABLE } from '../../shared/api/people-directory.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { isOutcomeUnknown } from '../../shared/api/unknown-outcome.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { openDialog } from '../../shared/components/dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { personEntry } from '../../shared/components/person-entry.js';
import { showToast } from '../../shared/components/toast.js';
import { projectsAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { canManageProject } from '../../shared/utils/permissions.js';
import { identifiersOf, readParticipantIds } from './project-people.js';
import { PROJECT_MESSAGES } from './project-view.js';
import { addParticipant, listParticipants, removeParticipant } from './projects-api.js';

/** @typedef {import('./projects-api.js').Participant} Participant */
/** @typedef {import('../../shared/api/organization-collaborators.js').Collaborator} Collaborator */
/** @typedef {import('./projects-api.js').Project} Project */

/**
 * A resposta de uma adição se perdeu. O texto manda olhar a lista, que está sendo lida de novo, e
 * não diz o que ela vai mostrar.
 */
const ADDITION_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a pessoa pode ter sido adicionada ou não. A lista abaixo está sendo lida de novo e mostra quem já participa. Adicionar de novo é seguro: quem já participa não é adicionado outra vez.',
};

/** O que a lista diz acima de si, conforme o que aconteceu com os nomes (people-directory.js). */
const DIRECTORY_NOTES = {
  'not-offered':
    'Com o papel de leitor, você vê cada participante pelo final do identificador: os nomes das pessoas são exibidos aos demais papéis.',
  unavailable: NAMES_UNAVAILABLE,
};

/**
 * Cria a lista de participantes da página.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão de quem
 *   entrou
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que a lista pede à página
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory os
 *   nomes das pessoas da organização
 * @param {() => Project} context.project o projeto como a página o leu por último; perguntado toda
 *   vez, porque a página o lê de novo depois de cada mudança
 * @returns {{ element: HTMLElement, addButton: (className: string) => HTMLButtonElement, open: ()
 *   => void, refresh: () => void, cancel: () => void, }} `element` guarda a lista na tela;
 *   `addButton` cria o controle que inicia uma adição; `open` inicia a lista, `refresh` lê a sua
 *   página de novo, `cancel` abandona o que está em andamento
 */
export function createParticipantList({ session, organization, scope, page, directory, project }) {
  const manages = canManageProject(organization.role);
  /** Se o projeto aceita mudanças agora: um arquivado é só para consulta. */
  const editable = () => manages && project().status === 'ACTIVE';
  const projectId = () => project().id;

  /** A linha acima da lista que explica itens sem nome; escondida quando está tudo bem. */
  const note = el('p', { className: 'nx-people__note', attrs: { hidden: true } });
  /** @param {import('../../shared/api/people-directory.js').DirectoryState} state */
  const showNote = (state) => {
    const text = DIRECTORY_NOTES[/** @type {keyof typeof DIRECTORY_NOTES} */ (state)];
    note.textContent = text ?? '';
    note.hidden = !text;
  };

  /**
   * Confirma e executa a remoção de um participante.
   *
   * @param {Participant} participant o participante, como a lista o respondeu
   * @param {HTMLButtonElement} button o controle que foi acionado
   */
  async function askRemoval(participant, button) {
    const self = participant.identityId === session.identityId;
    const name = directory.nameOf(participant.identityId);
    const { name: projectName } = project();
    // Um gestor só lê os projetos de que participa: sair deste o tira do alcance dele.
    const losesProject = self && organization.role === 'MANAGER';
    const confirmed = await confirmAction(
      self
        ? {
            title: `Sair do projeto ${projectName}?`,
            message: losesProject
              ? 'Você deixa de participar deste projeto, e as tarefas atribuídas a você nele ficam sem responsável. Com o papel de gestor, você deixa de ver o projeto: para voltar, outra pessoa precisa adicionar você.'
              : 'Você deixa de participar deste projeto, e as tarefas atribuídas a você nele ficam sem responsável. Você continua a ver o projeto, porque o seu papel lê todos os projetos da organização.',
            confirmLabel: 'Sair do projeto',
            destructive: true,
          }
        : {
            title: `Remover ${name} do projeto?`,
            message:
              'A pessoa deixa de participar deste projeto, e as tarefas atribuídas a ela nele ficam sem responsável. Ela continua na organização e pode ser adicionada de novo.',
            confirmLabel: 'Remover do projeto',
            destructive: true,
          },
    );
    if (!confirmed) {
      return;
    }
    const removed = await attempt(
      button,
      () => removeParticipant(scope, projectId(), participant.identityId),
      (error) => page.reportFailure(error, PROJECT_MESSAGES),
    );
    if (!removed) {
      return;
    }
    if (losesProject) {
      // O projeto não é mais respondido a esta pessoa: nada dele pode continuar na tela.
      window.location.assign(projectsAddress(organization.id));
      return;
    }
    showToast({
      variant: 'success',
      title: self ? 'Você saiu do projeto' : 'Participante removido',
      message: self
        ? `Você não participa mais de ${projectName}.`
        : `${name} não participa mais de ${projectName}.`,
    });
    page.refresh();
  }

  /**
   * Desenha um participante.
   *
   * @param {Participant} participant
   * @returns {HTMLElement}
   */
  function participantItem(participant) {
    const self = participant.identityId === session.identityId;
    const name = directory.nameOf(participant.identityId);
    const actions = [];
    if (editable() && isResourceId(participant.identityId)) {
      const remove = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-outline-danger',
          text: self ? 'Sair do projeto' : 'Remover',
          // A palavra visível primeiro, depois quem: vários botões com a mesma palavra se
          // distinguem, e o controle por voz ainda encontra cada um pelo que está escrito nele.
          attrs: { type: 'button', 'aria-label': self ? null : `Remover ${name}` },
        })
      );
      remove.addEventListener('click', () => askRemoval(participant, remove));
      actions.push(remove);
    }
    return personEntry({
      name,
      knownName: directory.knownName(participant.identityId),
      self,
      details: metaLine([dated('Participa desde', participant.assignedAt)]),
      aside: [actions.length > 0 && el('div', { className: 'nx-people__actions' }, actions)],
    });
  }

  const participants = pagedList({
    label: 'Participantes do projeto',
    loadingLabel: 'Carregando os participantes',
    className: 'nx-people',
    async loadPage({ cursor, limit, signal }) {
      const result = await listParticipants(scope, projectId(), { cursor, limit, signal });
      // Os nomes são procurados antes de a página ser desenhada, para um item não ser desenhado
      // duas vezes. Uma falha dos nomes fica com o diretório; só sai dele o que encerra a página.
      showNote(await directory.resolve(identifiersOf(result), signal));
      return result;
    },
    // Uma leitura pode ser o que descobre que o projeto ou a organização não está mais lá para esta
    // pessoa: a página então troca as suas partes por esse estado.
    onFailure: page.leavesPage,
    renderItem: participantItem,
    renderEmpty: () =>
      emptyState({
        iconNode: Users,
        title: 'Nenhum participante',
        description: editable()
          ? 'Adicione as pessoas da organização que vão trabalhar neste projeto.'
          : 'Este projeto não tem participantes.',
      }),
  });

  /** Abre o diálogo em que pessoas da organização são adicionadas ao projeto. */
  function askAddition() {
    const { name: projectName } = project();
    /**
     * Quem já participa; null enquanto não se sabe, e quando o projeto tem gente demais para ler: o
     * diálogo então não marca ninguém, e adicionar quem já participa continua sem mudar nada.
     */
    let participating = /** @type {Set<string> | null} */ (null);
    let participantsRead = false;
    let changed = false;
    /** True a partir do momento em que o diálogo começa a fechar: nada dito nele seria lido. */
    let left = false;

    // Anunciado quando muda: o resultado de cada adição, dito onde a pessoa está. A região está na
    // página desde o início, vazia e sem tamanho, porque uma que só aparece junto com o primeiro
    // texto não é anunciada por todo leitor de tela.
    const outcome = el('div', { attrs: { 'aria-live': 'polite' } });
    const say = (node) => render(outcome, node);

    /**
     * Diz à pessoa por que uma adição não aconteceu, ou que não se sabe se aconteceu: dentro do
     * diálogo, ou na página quando o diálogo foi deixado com a requisição em andamento. O diálogo
     * pode ser deixado a qualquer momento, ao contrário dos que têm formulário: o que ele pode
     * perder é só o lugar em que o resultado é dito.
     */
    function reportFailure(error) {
      if (left) {
        page.reportFailure(error, PROJECT_MESSAGES);
        return;
      }
      if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
        return;
      }
      if (page.leavesPage(error)) {
        dialog.close();
        return;
      }
      if (error instanceof ApiError && error.code === 'project.archived') {
        // Nada mais pode ser adicionado: o diálogo perdeu o propósito, e a página diz por quê.
        dialog.close();
        page.reportFailure(error, PROJECT_MESSAGES);
        return;
      }
      if (isOutcomeUnknown(error)) {
        participantsRead = false;
      }
      const { title, message } = describeError(error, {
        messages: PROJECT_MESSAGES,
        unknownOutcome: ADDITION_UNCONFIRMED,
      });
      say(
        el(
          'div',
          { className: 'alert alert-danger nx-alert mt-3 mb-0', attrs: { role: 'alert' } },
          [
            el('div', { className: 'nx-alert__content' }, [
              el('p', { className: 'alert-heading', text: title }),
              el('p', { text: message }),
            ]),
          ],
        ),
      );
      // Seja qual for a recusa, o item na tela pode ser o que levou a pessoa a pedir.
      changed = true;
      candidates.refresh();
    }

    /**
     * Adiciona uma pessoa e põe o diálogo em dia.
     *
     * @param {Collaborator} person a pessoa, como a lista a respondeu
     * @param {string} name o nome pelo qual a pessoa é mostrada
     * @param {HTMLButtonElement} button o controle que foi acionado
     */
    async function add(person, name, button) {
      const added = await attempt(
        button,
        () => addParticipant(scope, projectId(), person.identityId),
        reportFailure,
      );
      if (!added) {
        return;
      }
      if (left) {
        // O diálogo foi deixado com a requisição em andamento: a página fica sabendo diretamente.
        page.refresh();
        return;
      }
      changed = true;
      participating?.add(person.identityId);
      say(
        el('p', {
          className: 'nx-people__note mt-3 mb-0',
          text: `${name} agora participa de ${projectName}.`,
        }),
      );
      candidates.refresh();
    }

    /**
     * Desenha uma pessoa da organização.
     *
     * @param {Collaborator} person
     * @returns {HTMLElement}
     */
    function candidateItem(person) {
      const name = directory.nameOf(person.identityId);
      let aside;
      if (participating?.has(person.identityId)) {
        aside = el('span', { className: 'badge nx-badge', text: 'Já participa' });
      } else if (isResourceId(person.identityId)) {
        const button = /** @type {HTMLButtonElement} */ (
          el('button', {
            className: 'btn btn-sm btn-secondary',
            text: 'Adicionar',
            attrs: { type: 'button', 'aria-label': `Adicionar ${name}` },
          })
        );
        button.addEventListener('click', () => add(person, name, button));
        aside = button;
      }
      return personEntry({
        name,
        knownName: directory.knownName(person.identityId),
        self: person.identityId === session.identityId,
        aside: [aside],
      });
    }

    const candidates = pagedList({
      label: 'Pessoas da organização',
      loadingLabel: 'Carregando as pessoas da organização',
      className: 'nx-people',
      async loadPage({ cursor, limit, signal }) {
        if (!participantsRead) {
          const { ids, complete } = await readParticipantIds(scope, projectId(), signal);
          participating = complete ? ids : null;
          participantsRead = true;
        }
        const result = /** @type {{ items?: unknown } | null} */ (
          await listCollaborators(scope, { cursor, limit, signal })
        );
        // A página recém-lida nomeia as próprias pessoas: o diretório guarda os nomes, sem
        // requisição.
        directory.learn(result?.items);
        return result;
      },
      onFailure(error) {
        if (!page.leavesPage(error)) {
          return false;
        }
        dialog.close();
        return true;
      },
      renderItem: candidateItem,
      renderEmpty: () =>
        emptyState({ iconNode: Users, title: 'Nenhuma pessoa para mostrar', headingLevel: 3 }),
    });

    const done = /** @type {HTMLButtonElement} */ (
      el('button', { className: 'btn btn-primary', text: 'Concluir', attrs: { type: 'button' } })
    );
    const dialog = openDialog({
      title: `Adicionar participantes a ${projectName}`,
      content: [
        el('div', { className: 'nx-stack' }, [
          el('div', { className: 'nx-stack nx-stack--sm' }, [
            el('div', {}, [
              el('p', {
                className: 'text-secondary mb-0',
                text: 'Escolha entre as pessoas ativas da organização. Quem participa de um projeto passa a vê-lo e, se não tiver o papel de leitor, pode receber tarefas dele.',
              }),
              outcome,
            ]),
            candidates.element,
          ]),
          el('div', { className: 'nx-form-actions' }, [done]),
        ]),
      ],
      initialFocus: done,
    });
    done.addEventListener('click', () => dialog.close());
    dialog.element.addEventListener('hide.bs.modal', () => {
      left = true;
    });
    dialog.closed.then(() => {
      candidates.cancel();
      if (changed) {
        page.refresh();
      }
    });
    candidates.open();
  }

  return {
    element: el('div', {}, [note, participants.element]),
    addButton(className) {
      const button = /** @type {HTMLButtonElement} */ (
        el('button', { className, attrs: { type: 'button' } }, [
          icon(UserPlus),
          el('span', { text: 'Adicionar participantes' }),
        ])
      );
      button.addEventListener('click', askAddition);
      return button;
    },
    open: () => void participants.open(),
    refresh: () => void participants.refresh(),
    cancel: () => participants.cancel(),
  };
}
