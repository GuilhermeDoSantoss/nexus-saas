/**
 * A visão geral de uma organização (`/overview?organization=<id>`): onde a pessoa chega, e o que
 * ela precisa para decidir o que fazer em seguida.
 *
 *   os números           projetos, tarefas e pessoas, e quanto do trabalho já andou, ou os
 *                        primeiros passos de uma organização que ainda não tem trabalho
 *                        (work-summary.js);
 *   atividades recentes  os últimos eventos, para um proprietário ou um administrador
 *                        (recent-activity.js);
 *   uso do plano         o cartão compartilhado com a página de projetos (plan-usage.js);
 *   a pessoa             o papel dela, com o que ele permite, e os dados da organização;
 *   atalhos              o caminho para as ações principais do papel dela.
 *
 * Depende de `GET /app/api/v1/session` e de `GET /app/api/v1/organizations` (app-page.js) e, pelas
 * partes, de `GET /summary`, `/audit` e `/usage` da organização. Estados:
 *
 *   carregando      o esqueleto que já está no documento;
 *   conteúdo        a página de uma vez, a partir da lista de organizações, e cada parte conforme
 *                   chega. Uma parte que falha diz isso no lugar dela e é tentada de novo sozinha;
 *   suspensa        a organização é nomeada (ela está na lista da pessoa), a suspensão é explicada,
 *                   e nada mais é mostrado;
 *   não encontrada  o endereço não nomeia nenhuma organização, ou nomeia uma que não é desta
 *                   pessoa. Os dois casos não se distinguem em lugar nenhum: um identificador
 *                   digitado à mão não descobre nada, nem mesmo se a organização existe.
 *
 * Regras que importam ao mudar isto:
 *
 * - Nada nesta página é inventado: todo número vem de uma resposta do backend, e o que o papel da
 *   pessoa não pode ler não é pedido.
 * - A organização vem do endereço e de nenhum outro lugar (app-routes.js), fica presa a um escopo
 *   de organização, e toda requisição passa por esse escopo: uma página aberta em uma organização
 *   não pode perguntar por outra, aconteça o que acontecer em outra aba.
 * - A página só lê. Um atalho leva à página dona da ação, que decide de novo o que o papel pode
 *   fazer; nenhum deles é desabilitado a partir de um número desta tela.
 */
import { FolderPlus, UserPlus } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { icon } from '../../shared/components/icon.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { organizationStatusBadge } from '../../shared/components/organization-status.js';
import { createPlanUsage } from '../../shared/components/plan-usage.js';
import { showToast } from '../../shared/components/toast.js';
import {
  NEW_MARK,
  membersAddress,
  organizationInAddress,
  projectsAddress,
  takeAddressMark,
} from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import {
  canCreateProject,
  canManageInvitations,
  canReadAudit,
  readsAllProjects,
} from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import { createRecentActivity } from './recent-activity.js';
import { createWorkSummary } from './work-summary.js';

/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */

