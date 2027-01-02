/**
 * Membros e convites de uma organização (`/members?organization=<id>`).
 *
 * Duas listas e as mudanças que cada uma aceita:
 *
 *   membros   quem participa e com que papel, em vigor ou removido. Um proprietário ou um
 *             administrador muda um papel ou remove alguém; um gestor só lê.
 *   convites  quem foi convidado, com a situação em vigor. Um proprietário ou um administrador cria
 *             um, recebe o link dele uma vez, e revoga um pendente. Um gestor nem vê esta lista.
 *
 * Este módulo é a página: em que estado ela começa, o layout, e o que as duas listas pedem a ela.
 * Cada lista é um módulo próprio (member-list.js, invitation-list.js).
 *
 * Depende de `GET /app/api/v1/session` e de `GET /app/api/v1/organizations` (app-page.js) e das
 * rotas de membros e convites da organização (members-api.js). Estados da página:
 *
 *   carregando      o esqueleto que já está no documento;
 *   conteúdo        as listas, cada uma com os próprios estados de carregando, vazia e erro
 *                   (paged-list.js);
 *   sem permissão   o papel da pessoa não lê os membros: dito com clareza, com o caminho de volta;
 *   suspensa        a organização está suspensa: nomeada, explicada, e nada mais é mostrado;
 *   não encontrada  o endereço não nomeia uma organização desta pessoa.
 *
 * Regras que importam ao mudar isto:
 *
 * - O que é oferecido segue o papel da pessoa (permissions.js), lido da lista das organizações dela
 *   quando a página abriu. Isso é uma cortesia, e nunca um controle: o backend julga cada
 *   requisição com o papel em vigor naquele momento, e toda recusa é tratada aqui.
 * - A organização vem do endereço, fica presa a um escopo de organização, e toda requisição passa
 *   por esse escopo.
 * - A página nunca repete uma mudança. Nenhuma destas rotas recebe uma chave de idempotência. Por
 *   isso uma mudança que terminou sem resposta é informada como desconhecida e as listas são lidas
 *   de novo, que é como a pessoa descobre o que aconteceu antes de decidir repetir.
 * - Uma mudança é confirmada antes quando não pode ser simplesmente desfeita, e a confirmação diz o
 *   que mais muda com ela: remover alguém o tira dos projetos, deixa sem responsável todas as
 *   tarefas dele e revoga os convites que ele emitiu; um papel abaixo de administrador também os
 *   revoga; o papel de leitor tira o responsável das tarefas em aberto dos projetos ativos.
 * - A organização pode deixar de ser mostrada com a página aberta: foi suspensa, ou a pessoa foi
 *   removida dela. Quem quer que descubra isso, uma mudança ou uma leitura de qualquer das listas,
 *   a página troca as duas por esse estado, não oferece nenhuma seção da organização e não pergunta
 *   mais nada a ela (organization-page-host.js).
 * - Uma sessão que terminou não mudou nada, e nada pode ser lido sem uma: a página diz isso
 *   (session-recovery.js) e as listas ficam como estavam, para a pessoa continuar dali depois de
 *   entrar de novo.
 * - O link de um convite leva o token dele e só existe na resposta da criação. É mostrado uma vez,
 *   em um diálogo que não pode ser fechado sem querer, e não é guardado em lugar nenhum: nem em uma
 *   variável que sobreviva ao diálogo, nem em armazenamento, nem em um aviso, nem em um log.
 * - Depois de uma mudança, as duas listas são lidas de novo: remover ou rebaixar alguém revoga
 *   convites.
 * - Nomes e e-mails são dados digitados por pessoas, escritos como texto em todo lugar.
 */
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { NEW_MARK, organizationInAddress, takeAddressMark } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canListMembers, canManageInvitations } from '../../shared/utils/permissions.js';
import { INVITATION_VALIDITY, createInvitationList } from './invitation-list.js';
import { createMemberList } from './member-list.js';

