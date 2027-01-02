/**
 * A contratação do PRO de uma organização (`/checkout?organization=<id>`): escolher o meio, pagar e
 * acompanhar a cobrança até o desfecho.
 *
 * Depende de `GET /app/api/v1/session` e `GET /app/api/v1/organizations` (app-page.js) e, da
 * organização, de `GET /subscription` (subscription-api.js), `GET /payment-options` e `/payments`
 * (payments-api.js). Estados:
 *
 *   carregando       o esqueleto que já está no documento;
 *   contratação      nenhum período em vigor e nenhuma cobrança em aberto (purchase-form.js);
 *   acompanhamento   há uma cobrança em aberto, desta visita ou de outra (payment-tracking.js);
 *   em vigor         já existe um período PRO: não há o que contratar, e a tela diz até quando;
 *   indisponível     nenhum meio de pagamento neste ambiente;
 *   sem acesso       o papel da pessoa não contrata planos;
 *   suspensa e não encontrada, como em toda página de uma organização.
 *
 * Regras que importam ao mudar isto:
 *
 * - A cobrança em aberto vem do histórico, e não do endereço nem da memória da página: recarregar,
 *   fechar o navegador ou abrir em outro aparelho retoma do mesmo ponto.
 * - Nada aqui ativa o PRO. A página mostra o que o backend confirmou com o provedor.
 * - O ambiente é dito antes de qualquer campo: nenhum dinheiro se move nesta versão, e ninguém deve
 *   descobrir isso depois de digitar um cartão verdadeiro.
 */
import { ArrowLeft, BadgeCheck, CreditCard, FlaskConical, TriangleAlert } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import {
  isPayment,
  isPaymentPage,
  listPayments,
  readPayment,
  readPaymentOptions,
} from '../../shared/api/payments-api.js';
import { isSubscription, readSubscription } from '../../shared/api/subscription-api.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { organizationInAddress, planAddress } from '../../shared/utils/app-routes.js';
import { formatDate, formatDateTime } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import {
  describePayment,
  hasMoneyToReturn,
  isOpenPayment,
  PAYMENT_METHODS,
} from '../../shared/utils/payments.js';
import { canContractPlan } from '../../shared/utils/permissions.js';
import { PLANS } from '../../shared/utils/plans.js';
import { createServerClock } from '../../shared/utils/server-clock.js';
import { createPaymentTracking } from './payment-tracking.js';
import { createPurchaseForm } from './purchase-form.js';

/** @typedef {import('../../shared/api/payments-api.js').Payment} Payment */
/** @typedef {import('../../shared/api/payments-api.js').PaymentEntry} PaymentEntry */

/**
 * O que a página lê, de uma vez.
 *
 * @typedef {object} CheckoutState
 * @property {import('../../shared/api/subscription-api.js').Subscription} subscription
 * @property {import('../../shared/api/payments-api.js').PaymentOptions} options
 * @property {PaymentEntry | null} latest o pagamento mais recente da organização
 * @property {Payment | null} open a cobrança a acompanhar
 * @property {{ now: () => Date }} clock a hora do servidor
 */

