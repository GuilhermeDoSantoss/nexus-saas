/**
 * Um projeto de uma organização (`/project?organization=<id>&project=<id>`).
 *
 * O que a página mostra e o que cada papel faz com isso:
 *
 *   projeto        nome, situação, descrição e datas. Um proprietário, administrador ou gestor
 *                  edita o nome e a descrição e arquiva o projeto;
 *   tarefas        o que há a fazer, como quadro ou como lista (task-section.js). Os mesmos papéis
 *                  criam, editam e atribuem tarefas; um membro muda a situação das suas;
 *   participantes  quem participa do projeto (participant-list.js). Os mesmos papéis adicionam e
 *                  removem participantes;
 *   histórico      quando o projeto foi criado, o que mudou e por quem (project-history.js). Só
 *                  para os mesmos papéis: a API recusa os outros, então a página nem o pede.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e das rotas
 * de projeto da organização (projects-api.js). Estados da página:
 *
 *   carregando               o esqueleto que já está no documento;
 *   conteúdo                 o projeto, as tarefas, os participantes e o histórico;
 *   projeto não encontrado   o endereço não nomeia projeto respondido a esta pessoa. O mesmo estado
 *                            para um projeto que não existe, um de outra organização e um que o
 *                            papel não lê, porque a API responde igual aos três;
 *   suspensa                 a organização está suspensa: nomeada, explicada, nada mais mostrado;
 *   não encontrada           o endereço não nomeia organização desta pessoa;
 *   erro                     o projeto não pôde ser lido, com um jeito de tentar de novo.
 *
 * Regras que importam ao alterar isto:
 *
 * - Um projeto tem versão. A página guarda o projeto junto da etiqueta da versão que leu, e toda
 *   mudança nomeia essa etiqueta (`If-Match`). Quando o projeto mudou nesse meio tempo, a API
 *   recusa com `412` e a mudança NÃO é aplicada. Daí em diante: uma edição mantém tudo o que a
 *   pessoa digitou, mostra o que mudou e a deixa revisar antes de salvar de novo (edit-dialog.js,
 *   que também envia só os campos mudados); um arquivamento não é repetido, a página mostra a
 *   versão atual e a pessoa decide de novo. A página nunca envia nada pela segunda vez por conta
 *   própria.
 * - Uma resposta que se perde não diz se a mudança foi feita. A página lê o projeto e diz o que ele
 *   mostra: feito, ainda não, ou que não foi possível saber.
 * - Arquivar não tem volta e deixa o projeto só para consulta; por isso é confirmado antes, com
 *   isso dito na pergunta. Um projeto arquivado não oferece mudança nenhuma.
 * - O que é oferecido segue o papel da pessoa (permissions.js) e é uma cortesia; o backend julga
 *   cada requisição, e toda recusa é tratada aqui.
 * - Depois de uma mudança o projeto é lido de novo, e as tarefas e os participantes depois dele,
 *   nessa ordem: o que um item de qualquer dos dois oferece depende da situação do projeto. O
 *   histórico é lido junto deles, e também depois de uma edição, que não relê o resto.
 * - O projeto, ou a organização, pode deixar de ser mostrado com a página aberta
 *   (organization-page-host.js): o projeto saiu do alcance desta pessoa, a organização foi
 *   suspensa, a pessoa saiu dela.
 * - Nomes e descrições são dados digitados por pessoas, escritos como texto em toda parte.
 */
import { Archive, ArrowLeft, Pencil, SearchX } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { createPeopleDirectory } from '../../shared/api/people-directory.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { isOutcomeUnknown, readRealState } from '../../shared/api/unknown-outcome.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { openEditDialog } from '../../shared/components/edit-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { errorState } from '../../shared/components/error-state.js';
import { textAreaField, textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { showToast } from '../../shared/components/toast.js';
import {
  organizationInAddress,
  projectInAddress,
  projectsAddress,
} from '../../shared/utils/app-routes.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { normalizeName } from '../../shared/utils/names.js';
import {
  canListCollaborators,
  canManageProject,
  canReadProjectHistory,
} from '../../shared/utils/permissions.js';
import { createParticipantList } from './participant-list.js';
import { createProjectHistory } from './project-history.js';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  PROJECT_NOT_FOUND_CODE,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  statusBadge,
} from './project-view.js';
import { archiveProject, readProject, updateProject } from './projects-api.js';
import { createTaskSection } from './task-section.js';