const content = /** @type {HTMLElement} */ (document.getElementById('overview-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/**
 * O título que o documento tem enquanto não nomeia uma organização, como overview.html o declara.
 */
const PAGE_TITLE = document.title;

/**
 * Marcas deixadas no endereço pela página de onde a pessoa veio, e o que dizer sobre cada uma.
 * Lidas uma vez e retiradas do endereço, para uma recarga não repetir a confirmação.
 *
 * Uma marca é uma dica escrita em um endereço, e qualquer pessoa pode escrever uma. Por isso o que
 * a confirmação afirma é tirado da resposta do backend, e uma marca que a resposta contradiz não
 * confirma nada: quem cria uma organização é o proprietário dela, então `created` na página de quem
 * não é proprietário não foi deixada por uma criação.
 *
 * @type {Record<string, {
 *   holds: (organization: MyOrganization) => boolean,
 *   notice: (name: string, role: string) => { title: string, message: string },
 * }>}
 */
const ARRIVALS = {
  created: {
    holds: (organization) => organization.role === 'OWNER',
    notice: (name) => ({
      title: 'Organização criada',
      message: `Você é a pessoa proprietária de ${name}.`,
    }),
  },
  joined: {
    // O que este aviso afirma sobre a pessoa é a participação e o papel, e os dois são lidos da
    // resposta: quem vê esta página participa, com o papel que ela diz.
    holds: () => true,
    notice: (name, role) => ({
      title: 'Convite aceito',
      message: `Você agora participa de ${name} como ${role}.`,
    }),
  },
};

/**
 * Confirma o que a pessoa acabou de fazer, quando o endereço diz que ela chegou daí.
 *
 * @param {MyOrganization} organization a organização na tela, como o backend a listou
 * @returns {void}
 */
function confirmArrival(organization) {
  for (const [mark, arrival] of Object.entries(ARRIVALS)) {
    // Retirada do endereço mesmo quando não é confirmada: uma marca é lida uma vez.
    if (takeAddressMark(mark) && arrival.holds(organization)) {
      // O nome é um dado; o aviso escreve os textos dele como texto.
      showToast({
        variant: 'success',
        ...arrival.notice(organization.name, describeRole(organization.role).label),
      });
    }
  }
}

/**
 * O caminho para as ações principais do papel da pessoa.
 *
 * São links, porque cada ação mora em outra página: é ela que abre o formulário (`NEW_MARK`). São
 * os mesmos qualquer que seja o uso do plano: só o backend sabe se há vaga no momento da criação, e
 * a recusa dele explica o que libera uma.
 *
 * @param {MyOrganization} organization
 * @returns {HTMLElement}
 */
function shortcuts({ id, role }) {
  const toCreate = { [NEW_MARK]: '1' };
  return el('div', { className: 'nx-page-header__actions' }, [
    canManageInvitations(role) &&
      el('a', { className: 'btn btn-secondary', attrs: { href: membersAddress(id, toCreate) } }, [
        icon(UserPlus),
        el('span', { text: 'Convidar pessoa' }),
      ]),
    canCreateProject(role)
      ? el('a', { className: 'btn btn-primary', attrs: { href: projectsAddress(id, toCreate) } }, [
          icon(FolderPlus),
          el('span', { text: 'Novo projeto' }),
        ])
      : el('a', {
          className: 'btn btn-primary',
          text: 'Ver seus projetos',
          attrs: { href: projectsAddress(id) },
        }),
  ]);
}

/** O papel da pessoa na organização e o que ele permite. */
function roleCard(role) {
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'role-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('h2', { className: 'card-title mb-0', text: 'Seu papel', attrs: { id: 'role-title' } }),
      el('p', { className: 'mb-0' }, [
        el('span', { className: 'badge nx-badge nx-badge--primary', text: role.label }),
      ]),
      role.description && el('p', { className: 'text-secondary mb-0', text: role.description }),
    ]),
  ]);
}

/** Os dados que identificam a organização. */
function organizationCard({ name, slug, status }) {
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'organization-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('h2', {
        className: 'card-title mb-0',
        text: 'Dados da organização',
        attrs: { id: 'organization-title' },
      }),
      el('dl', { className: 'nx-detail-list' }, [
        detailItem('Nome', el('span', { text: name })),
        detailItem('Identificador', el('span', { className: 'nx-code', text: slug })),
        detailItem('Situação', organizationStatusBadge(status)),
      ]),
    ]),
  ]);
}

/**
 * Desenha a página de uma organização que pode ser mostrada.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão da pessoa
 *   conectada
 * @param {MyOrganization} context.organization a organização na tela, como o backend a listou para
 *   esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @returns {void}
 */
function showOverview({ session, organization, scope }) {
  // O que as partes pedem à página. Declarado antes delas, embora as use: as funções só rodam
  // depois que elas existem.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'overview',
    organization,
    pageTitle: PAGE_TITLE,
    // Nada nesta página altera dados, então ninguém pede isto ainda: é o que uma alteração feita
    // aqui vai precisar, e o anfitrião da página não existe sem ele.
    refresh: () => parts.forEach((part) => part.refresh()),
    cancel: () => parts.forEach((part) => part.cancel()),
  });
  const context = { session, organization, scope, page };
  const summary = createWorkSummary(context);
  const usage = createPlanUsage(context);
  // Um papel que não recebe a trilha não a pede: o cartão nem é criado.
  const activity = canReadAudit(organization.role) ? createRecentActivity(context) : null;
  const parts = [summary, usage, activity].filter((part) => part !== null);

  // O nome foi digitado por quem criou a organização: é escrito como texto em todo lugar.
  document.title = `${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header nx-page-header--feature' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: 'Organização' }),
        el('h1', { className: 'nx-page-header__title', text: organization.name }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: readsAllProjects(organization.role)
            ? 'O andamento dos projetos e das tarefas desta organização.'
            : 'O andamento dos projetos de que você participa nesta organização.',
        }),
      ]),
      shortcuts(organization),
    ]),
    // Os números vêm primeiro também no documento, ao contrário da divisão de uma lista: em uma
    // tela estreita, é por eles que a pessoa veio.
    el('div', { className: 'nx-split' }, [
      el('div', { className: 'nx-stack' }, [summary.element, activity?.element]),
      el('div', { className: 'nx-stack' }, [
        usage.element,
        roleCard(describeRole(organization.role)),
        organizationCard(organization),
      ]),
    ]),
  );
  parts.forEach((part) => part.open());
  confirmArrival(organization);
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * A organização e o papel da pessoa nela vêm da lista lida quando a página abriu. Por isso nada é
 * pedido para um endereço que não nomeia uma organização desta pessoa, nem para uma suspensa.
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
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está indo embora.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showOverview({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'overview',
});
if (page) {
  start(page, organizationId);
}