const content = /** @type {HTMLElement} */ (document.getElementById('checkout-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** O título que o documento tem enquanto não nomeia uma organização, como está em checkout.html. */
const PAGE_TITLE = document.title;

/** O que dizer em cada ambiente, antes de qualquer campo. */
const ENVIRONMENT_TEXTS = {
  SIMULATED: {
    title: 'Ambiente de demonstração',
    text: 'Nenhum dinheiro se move: o provedor de pagamento é simulado, e o resultado de cada contratação também. Não informe dados verdadeiros.',
  },
  SANDBOX: {
    title: 'Ambiente de testes do PagBank',
    text: 'Nenhum dinheiro se move. Não use um cartão verdadeiro, e não pague o código pelo aplicativo do seu banco.',
  },
};

/**
 * Por que a página foi lida de novo depois de um envio recusado. Em todos os casos nada foi cobrado
 * por aquele envio.
 *
 * @param {string} code o código da recusa
 * @param {CheckoutState} state o que a nova leitura encontrou
 * @returns {string}
 */
function staleNotice(code, { open }) {
  switch (code) {
    case 'payment.in_progress':
      return open
        ? 'Já existe uma cobrança em aberto nesta organização. Outra só pode ser iniciada depois do desfecho dela.'
        : 'Uma cobrança anterior desta organização ainda está sendo conferida com o provedor. Nada foi cobrado agora: tente de novo em instantes.';
    case 'payment.plan_already_in_force':
      return 'O PRO já está em vigor nesta organização, e nada foi cobrado agora.';
    default:
      return 'Os meios de pagamento disponíveis mudaram, e nada foi cobrado. Escolha de novo.';
  }
}

/** O aviso do ambiente. */
function environmentNotice(environment) {
  const { title, text } = ENVIRONMENT_TEXTS[environment];
  return el('div', { className: 'alert alert-info nx-alert' }, [
    icon(FlaskConical, { className: 'nx-alert__icon' }),
    el('div', { className: 'nx-alert__content' }, [
      el('p', { className: 'alert-heading', text: title }),
      el('p', { text }),
    ]),
  ]);
}

/** Um aviso que precisa ser lido antes de pagar. */
function warning(...paragraphs) {
  return el('div', { className: 'alert alert-warning nx-alert', attrs: { role: 'alert' } }, [
    icon(TriangleAlert, { className: 'nx-alert__icon' }),
    el(
      'div',
      { className: 'nx-alert__content' },
      paragraphs.map((text) => el('p', { text })),
    ),
  ]);
}

/**
 * O que houve com a contratação anterior, para quem vai fazer outra.
 *
 * @param {PaymentEntry | null} latest o pagamento mais recente
 * @returns {HTMLElement | null} null quando não há nenhum
 */
function previousPurchase(latest) {
  if (latest === null) {
    return null;
  }
  const { label, notes } = describePayment(latest);
  const summary = `Última contratação: ${PAYMENT_METHODS[latest.method].label} de ${formatReais(latest.amountCents)}, em ${formatDate(latest.createdAt)}. Situação: ${label.toLowerCase()}.`;
  return hasMoneyToReturn(latest)
    ? warning(summary, ...notes)
    : el('p', { className: 'text-secondary mb-0', text: summary });
}

/** Um cartão que diz por que não há o que contratar, com a volta para a página do plano. */
function nothingToContract(organizationId, { iconNode, title, description }) {
  return el('div', { className: 'card' }, [
    el('div', { className: 'card-body' }, [
      emptyState({
        iconNode,
        title,
        description,
        headingLevel: 2,
        actions: [
          el('a', {
            className: 'btn btn-secondary',
            text: 'Voltar a Plano e consumo',
            attrs: { href: planAddress(organizationId) },
          }),
        ],
      }),
    ]),
  ]);
}

/**
 * Desenha a página para quem pode contratar.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela, como o backend a listou para esta pessoa
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope por
 *   onde vão todas as requisições da página
 * @returns {void}
 */
function showCheckout({ organization, scope }) {
  /** O acompanhamento na tela, que faz perguntas enquanto existir. */
  let tracking = /** @type {ReturnType<typeof createPaymentTracking> | null} */ (null);
  /** O código da recusa que pediu a leitura em andamento. */
  let staleCode = /** @type {string | null} */ (null);

  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'plan',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => region.refresh(),
    cancel() {
      tracking?.stop();
      region.cancel();
    },
  });

  /**
   * Lê tudo o que decide o que a página mostra.
   *
   * @param {AbortSignal} signal
   * @returns {Promise<CheckoutState>}
   */
  async function read(signal) {
    /** @type {{ now: () => Date } | undefined} */
    let clock;
    const [subscription, options, history] = await Promise.all([
      readSubscription(scope, { signal }).then((answer) => {
        // Medido na chegada desta resposta, e não depois das outras: a diferença é contra ela.
        clock = createServerClock(/** @type {any} */ (answer)?.asOf);
        return answer;
      }),
      readPaymentOptions(scope, { signal }),
      listPayments(scope, { signal }),
    ]);
    if (!isSubscription(subscription) || !isPaymentPage(history)) {
      throw new TypeError('Unexpected checkout state');
    }
    const entry = history.items.find(isOpenPayment);
    // O histórico não traz o código do Pix: a cobrança a acompanhar é lida por inteiro.
    const open = entry ? await readPayment(scope, entry.id, { signal }) : null;
    if (open !== null && !isPayment(open)) {
      throw new TypeError('Unexpected payment');
    }
    return {
      subscription,
      options,
      latest: history.items[0] ?? null,
      open,
      clock: /** @type {{ now: () => Date }} */ (clock),
    };
  }

  /** Lê de novo desde o esqueleto: o que estava na tela deixou de valer. */
  function restart() {
    tracking?.stop();
    tracking = null;
    region.open();
  }

  /**
   * Passa a acompanhar a cobrança que acabou de ser criada, ou a que foi encontrada no lugar dela.
   *
   * @param {CheckoutState} state
   * @param {import('../../shared/api/payments-api.js').PaymentFacts} payment
   */
  function follow(state, payment) {
    if (isPayment(payment)) {
      region.show({ ...state, open: payment });
      tracking?.focus();
      return;
    }
    // Veio do histórico, sem o código do Pix: a leitura da página a encontra e a traz inteira.
    restart();
  }

  /** Escolhe o que mostrar. @param {CheckoutState} state */
  function chosenView(state) {
    const { subscription, options, latest, open, clock } = state;
    if (open !== null) {
      tracking = createPaymentTracking({
        payment: open,
        organizationId: organization.id,
        scope,
        environment: options.environment,
        clock,
        leavesPage: page.leavesPage,
        onAnotherPurchase: restart,
      });
      return [tracking.element];
    }
    if (subscription.period !== null) {
      return [
        nothingToContract(organization.id, {
          iconNode: BadgeCheck,
          title: 'O PRO está em vigor',
          description: `O período vai até ${formatDateTime(subscription.period.endsAt)}. Uma nova contratação só é possível depois do fim dele.`,
        }),
      ];
    }
    if (options.methods.length === 0) {
      return [
        nothingToContract(organization.id, {
          iconNode: CreditCard,
          title: 'A contratação não está disponível agora',
          description: 'Nenhum meio de pagamento está habilitado neste ambiente.',
        }),
      ];
    }
    return [
      previousPurchase(latest),
      createPurchaseForm({
        organization,
        scope,
        options,
        latestPaymentId: latest?.id ?? null,
        clock,
        leavesPage: page.leavesPage,
        onPayment: (payment) => follow(state, payment),
        onStale(code) {
          staleCode = code;
          restart();
        },
      }),
    ];
  }

  const region = createLoadedRegion({
    className: 'nx-stack',
    loadingLabel: 'Carregando a contratação',
    unavailableText: 'A contratação não pôde ser carregada agora.',
    read,
    // `read` já recusou uma resposta incompleta.
    accepts: () => true,
    draw(/** @type {CheckoutState} */ state) {
      tracking?.stop();
      tracking = null;
      const notice = staleCode === null ? null : warning(staleNotice(staleCode, state));
      staleCode = null;
      const view = chosenView(state);
      tracking?.start();
      const { environment } = state.options;
      return [environment && environmentNotice(environment), notice, ...view];
    },
    frame: (state) => [
      el('div', { className: 'card' }, [el('div', { className: 'card-body' }, [state])]),
    ],
    page,
  });
  window.addEventListener('pagehide', () => tracking?.stop(), { once: true });

  // O nome foi digitado por quem criou a organização: é escrito como texto em todo lugar.
  document.title = `Contratar o PRO · ${organization.name} · Nexus`;
  showContent(
    content,
    el('a', { className: 'nx-back-link', attrs: { href: planAddress(organization.id) } }, [
      icon(ArrowLeft),
      el('span', { text: 'Plano e consumo' }),
    ]),
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Contratar o PRO' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: `Até ${PLANS.PRO.activeProjectLimit} projetos ativos por ${PLANS.PRO.periodInDays} dias, com pagamento único.`,
        }),
      ]),
    ]),
    region.element,
  );
  region.open();
}

/**
 * Decide em que estado a página começa e a desenha.
 *
 * Nada é pedido para um endereço que não nomeia uma organização desta pessoa, para uma organização
 * suspensa, nem para um papel que só poderia ser recusado.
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
  if (!canContractPlan(organization.role)) {
    document.title = `Contratar o PRO · ${organization.name} · Nexus`;
    showContent(
      content,
      roleWithoutAccess({
        organization,
        title: 'Seu papel não contrata planos',
        whoHas: `Em ${organization.name}, a contratação e os pagamentos são de quem é proprietário.`,
      }),
    );
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Sair da página encerra o escopo: nada que esteja a caminho é entregue a uma página de saída.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showCheckout({ organization, scope });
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
