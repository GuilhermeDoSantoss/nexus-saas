/**
 * A trilha de auditoria de uma organização (`/audit?organization=<id>`).
 *
 * Quem fez o quê, em que item e quando, os eventos mais novos primeiro, para quem administra a
 * organização. Este módulo é a página: em que estado ela começa e o layout dela. Os filtros e os
 * eventos ficam em event-list.js.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js), de `GET
 * …/audit` (audit-trail.js) e de `GET …/collaborators`, para os nomes das pessoas a quem um evento
 * foi feito (people-directory.js). Estados da página:
 *
 *   carregando      o esqueleto que já está no documento;
 *   conteúdo        os filtros e a lista, com os próprios estados de carregamento, vazio e erro;
 *   sem permissão   o papel da pessoa não lê a trilha: dito com clareza, com o caminho de volta, e
 *                   nada é pedido à API;
 *   suspensa        a organização está suspensa: nomeada, explicada, e nada mais é mostrado;
 *   não encontrada  o endereço não nomeia nenhuma organização desta pessoa.
 *
 * Regras que importam ao mudar isto:
 *
 * - A página só lê. Nada aqui, nem na API, muda ou remove um evento.
 * - A trilha é administrativa e não traz dados financeiros. De uma ação ou um tipo de item para o
 *   qual esta página não tem palavras, ela diz que é desconhecido, e nunca mostra o código: o que o
 *   backend passar a registrar só aparece aqui depois que alguém decidir como.
 * - A organização vem do endereço, fica presa a um escopo de organização, e toda requisição passa
 *   por esse escopo.
 * - O papel foi lido quando a página abriu. Quem o perder nesse meio-tempo é recusado pelo backend,
 *   e a lista diz isso.
 */
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { createPeopleDirectory } from '../../shared/api/people-directory.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canListCollaborators, canReadAudit } from '../../shared/utils/permissions.js';
import { createEventList } from './event-list.js';

const content = /** @type {HTMLElement} */ (document.getElementById('audit-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título do documento enquanto ele não nomeia nenhuma organização, como audit.html o declara. */
const PAGE_TITLE = document.title;

/**
 * Desenha a página para uma pessoa cujo papel lê a trilha.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão em uso
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por que passa toda requisição da página
 * @returns {void}
 */
function showTrail({ session, organization, scope }) {
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'audit',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => events.refresh(),
    cancel: () => events.cancel(),
  });
  const directory = createPeopleDirectory({
    scope,
    session,
    offered: canListCollaborators(organization.role),
    leavesPage: page.leavesPage,
  });
  const events = createEventList({ session, organization, scope, directory, page });

  // O nome foi digitado por quem criou a organização: escrito como texto em todo lugar.
  document.title = `Auditoria · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Auditoria' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'O que foi feito nesta organização, por quem e quando. A aplicação não altera nem apaga nenhum registro.',
        }),
      ]),
    ]),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'events-title' } }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', {}, [
          el('h2', { className: 'card-title', text: 'Histórico', attrs: { id: 'events-title' } }),
          el('p', {
            className: 'text-secondary mb-0',
            text: 'Visível apenas para proprietários e administradores. Os nomes das pessoas são os atuais. Projetos, tarefas e convites aparecem pelo final do identificador, porque o histórico não guarda os nomes deles.',
          }),
        ]),
        events.element,
      ]),
    ]),
  );
  events.open();
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * Nada é pedido para um endereço que não nomeia nenhuma organização desta pessoa, para uma
 * suspensa, ou para um papel que só poderia ser recusado.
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
  if (!canReadAudit(organization.role)) {
    document.title = `Auditoria · ${organization.name} · Nexus`;
    showContent(
      content,
      roleWithoutAccess({
        organization,
        title: 'Seu papel não dá acesso à auditoria',
        whoHas: `Em ${organization.name}, o histórico do que foi feito é de quem é proprietário ou administrador.`,
      }),
    );
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está saindo.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showTrail({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({ header, content, organizationId, navigation, section: 'audit' });
if (page) {
  start(page, organizationId);
}
