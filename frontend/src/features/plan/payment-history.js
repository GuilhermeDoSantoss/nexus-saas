/**
 * Os pagamentos de uma organização, na página do plano.
 *
 * Só quem é Proprietário o vê: tudo o que é financeiro é desse papel, aqui e no backend. Cada
 * entrada diz o que foi cobrado, por qual meio, quando e em que situação ficou. O que a situação
 * sozinha esconderia vem por extenso logo abaixo (payments.js): um valor que chegou fora do prazo,
 * um pagamento em duplicidade, uma devolução.
 *
 * O código do Pix não está no histórico, e por isso uma cobrança em aberto tem aqui um caminho até
 * a tela que a acompanha, em vez do código.
 */
import { ReceiptText } from 'lucide';
import { isPaymentPage, listPayments, PAYMENTS_PER_PAGE } from '../../shared/api/payments-api.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { PAYMENT_METHOD_ICONS } from '../../shared/components/payment-method-icon.js';
import { checkoutAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { describePayment, isOpenPayment, PAYMENT_METHODS } from '../../shared/utils/payments.js';

/** @typedef {import('../../shared/api/payments-api.js').PaymentEntry} PaymentEntry */

/**
 * Uma entrada do histórico.
 *
 * Exportada para os testes: o que se diz de cada pagamento é regra de negócio.
 *
 * @param {PaymentEntry} payment
 * @param {string} organizationId a organização na tela
 * @returns {HTMLElement} um `<li>`
 */
export function paymentEntry(payment, organizationId) {
  const { label, tone, notes } = describePayment(payment);
  const badge = ['badge', 'nx-badge', tone !== 'neutral' && `nx-badge--${tone}`];
  return el('li', { className: 'nx-payment-list__item' }, [
    el('span', { className: 'nx-people__icon' }, [icon(PAYMENT_METHOD_ICONS[payment.method])]),
    el('div', { className: 'nx-payment-list__body' }, [
      el('p', {
        className: 'nx-payment-list__title',
        text: `PRO por ${payment.periodDays} dias, ${formatReais(payment.amountCents)}`,
      }),
      metaLine([
        PAYMENT_METHODS[payment.method].label,
        dated('Contratado em', payment.createdAt, { withTime: true }),
        dated('Confirmado em', payment.confirmedAt, { withTime: true }),
      ]),
      ...notes.map((note) => el('p', { className: 'nx-payment-list__note', text: note })),
      isOpenPayment(payment) &&
        el('p', { className: 'nx-card-more' }, [
          el('a', {
            text: 'Acompanhar cobrança',
            attrs: { href: checkoutAddress(organizationId) },
          }),
        ]),
    ]),
    el('span', { className: badge.filter(Boolean).join(' '), text: label }),
  ]);
}

/**
 * Cria o cartão com o histórico.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope por
 *   onde vão as requisições da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que o cartão pede à página
 * @returns {{ element: HTMLElement, open: () => Promise<void>, refresh: () => Promise<void>,
 *   cancel: () => void }}
 */
export function createPaymentHistory({ organization, scope, page }) {
  const list = pagedList({
    label: 'Pagamentos da organização',
    loadingLabel: 'Carregando os pagamentos',
    className: 'nx-payment-list',
    limit: PAYMENTS_PER_PAGE,
    async loadPage({ cursor, limit, signal }) {
      const answer = await listPayments(scope, { cursor, limit, signal });
      if (!isPaymentPage(answer)) {
        throw new TypeError('Unexpected payment history');
      }
      return answer;
    },
    renderItem: (/** @type {PaymentEntry} */ payment) => paymentEntry(payment, organization.id),
    renderEmpty: () =>
      emptyState({
        iconNode: ReceiptText,
        title: 'Nenhum pagamento até agora',
        description: 'As contratações do PRO aparecem aqui, com a situação de cada uma.',
      }),
    onFailure: page.leavesPage,
  });
  return {
    element: el('section', { className: 'card', attrs: { 'aria-labelledby': 'payments-title' } }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', {}, [
          el('h2', {
            className: 'card-title',
            text: 'Pagamentos',
            attrs: { id: 'payments-title' },
          }),
          el('p', {
            className: 'text-secondary mb-0',
            text: 'Visível apenas para quem tem o papel de Proprietário.',
          }),
        ]),
        list.element,
      ]),
    ]),
    open: list.open,
    refresh: list.refresh,
    cancel: list.cancel,
  };
}
