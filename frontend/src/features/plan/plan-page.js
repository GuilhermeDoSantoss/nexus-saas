/**
 * O plano de uma organização (`/plan?organization=<id>`): qual está em vigor e até quando, quanto
 * dele está em uso, o que cada plano oferece, quem contrata o PRO e, para quem é Proprietário, os
 * pagamentos.
 *
 *   o plano e o consumo      lidos do backend, juntos (current-plan.js);
 *   FREE e PRO               a comparação e o caminho para a contratação (plan-comparison.js);
 *   os pagamentos            o histórico, só para quem é Proprietário (payment-history.js).
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e, da
 * organização, de `GET /subscription` e `/usage` (plan-api.js) e de `GET /payments`
 * (payments-api.js). Estados:
 *
 *   carregando      o esqueleto que já está no documento;
 *   conteúdo        a comparação na hora, e cada leitura quando chega. Uma que não pôde ser feita
 *                   diz isso no lugar dela e é tentada de novo sozinha; o resto fica na tela;
 *   suspensa        a organização é nomeada, a suspensão é explicada, e nada mais é mostrado;
 *   não encontrada  o endereço não nomeia uma organização, ou nomeia uma que não é desta pessoa. Em
 *                   lugar nenhum se diz qual dos dois.
 *
 * Regras que importam ao mudar isto:
 *
 * - Todo papel lê esta página: quem teve uma criação recusada por falta de vaga precisa poder ver o
 *   motivo. Contratar e ver pagamentos é que são de quem é Proprietário, aqui e no backend: para os
 *   outros papéis, o histórico não é nem pedido.
 * - A página só lê, e nada nela ativa um plano. Um período PRO começa em um pagamento que o backend
 *   confirmou, diga o que disser uma página ou um endereço.
 */
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canReadPayments } from '../../shared/utils/permissions.js';
import { createCurrentPlan } from './current-plan.js';
import { createPaymentHistory } from './payment-history.js';
import { createPlanComparison } from './plan-comparison.js';

const content = /** @type {HTMLElement} */ (document.getElementById('plan-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título que o documento tem enquanto não nomeia uma organização, como está em plan.html. */
const PAGE_TITLE = document.title;

/**
 * Desenha a página de uma organização que pode ser mostrada.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope por
 *   onde vão todas as requisições da página
 * @returns {void}
 */
function showPlan({ organization, scope }) {
  // O que as partes pedem à página. Declarado antes delas e as usando: as funções só rodam depois
  // que tudo existe.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'plan',
    organization,
    pageTitle: PAGE_TITLE,
    refresh() {
      void current.refresh();
      void history?.refresh();
    },
    cancel() {
      current.cancel();
      history?.cancel();
    },
  });
  const comparison = createPlanComparison({ organization });
  const current = createCurrentPlan({
    organization,
    scope,
    page,
    onRead: comparison.showCurrent,
  });
  const history = canReadPayments(organization.role)
    ? createPaymentHistory({ organization, scope, page })
    : null;

  // O nome foi digitado por quem criou a organização: é escrito como texto em todo lugar.
  document.title = `Plano e consumo · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Plano e consumo' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'O plano desta organização, quanto dele está em uso e o que cada plano oferece.',
        }),
      ]),
    ]),
    current.element,
    comparison.element,
    history?.element,
  );
  void current.open();
  void history?.open();
}

/**
 * Decide em que estado a página começa e a desenha.
 *
 * A organização e o papel da pessoa nela vêm da lista lida quando a página abriu: nada é pedido
 * para um endereço que não nomeia uma organização desta pessoa, nem para uma suspensa.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization[]} organizations as
 *   organizações da pessoa
 * @param {string | null} organizationId o identificador do endereço, com a forma já conferida
 * @returns {void}
 */
function start(organizations, organizationId) {
  const organization = organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página encerra o escopo: nada que esteja a caminho é entregue a uma página de saída.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showPlan({ organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'plan',
});
if (page) {
  start(page.organizations, organizationId);
}
