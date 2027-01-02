/**
 * Os projetos de uma organização (`/projects?organization=<id>`).
 *
 * Duas partes e uma alteração:
 *
 *   lista      os projetos que a pessoa recebe, do mais novo ao mais antigo, ativos e arquivados
 *              juntos, cada um com um link para a sua página. Proprietário e administrador recebem
 *              todos; os demais papéis, aqueles de que participam. O contrato não tem filtro nem
 *              busca, então a página não oferece nenhum dos dois;
 *   consumo    o plano em vigor e quanto do limite de projetos ativos está em uso (plan-usage.js);
 *   criação    proprietário, administrador ou gestor cria um projeto, em um diálogo.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e das rotas
 * de projetos e de consumo da organização (projects-api.js). Estados da página:
 *
 *   carregando       o esqueleto que já está no documento;
 *   conteúdo         a lista e o consumo, cada um com os seus estados de carga, vazio e erro;
 *   suspensa         a organização está suspensa: nomeada, explicada, e nada mais é mostrado;
 *   não encontrada   o endereço não nomeia nenhuma organização desta pessoa.
 *
 * Regras que importam ao mudar isto:
 *
 * - O que é oferecido segue o papel da pessoa (permissions.js), lido da lista das organizações dela
 *   quando a página abriu. É cortesia, nunca controle: o backend julga cada requisição com o papel
 *   em vigor naquele momento, e toda recusa é tratada aqui.
 * - Quem aplica o limite do plano é o backend, sob uma trava, quando um projeto é criado. A página
 *   nunca decide que uma criação será recusada: os números na tela podem ser antigos, então a
 *   criação é sempre oferecida a quem pode criar, e a recusa (`409 entitlements.quota_exceeded`) é
 *   explicada onde acontece, com o que libera uma vaga e quem contrata um limite maior.
 * - A página nunca repete uma criação. A rota não recebe chave de idempotência, então repetir uma
 *   criação que terminou sem resposta pode fazer um segundo projeto. O diálogo procura na lista um
 *   projeto com o nome enviado e conta à pessoa o que encontrou, antes de ela pedir outra vez
 *   (unconfirmed-creation.js).
 * - Depois de uma criação as duas partes são lidas de novo: a lista tem um item a mais e o consumo
 *   mudou.
 * - A organização pode deixar de ser mostrada com a página aberta (organization-page-host.js).
 * - Nomes e descrições são dados digitados por pessoas, escritos como texto em todo lugar.
 */
import { Archive, FolderKanban, FolderPlus } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { openChangeDialog } from '../../shared/components/change-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { textAreaField, textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { createPlanUsage } from '../../shared/components/plan-usage.js';
import { showToast } from '../../shared/components/toast.js';
import {
  NEW_MARK,
  organizationInAddress,
  projectAddress,
  takeAddressMark,
} from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { normalizeName } from '../../shared/utils/names.js';
import {
  canContractPlan,
  canCreateProject,
  readsAllProjects,
} from '../../shared/utils/permissions.js';
import { PLANS } from '../../shared/utils/plans.js';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  statusBadge,
} from './project-view.js';
import { createProject, listProjects } from './projects-api.js';
import { PROJECT_UNCONFIRMED, findProjectNamed } from './unconfirmed-creation.js';

/** @typedef {import('./projects-api.js').Project} Project */