/** @typedef {import('./projects-api.js').Project} Project */

const content = /** @type {HTMLElement} */ (document.getElementById('project-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título do documento quando ele não nomeia organização, como project.html o declara. */
const PAGE_TITLE = document.title;

/**
 * Os campos editáveis de um projeto como o formulário os lê de volta.
 *
 * A versão de que a pessoa partiu e a que uma recusa traz são comparadas com o que está no
 * formulário, e o formulário apara um pouco mais do que a API (um espaço não separável no fim de um
 * texto colado é um que ele remove e a API guarda). Comparado cru, um campo em que ninguém mexeu
 * pareceria editado, e salvar sobrescreveria com ele o que outra pessoa escreveu ali.
 *
 * @param {Project} project o projeto como a API o respondeu
 * @returns {{ name: string, description: string | null }}
 */
const editableOf = (project) => ({
  name: normalizeName(project.name),
  description: normalizeDescription(project.description),
});

/**
 * Textos das recusas de uma edição, por código de erro. A recusa de uma versão que não é mais a
 * atual aponta para o que o diálogo mostra embaixo dela (a versão atual).
 */
const EDIT_MESSAGES = {
  ...PROJECT_MESSAGES,
  'project.version_mismatch': {
    title: 'O projeto mudou enquanto você editava',
    message: 'Suas alterações ainda não foram salvas. Veja abaixo o que mudou antes de salvar.',
  },
};

/**
 * O que a pessoa lê quando o projeto mudou entre o que ela viu e o arquivamento. Vale quer a versão
 * atual tenha podido ser lida depois ou não, e não diz quem mudou: isso a resposta não informa.
 */
const ARCHIVE_MESSAGES = {
  'project.version_mismatch': {
    title: 'O projeto mudou antes do arquivamento',
    message:
      'Este pedido não foi aplicado, porque o projeto mudou depois da versão que você viu. Confira a versão atual e arquive de novo se ainda fizer sentido.',
  },
};

/**
 * A resposta do arquivamento se perdeu e o projeto, lido em seguida, continua ativo. "Até agora"
 * porque o pedido ainda pode estar a caminho do servidor.
 */
const NOT_ARCHIVED_SO_FAR = {
  title: 'O projeto não foi arquivado até agora',
  message:
    'Não recebemos a confirmação do servidor, e o projeto continua ativo. Arquivar de novo é seguro: o Nexus confere a versão do projeto antes.',
};

/** O link de volta à lista de projetos da organização. */
const projectsLink = (organizationId, className, text) =>
  el('a', { className, text, attrs: { href: projectsAddress(organizationId) } });

/**
 * O estado de um endereço que não nomeia projeto respondido a esta pessoa.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization a
 *   organização na tela
 * @returns {Node[]} o que a página mostra, com o seu título como título principal
 */
function projectNotFound(organization) {
  document.title = `Projeto · ${organization.name} · Nexus`;
  return [
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: SearchX,
          title: 'Não encontramos este projeto',
          description:
            'O endereço pode estar incompleto, o projeto pode não existir ou você pode não participar dele.',
          actions: [projectsLink(organization.id, 'btn btn-secondary', 'Ver os projetos')],
          headingLevel: 1,
        }),
      ]),
    ]),
  ];
}

/**
 * Desenha a página de um projeto que foi lido.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão de quem
 *   entrou
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que as partes pedem à página
 * @param {{ value: Project, etag: string }} context.first o projeto como foi lido pela primeira vez
 * @param {(parts: { reload: () => Promise<void>, cancel: () => void }) => void} context.attach
 *   entrega à página como ler o projeto de novo e como abandonar o que está em andamento
 * @returns {void}
 */