const content = /** @type {HTMLElement} */ (document.getElementById('members-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/**
 * O título que o documento tem enquanto não nomeia uma organização, como members.html o declara.
 */
const PAGE_TITLE = document.title;

/**
 * Desenha a página para uma pessoa cujo papel lê os membros.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session a sessão da pessoa
 *   conectada
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @returns {void}
 */
function showPeople({ session, organization, scope }) {
  // O que as listas pedem à página. Declarado antes delas, embora as use: as funções só rodam
  // depois que as duas existem.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'members',
    organization,
    pageTitle: PAGE_TITLE,
    refresh() {
      members.refresh();
      invitations?.refresh();
    },
    cancel() {
      members.cancel();
      invitations?.cancel();
    },
  });
  const context = { session, organization, scope, page };
  const members = createMemberList(context);
  // Um papel que não pode ler os convites não os pede: a lista nem é criada.
  const invitations = canManageInvitations(organization.role)
    ? createInvitationList(context)
    : null;
  const invite = invitations?.inviteButton('btn btn-primary');

  // O nome foi digitado por quem criou a organização: é escrito como texto em todo lugar.
  document.title = `Membros · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Membros' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: invitations
            ? 'Quem participa desta organização, com qual papel, e quem foi convidado.'
            : 'Quem participa desta organização e com qual papel.',
        }),
      ]),
      invite,
    ]),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'members-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('div', { className: 'nx-section-header' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Pessoas da organização',
            attrs: { id: 'members-title' },
          }),
          members.filter,
        ]),
        members.element,
      ]),
    ]),
    invitations
      ? el('section', { className: 'card', attrs: { 'aria-labelledby': 'invitations-title' } }, [
          el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
            el('div', {}, [
              el('h2', {
                className: 'card-title',
                text: 'Convites',
                attrs: { id: 'invitations-title' },
              }),
              el('p', {
                className: 'text-secondary mb-0',
                text: `O Nexus não envia e-mail: ao criar um convite, você recebe um link para entregar à pessoa. O link aparece uma única vez e vale por ${INVITATION_VALIDITY}. Se ele se perder, revogue o convite e crie outro.`,
              }),
            ]),
            invitations.element,
          ]),
        ])
      : el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'invitations-title' } }, [
          el('h2', {
            className: 'nx-note__title',
            text: 'Convites',
            attrs: { id: 'invitations-title' },
          }),
          el('p', {
            className: 'nx-note__text',
            text: 'Quem é proprietário ou administrador desta organização convida novas pessoas e altera papéis. Com o seu papel, você consulta a lista de membros.',
          }),
        ]),
  );
  members.open();
  invitations?.open();
  // Um atalho de outra página pediu um convite. A marca é tirada do endereço antes de se perguntar
  // se este papel convida, para não ficar ali para um gestor, cuja página não tem esse botão. O
  // botão recebe o foco primeiro: é ali que o diálogo o devolve.
  if (takeAddressMark(NEW_MARK) && invite) {
    invite.focus();
    invite.click();
  }
}

/**
 * Desenha o estado de uma pessoa cujo papel não lê os membros.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization
 * @returns {void}
 */
function showNoPermission(organization) {
  document.title = `Membros · ${organization.name} · Nexus`;
  showContent(
    content,
    roleWithoutAccess({
      organization,
      title: 'Seu papel não dá acesso aos membros',
      whoHas: `Em ${organization.name}, a lista de membros é de quem é proprietário, administrador ou gestor, e os convites, de quem é proprietário ou administrador.`,
    }),
  );
}

/**
 * Decide em que estado a página começa e o desenha.
 *
 * A organização e o papel da pessoa nela vêm da lista lida quando a página abriu. Por isso nada é
 * pedido para um endereço que não nomeia uma organização desta pessoa, para uma suspensa, nem para
 * um papel que só poderia ser recusado.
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
  if (!canListMembers(organization.role)) {
    showNoPermission(organization);
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página fecha o escopo: nada em andamento é entregue a uma página que está indo embora.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showPeople({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({ header, content, organizationId, navigation, section: 'members' });
if (page) {
  start(page, organizationId);
}