const content = /** @type {HTMLElement} */ (document.getElementById('projects-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título do documento enquanto ele não nomeia uma organização, como projects.html o declara. */
const PAGE_TITLE = document.title;

/** O que qualquer papel que cria projetos pode fazer quando o plano não tem vaga. */
const FREES_A_SLOT =
  'Nada foi criado. Arquive um projeto que não esteja mais em uso para liberar uma vaga.';

/**
 * Textos das recusas de uma criação, por código de erro.
 *
 * A recusa por falta de vaga diz o que libera uma, e a quem recorrer por um limite maior: contratar
 * cabe só ao proprietário (matriz de acesso, PLAN_SUBSCRIBE). O limite do PRO é citado como número,
 * e não como "mais projetos", porque a organização recusada pode já estar no PRO, com as 50 vagas
 * em uso.
 *
 * @param {unknown} role o papel da pessoa na organização
 */
const creationMessages = (role) => ({
  ...PROJECT_MESSAGES,
  'entitlements.quota_exceeded': {
    title: 'O plano não tem vaga para outro projeto ativo',
    message: canContractPlan(role)
      ? `${FREES_A_SLOT} O plano PRO permite até ${PLANS.PRO.activeProjectLimit} projetos ativos. Veja em Plano e consumo o que está em vigor e como contratar.`
      : `${FREES_A_SLOT} O plano PRO permite até ${PLANS.PRO.activeProjectLimit} projetos ativos, e quem o contrata é quem tem o papel de Proprietário nesta organização.`,
  },
  'authorization.permission_denied': {
    title: 'Seu papel não permite criar projetos',
    message:
      'Nada foi criado. O seu papel pode ter mudado: atualize a página para ver o que você pode fazer agora.',
  },
});

/**
 * Desenha a página de uma organização que pode ser mostrada.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @returns {void}
 */
function showProjects({ organization, scope }) {
  const creates = canCreateProject(organization.role);
  const readsAll = readsAllProjects(organization.role);

  // O que as partes pedem à página. Declarado antes delas e já as usando: as funções só rodam
  // depois que as duas existem.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'projects',
    organization,
    pageTitle: PAGE_TITLE,
    refresh() {
      projects.refresh();
      usage.refresh();
    },
    cancel() {
      projects.cancel();
      usage.cancel();
    },
  });

  /** Pede o nome e a descrição de um projeto novo e o cria. */
  function askCreation() {
    const name = textField({
      idPrefix: 'new-project',
      name: 'name',
      label: 'Nome',
      help: `Como a equipe chama este projeto. Até ${NAME_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: NAME_MAX_LENGTH, autocomplete: 'off' },
    });
    const description = textAreaField({
      idPrefix: 'new-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: `O que este projeto entrega. Até ${DESCRIPTION_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
    });
    openChangeDialog({
      page,
      title: 'Novo projeto',
      fields: [name.group, description.group],
      submitLabel: 'Criar projeto',
      initialFocus: name.input,
      form: {
        validate(values) {
          const problems = /** @type {Record<string, string>} */ ({});
          const nameIssue = nameProblem(normalizeName(values.get('name')));
          if (nameIssue) {
            problems.name = nameIssue;
          }
          const descriptionIssue = descriptionProblem(
            normalizeDescription(values.get('description')),
          );
          if (descriptionIssue) {
            problems.description = descriptionIssue;
          }
          return problems;
        },
        fieldsByCode: PROJECT_FIELDS_BY_CODE,
        messages: creationMessages(organization.role),
      },
      send: (values) =>
        createProject(scope, {
          name: normalizeName(values.get('name')),
          description: normalizeDescription(values.get('description')),
        }),
      // Uma resposta perdida não é repetida: a tela procura o projeto antes
      // (unconfirmed-creation.js).
      findOutcome: (values, { signal }) =>
        findProjectNamed(
          (first) => listProjects(scope, { ...first, signal }),
          normalizeName(values.get('name')),
        ),
      unknownOutcome: PROJECT_UNCONFIRMED,
      onDone(created, { dialog }) {
        // O nome é dado; o aviso escreve os seus textos como texto. A página da lista na tela é
        // lida de novo quando o diálogo fecha (change-dialog.js); o projeto novo, o mais recente,
        // está na primeira.
        showToast({
          variant: 'success',
          title: 'Projeto criado',
          message:
            typeof created?.name === 'string'
              ? `${created.name} já está na lista de projetos.`
              : 'O projeto já está na lista de projetos.',
        });
        dialog.close();
      },
    });
  }

  /**
   * O botão que inicia uma criação. Uma função, porque ele aparece em dois lugares (o cabeçalho da
   * página e a lista vazia) e um nó só vive em um.
   *
   * @param {string} className classes do botão
   * @returns {HTMLButtonElement}
   */
  function createButton(className) {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', { className, attrs: { type: 'button' } }, [
        icon(FolderPlus),
        el('span', { text: 'Novo projeto' }),
      ])
    );
    button.addEventListener('click', askCreation);
    return button;
  }

  /**
   * Desenha um projeto.
   *
   * @param {Project} project
   * @returns {HTMLElement}
   */
  function projectItem(project) {
    // O nome só leva ao projeto quando a resposta traz um identificador com a forma de um: nada
    // além disso entra em um endereço.
    const name = isResourceId(project.id)
      ? el('a', {
          className: 'nx-project-list__link stretched-link',
          text: project.name,
          attrs: { href: projectAddress(organization.id, project.id) },
        })
      : el('span', { text: project.name });
    const archived = project.status === 'ARCHIVED';
    const className = `nx-project-list__item${archived ? ' nx-project-list__item--archived' : ''}`;
    return el('li', { className }, [
      el('span', { className: 'nx-project-list__icon' }, [icon(archived ? Archive : FolderKanban)]),
      el('div', { className: 'nx-project-list__body' }, [
        el('p', { className: 'nx-project-list__name' }, [name]),
        typeof project.description === 'string' && project.description
          ? el('p', { className: 'nx-project-list__description', text: project.description })
          : null,
        metaLine([dated('Criado em', project.createdAt)]),
      ]),
      el('div', { className: 'nx-project-list__aside' }, [statusBadge(project.status)]),
    ]);
  }

  const projects = pagedList({
    label: 'Projetos',
    loadingLabel: 'Carregando os projetos',
    className: 'nx-project-list',
    loadPage: ({ cursor, limit, signal }) => listProjects(scope, { cursor, limit, signal }),
    // Uma leitura pode ser o que descobre que a organização foi suspensa ou deixou de ser da
    // pessoa: a página então troca as suas partes por esse estado.
    onFailure: page.leavesPage,
    renderItem: projectItem,
    renderEmpty: () =>
      creates
        ? emptyState({
            iconNode: FolderKanban,
            title: readsAll ? 'Nenhum projeto ainda' : 'Você ainda não participa de nenhum projeto',
            description: readsAll
              ? 'Crie o primeiro projeto desta organização e adicione as pessoas que vão participar dele.'
              : 'Crie um projeto, ou peça a quem conduz um projeto para adicionar você como participante.',
            actions: [createButton('btn btn-primary')],
          })
        : emptyState({
            iconNode: FolderKanban,
            title: 'Você ainda não participa de nenhum projeto',
            description:
              'Os projetos aparecem aqui quando quem conduz um deles adiciona você como participante.',
          }),
  });
  const usage = createPlanUsage({ organization, scope, page });
  usage.element.classList.add('nx-split__aside');
  const create = creates ? createButton('btn btn-primary') : null;

  // O nome foi digitado por quem criou a organização: escrito como texto em todo lugar.
  document.title = `Projetos · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Projetos' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: readsAll
            ? 'Todos os projetos desta organização, dos mais recentes aos mais antigos.'
            : 'Os projetos de que você participa nesta organização, dos mais recentes aos mais antigos.',
        }),
      ]),
      create,
    ]),
    // O consumo vem primeiro no documento: uma tela estreita o mostra acima de uma lista que pode
    // ser longa, e uma larga, ao lado dela (layout.css).
    el('div', { className: 'nx-split' }, [
      usage.element,
      el(
        'section',
        { className: 'card nx-project-panel', attrs: { 'aria-labelledby': 'projects-title' } },
        [
          el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
            el('h2', {
              className: 'card-title mb-0',
              text: readsAll ? 'Projetos da organização' : 'Seus projetos',
              attrs: { id: 'projects-title' },
            }),
            projects.element,
          ]),
        ],
      ),
    ]),
  );
  projects.open();
  usage.open();
  // Um atalho de outra página pediu a criação. A marca sai do endereço mesmo quando o papel não
  // cria, e o botão recebe o foco antes: o diálogo o devolve ali.
  if (takeAddressMark(NEW_MARK) && create) {
    create.focus();
    create.click();
  }
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * A organização e o papel da pessoa nela vêm da lista lida quando a página abriu, então nada é
 * pedido para um endereço que não nomeia nenhuma organização desta pessoa, nem para uma suspensa.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page a sessão e as organizações da
 *   pessoa
 * @param {string | null} organizationId o identificador do endereço, com a forma já conferida
 * @returns {void}
 */
function start(page, organizationId) {
  const organization = page.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está saindo.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showProjects({ organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'projects',
});
if (page) {
  start(page, organizationId);
}