function showProject({ session, organization, scope, page, first, attach }) {
  /** O projeto e a etiqueta da versão na tela; trocados juntos, por toda leitura. */
  let { value: project, etag } = first;
  const projectId = project.id;
  const manages = canManageProject(organization.role);
  const latest = createLatestOnly();

  // As partes do resumo são criadas uma vez e atualizadas no lugar: um controle que tem o foco do
  // teclado não é trocado por uma leitura que não mudou nada nele.
  const title = el('h1', { className: 'nx-page-header__title' });
  const facts = el('div', { className: 'nx-project__facts' });
  const description = el('div', { className: 'nx-project__description' });
  const archivedNote = el(
    'section',
    { className: 'nx-note', attrs: { 'aria-labelledby': 'archived-title', hidden: true } },
    [
      el('h2', {
        className: 'nx-note__title',
        text: 'Projeto arquivado',
        attrs: { id: 'archived-title' },
      }),
      el('p', {
        className: 'nx-note__text',
        text: 'Este projeto fica só para consulta: nada nele pode ser alterado, e ele não conta no limite de projetos ativos do plano. O arquivamento não pode ser desfeito.',
      }),
    ],
  );
  const edit = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(Pencil),
      el('span', { text: 'Editar' }),
    ])
  );
  const archive = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-outline-danger', attrs: { type: 'button' } }, [
      icon(Archive),
      el('span', { text: 'Arquivar' }),
    ])
  );
  const actions = el('div', { className: 'nx-page-header__actions' }, [edit, archive]);

  const directory = createPeopleDirectory({
    scope,
    session,
    offered: canListCollaborators(organization.role),
    leavesPage: page.leavesPage,
  });
  const participants = createParticipantList({
    session,
    organization,
    scope,
    page,
    directory,
    project: () => project,
  });
  const addParticipants = manages ? participants.addButton('btn btn-secondary') : null;
  const tasks = createTaskSection({
    session,
    organization,
    scope,
    page,
    directory,
    project: () => project,
  });
  /** O histórico; null para um papel a que a API não o responde. */
  const history = canReadProjectHistory(organization.role)
    ? createProjectHistory({ session, scope, page, projectId })
    : null;
  /** Tudo o que muda o projeto ou o que há nele, fora dos itens das listas. */
  const controls = [actions, tasks.create, addParticipants].filter((control) => control !== null);

  /** A descrição na tela; undefined até a primeira ser desenhada. */
  let shownDescription = /** @type {string | null | undefined} */ (undefined);

  /**
   * Escreve na tela o projeto como foi lido por último.
   *
   * Ele fica na região da página que anuncia o seu conteúdo. Por isso só é chamado quando o projeto
   * mudou, e a descrição, que pode ser longa, só é escrita quando é outra: um leitor de tela leria
   * de novo, sem ninguém pedir, o que a pessoa já ouviu.
   */
  function drawSummary() {
    const active = project.status === 'ACTIVE';
    // O nome foi digitado por uma pessoa: escrito como texto em toda parte.
    document.title = `${project.name} · ${organization.name} · Nexus`;
    title.textContent = project.name;
    render(
      facts,
      statusBadge(project.status),
      metaLine([
        dated('Criado em', project.createdAt),
        project.updatedAt !== project.createdAt && dated('Atualizado em', project.updatedAt),
      ]),
    );
    const text = typeof project.description === 'string' ? project.description || null : null;
    if (text !== shownDescription) {
      shownDescription = text;
      render(
        description,
        text === null
          ? el('p', { className: 'text-secondary mb-0', text: 'Este projeto não tem descrição.' })
          : el('p', { className: 'nx-project__description-text', text }),
      );
    }
    archivedNote.hidden = active;
    // Um projeto arquivado não oferece mudança. O controle que tinha o foco sai com os outros: o
    // foco vai para a região principal em vez de cair no documento.
    const offered = manages && active;
    const heldFocus =
      !offered && controls.some((control) => control.contains(document.activeElement));
    for (const control of controls) {
      control.hidden = !offered;
    }
    if (heldFocus) {
      content.closest('main')?.focus({ preventScroll: true });
    }
    tasks.showProject();
  }

  /**
   * Põe na tela uma versão do projeto que uma mudança ou uma recusa trouxe. Uma versão nova é um
   * registro novo no histórico, então ele é lido de novo, salvo se a página já trocou as suas partes
   * por um estado sem projeto: a resposta da mudança pode chegar depois disso.
   *
   * @param {{ value: Project, etag: string }} read o projeto e a etiqueta dessa versão
   */
  function showVersion(read) {
    ({ value: project, etag } = read);
    drawSummary();
    if (!page.hasLeft()) {
      history?.refresh();
    }
  }

  /**
   * Lê o projeto de novo e, depois dele, as tarefas, os participantes e o histórico.
   *
   * A ordem importa: o que uma tarefa ou um participante oferece depende da situação do projeto,
   * então eles só são redesenhados quando o projeto na tela é o atual.
   *
   * @returns {Promise<boolean>} se o projeto na tela é agora o que acabou de ser lido; false quando
   *   a leitura falhou (a pessoa foi avisada), foi substituída por outra mais nova ou encerrou a
   *   página
   */
  async function reload() {
    let current = false;
    try {
      const read = await latest.run((signal) => readProject(scope, projectId, { signal }));
      // A etiqueta nomeia a versão: com a mesma, não há nada novo a escrever.
      const changed = read.etag !== etag;
      ({ value: project, etag } = read);
      if (changed) {
        drawSummary();
      }
      current = true;
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return false;
      }
      if (!isAnnouncedSessionLoss(error)) {
        // O projeto fica como foi lido antes, e a pessoa é avisada de que ele pode estar antigo.
        const { message } = describeError(error);
        showToast({
          variant: 'danger',
          title: 'O projeto não pôde ser atualizado',
          message: `O que está na tela pode estar desatualizado. ${message}`,
        });
      }
    }
    if (!page.hasLeft()) {
      tasks.refresh();
      participants.refresh();
      history?.refresh();
    }
    return current;
  }
  attach({
    reload: async () => void (await reload()),
    cancel() {
      latest.cancel();
      tasks.cancel();
      participants.cancel();
      history?.cancel();
    },
  });

  /** Pede o novo nome e a nova descrição do projeto e os salva. */
  function askEdition() {
    const name = textField({
      idPrefix: 'edit-project',
      name: 'name',
      label: 'Nome',
      help: `Até ${NAME_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: NAME_MAX_LENGTH, autocomplete: 'off' },
    });
    const descriptionField = textAreaField({
      idPrefix: 'edit-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: `Até ${DESCRIPTION_MAX_LENGTH} caracteres. Deixe em branco para remover.`,
      attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
    });
    openEditDialog({
      page,
      title: 'Editar projeto',
      subject: 'este projeto',
      fields: [
        {
          ...name,
          name: 'name',
          currentLabel: 'Nome atual',
          read: () => normalizeName(name.input.value),
          show: (value) => (name.input.value = value),
          describe: (value) => value,
        },
        {
          ...descriptionField,
          name: 'description',
          currentLabel: 'Descrição atual',
          read: () => normalizeDescription(descriptionField.input.value),
          show: (value) => (descriptionField.input.value = value ?? ''),
          describe: (value) => value ?? 'Sem descrição',
        },
      ],
      opened: { value: project, etag },
      editableOf,
      validate(values) {
        const problems = /** @type {Record<string, string>} */ ({});
        const nameIssue = nameProblem(values.name);
        if (nameIssue) {
          problems.name = nameIssue;
        }
        const descriptionIssue = descriptionProblem(values.description);
        if (descriptionIssue) {
          problems.description = descriptionIssue;
        }
        return problems;
      },
      unchanged: 'Nada foi alterado. Mude o nome ou a descrição, ou cancele.',
      form: { fieldsByCode: PROJECT_FIELDS_BY_CODE, messages: EDIT_MESSAGES },
      readCurrent: (options) => readProject(scope, projectId, options),
      save: (changes, version) => updateProject(scope, projectId, changes, version),
      closedNote: (current) =>
        current.status === 'ARCHIVED'
          ? 'O projeto foi arquivado e não pode mais ser alterado.'
          : null,
      onCurrent: showVersion,
      onRefused(error) {
        if (error.code === 'project.archived') {
          // Alguém arquivou o projeto nesse meio tempo. A página atrás do diálogo diz isso na hora;
          // o diálogo fica, com o que foi digitado, até a pessoa fechá-lo.
          void reload();
        }
      },
      onSaved(saved) {
        showVersion(saved);
        showToast({ variant: 'success', title: 'Projeto atualizado' });
      },
    });
  }

  /**
   * O projeto como estava logo depois de um arquivamento cuja resposta se perdeu; null quando não
   * houve essa dúvida, ou não deu para ler.
   */
  let seenAfterLoss = /** @type {{ value: Project, etag: string } | null} */ (null);

  /**
   * Arquiva uma vez. Quando a resposta se perde, lê o projeto antes de repassar a falha: arquivado,
   * o pedido está feito. A leitura corre com o botão ainda ocupado e tem prazo curto, para a pessoa
   * não ficar olhando uma tela parada que não diz nada.
   */
  async function archiveOnce() {
    seenAfterLoss = null;
    try {
      // A etiqueta da versão na tela quando a pessoa confirmou: um projeto que mudou nesse meio
      // tempo não é arquivado, e a pessoa vê antes a versão atual.
      await archiveProject(scope, projectId, etag);
    } catch (error) {
      if (isOutcomeUnknown(error)) {
        try {
          seenAfterLoss = await readRealState((signal) =>
            readProject(scope, projectId, { signal }),
          );
        } catch (failure) {
          // A leitura pode descobrir que a página não tem mais o que mostrar; fora isso, uma
          // leitura que falha não muda o que se sabe.
          page.leavesPage(failure);
        }
        if (seenAfterLoss?.value.status === 'ARCHIVED') {
          return;
        }
      }
      throw error;
    }
  }

  /**
   * Diz à pessoa por que o projeto não foi arquivado, ou que não se sabe se foi.
   *
   * Uma versão que não é mais a atual nunca é respondida arquivando de novo: a página lê a versão
   * atual e diz o que ela mostra. Quando o projeto já estava arquivado, isso é dito como é, não
   * como uma falha do que a pessoa queria, e sem nomear ninguém: pode ter sido um pedido anterior
   * dela mesma, cuja resposta nunca chegou.
   *
   * @param {unknown} error o que a requisição lançou
   */
  async function reportArchivingFailure(error) {
    if (isOutcomeUnknown(error)) {
      if (!page.hasLeft()) {
        const { title: heading, message } = seenAfterLoss
          ? NOT_ARCHIVED_SO_FAR
          : describeError(error);
        showToast({ variant: 'danger', title: heading, message });
        page.refresh();
      }
      return;
    }
    if (!(error instanceof ApiError && error.status === 412)) {
      page.reportFailure(error, PROJECT_MESSAGES);
      return;
    }
    const current = await reload();
    if (page.hasLeft()) {
      return;
    }
    if (current && project.status === 'ARCHIVED') {
      showToast({
        variant: 'info',
        title: 'O projeto já estava arquivado',
        message: 'Ele foi arquivado antes deste pedido e fica só para consulta.',
      });
      return;
    }
    showToast({ variant: 'danger', ...ARCHIVE_MESSAGES['project.version_mismatch'] });
  }

  /** Confirma e executa o arquivamento do projeto. */
  async function askArchiving() {
    const confirmed = await confirmAction({
      title: `Arquivar o projeto ${project.name}?`,
      message:
        'O projeto passa a ser só para consulta: nada nele poderá ser alterado, nem as tarefas nem os participantes. Ele deixa de contar no limite de projetos ativos do plano. O arquivamento não pode ser desfeito.',
      confirmLabel: 'Arquivar projeto',
      destructive: true,
    });
    if (!confirmed) {
      return;
    }
    const { name: archivedName } = project;
    const archived = await attempt(archive, archiveOnce, reportArchivingFailure);
    if (!archived) {
      return;
    }
    showToast({
      variant: 'success',
      title: 'Projeto arquivado',
      message: `${archivedName} agora fica só para consulta.`,
    });
    page.refresh();
  }

  edit.addEventListener('click', askEdition);
  archive.addEventListener('click', askArchiving);

  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow' }, [
          el(
            'a',
            { className: 'nx-back-link', attrs: { href: projectsAddress(organization.id) } },
            [icon(ArrowLeft), el('span', { text: `Projetos de ${organization.name}` })],
          ),
        ]),
        title,
        facts,
      ]),
      manages && actions,
    ]),
    archivedNote,
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'description-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Descrição',
          attrs: { id: 'description-title' },
        }),
        description,
      ]),
    ]),
    tasks.element,
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'participants-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('div', { className: 'nx-section-header' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Participantes',
            attrs: { id: 'participants-title' },
          }),
          addParticipants,
        ]),
        participants.element,
      ]),
    ]),
    history &&
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'history-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('div', {}, [
            el('h2', {
              className: 'card-title',
              text: 'Histórico',
              attrs: { id: 'history-title' },
            }),
            el('p', {
              className: 'nx-people__note',
              text: 'Do mais antigo ao mais recente: a criação, as edições, quem entrou e quem saiu, e o arquivamento. As mudanças nas tarefas não aparecem aqui.',
            }),
          ]),
          history.element,
        ]),
      ]),
  );
  drawSummary();
  tasks.open();
  participants.open();
  history?.open();
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * A organização vem da lista lida quando a página abriu; por isso nada é pedido para um endereço
 * que não nomeia organização desta pessoa, nem para uma suspensa. O projeto é lido em seguida; as
 * recusas dessa leitura levam aos mesmos estados a que uma recusa leva depois.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} appPage a sessão e as organizações
 *   da pessoa
 * @param {string | null} organizationId a organização do endereço, com a forma já conferida
 * @param {string | null} projectId o projeto do endereço, com a forma já conferida
 * @returns {Promise<void>}
 */
async function start(appPage, organizationId, projectId) {
  const organization = appPage.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (projectId === null) {
    showContent(content, ...projectNotFound(organization));
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está saindo.
  window.addEventListener('pagehide', () => scope.close(), { once: true });

  // O que o projeto pede à página depois que está na tela; vazio até lá.
  let parts = { reload: () => Promise.resolve(), cancel: () => {} };
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'projects',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => void parts.reload(),
    cancel: () => parts.cancel(),
    exit: {
      matches: (error) => error.code === PROJECT_NOT_FOUND_CODE,
      state: () => projectNotFound(organization),
    },
  });

  let first;
  try {
    first = await readProject(scope, projectId);
  } catch (error) {
    if (isCancellation(error) || page.leavesPage(error)) {
      return;
    }
    showContent(
      content,
      errorState(error, {
        headingLevel: 1,
        onRetry: () => window.location.reload(),
        actions: [projectsLink(organization.id, 'btn btn-secondary', 'Ver os projetos')],
      }),
    );
    return;
  }
  showProject({
    session: appPage.session,
    organization,
    scope,
    page,
    first,
    attach(attached) {
      parts = attached;
    },
  });
}

const organizationId = organizationInAddress();
const appPage = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'projects',
});
if (appPage) {
  await start(appPage, organizationId, projectInAddress());
}
