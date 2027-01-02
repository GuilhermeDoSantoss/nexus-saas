/**
 * Como um pagamento é contado a uma pessoa: o meio, a situação e o que houve com o dinheiro.
 *
 * A API nomeia situações, meios e motivos por código (`DUPLICATE_PAYMENT`), e uma tela nunca mostra
 * o código. As palavras estão aqui, uma vez, porque duas telas as dizem: a contratação do PRO e o
 * histórico na página do plano.
 *
 * O que precisa ficar certo:
 *
 * - A situação sozinha não conta a história. Um Pix pago depois do prazo continua "expirado", e um
 *   pagamento em duplicidade continua "confirmado" sem ter comprado nada. O que chegou e não
 *   comprou, e o que voltou, vem em `divergences` e `reversals` (docs/architecture/PAYMENTS.md,
 *   seção 2.6), e muda o que a pessoa lê.
 * - Nada aqui promete prazo nem devolução: quem trata é uma pessoa da operação, e o que se afirma é
 *   só o que o backend já registrou.
 */
import { formatDate, formatDateTime } from './dates.js';
import { formatReais } from './money.js';

/** @typedef {'PIX' | 'DEBIT_CARD' | 'CREDIT_CARD'} PaymentMethodCode */

/**
 * @typedef {'CREATED' | 'AWAITING_PAYMENT' | 'PROCESSING' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED'
 *   | 'CANCELED'} PaymentStatusCode
 */

/** @typedef {'neutral' | 'primary' | 'success' | 'warning' | 'danger'} PaymentTone */

/**
 * Dinheiro que chegou e não comprou um período.
 *
 * @typedef {object} Divergence
 * @property {'LATE_PAYMENT' | 'AMOUNT_MISMATCH' | 'ANOTHER_CHARGE' | 'DUPLICATE_PAYMENT'} reason
 * @property {number} amountCents quanto chegou
 * @property {string} currency
 * @property {string} detectedAt instante em que foi percebido
 * @property {'MONEY_RETURNED' | 'NOTHING_TO_RETURN' | null} outcome o que o tratamento concluiu;
 *   null enquanto ninguém tratou
 * @property {string | null} treatedAt instante do tratamento
 */

/**
 * Dinheiro de um pagamento que comprou um período e que voltou.
 *
 * @typedef {object} Reversal
 * @property {'REFUND' | 'CHARGEBACK'} kind
 * @property {string} recordedAt instante do registro
 */

/** Os meios, na ordem do contrato. */
export const PAYMENT_METHODS = Object.freeze(
  /** @type {Record<PaymentMethodCode, { label: string }>} */ ({
    PIX: { label: 'Pix' },
    DEBIT_CARD: { label: 'Cartão de débito' },
    CREDIT_CARD: { label: 'Cartão de crédito' },
  }),
);

/**
 * As situações, na ordem em que um pagamento passa por elas. `open` diz se ele ainda pode ser pago
 * ou recusado: enquanto há um em aberto, a organização não inicia outro.
 */
export const PAYMENT_STATUSES = Object.freeze(
  /** @type {Record<PaymentStatusCode, { label: string, tone: PaymentTone, open: boolean }>} */ ({
    CREATED: { label: 'Sem resposta do provedor', tone: 'warning', open: true },
    AWAITING_PAYMENT: { label: 'Aguardando pagamento', tone: 'primary', open: true },
    PROCESSING: { label: 'Em análise', tone: 'warning', open: true },
    CONFIRMED: { label: 'Pago', tone: 'success', open: false },
    DECLINED: { label: 'Recusado', tone: 'danger', open: false },
    EXPIRED: { label: 'Expirado', tone: 'neutral', open: false },
    CANCELED: { label: 'Cancelado', tone: 'neutral', open: false },
  }),
);

/**
 * Se um pagamento ainda não tem desfecho.
 *
 * @param {{ status: PaymentStatusCode }} payment
 * @returns {boolean}
 */
export function isOpenPayment({ status }) {
  return PAYMENT_STATUSES[status].open;
}

/**
 * Se chegou dinheiro que não comprou nada e que ainda não foi tratado. Quem está nessa situação
 * precisa saber dela antes de pagar outra vez.
 *
 * @param {{ divergences: Divergence[] }} payment
 * @returns {boolean}
 */
export function hasMoneyToReturn({ divergences }) {
  return divergences.some(({ outcome }) => outcome === null);
}

/**
 * Um valor recebido, por extenso. Só o real é escrito como dinheiro: `formatReais` poria "R$" em
 * uma quantia que não é em reais.
 */
function receivedAmount({ amountCents, currency }) {
  return currency === 'BRL' ? formatReais(amountCents) : `um valor em outra moeda (${currency})`;
}

/** O que o tratamento concluiu, ou de quem depende enquanto não há um. */
function treatmentNote(divergence) {
  if (divergence.outcome === 'MONEY_RETURNED') {
    return `A devolução foi registrada em ${formatDate(divergence.treatedAt)}.`;
  }
  if (divergence.outcome === 'NOTHING_TO_RETURN') {
    return `A conferência de ${formatDate(divergence.treatedAt)} concluiu que não havia valor a devolver.`;
  }
  // A forma é outra para um valor em moeda estrangeira, que não tem artigo no plural.
  return divergence.reason === 'AMOUNT_MISMATCH' || divergence.currency !== 'BRL'
    ? 'A equipe que opera o Nexus precisa conferir e tratar esse valor.'
    : `A devolução dos ${receivedAmount(divergence)} depende da equipe que opera o Nexus.`;
}

/** O que aconteceu com um dinheiro que chegou e não comprou um período. */
function divergenceNote(divergence, status) {
  const amount = receivedAmount(divergence);
  switch (divergence.reason) {
    case 'DUPLICATE_PAYMENT':
      return 'O PRO já estava em vigor quando este pagamento foi confirmado, e ele não iniciou outro período.';
    case 'LATE_PAYMENT':
      return `Recebemos ${amount} em ${formatDateTime(divergence.detectedAt)}, depois de esta cobrança ter sido encerrada. O valor não ativou o PRO.`;
    case 'ANOTHER_CHARGE':
      return `O provedor cobrou ${amount} mais uma vez por esta mesma contratação. Esse valor não comprou outro período.`;
    default: {
      const arrived =
        divergence.currency === 'BRL'
          ? `Recebemos ${amount}, um valor diferente do cobrado.`
          : `Recebemos ${amount}.`;
      // De um pagamento confirmado isto não se diz: ele já ativou o período antes desta diferença.
      return status === 'CONFIRMED' ? arrived : `${arrived} Ele não ativou o PRO.`;
    }
  }
}

/** O que diz a volta do dinheiro de um pagamento que comprou um período. */
function reversalNote({ kind, recordedAt }) {
  return kind === 'REFUND'
    ? `A devolução deste pagamento foi registrada em ${formatDate(recordedAt)}.`
    : `A contestação deste pagamento foi registrada em ${formatDate(recordedAt)}.`;
}

/**
 * O nome da situação quando ela sozinha enganaria: dinheiro que voltou, um segundo pagamento pelo
 * mesmo período, ou um pagamento que chegou depois de encerrado.
 *
 * @returns {{ label: string, tone: PaymentTone } | null} null quando a situação basta
 */
function correctedStatus({ divergences, reversals }) {
  if (reversals.length > 0) {
    const refunded = reversals.some(({ kind }) => kind === 'REFUND');
    return { label: refunded ? 'Devolvido' : 'Contestado', tone: 'warning' };
  }
  const reasons = divergences.map(({ reason }) => reason);
  if (reasons.includes('DUPLICATE_PAYMENT')) {
    return { label: 'Pago em duplicidade', tone: 'warning' };
  }
  if (reasons.includes('LATE_PAYMENT')) {
    return { label: 'Pago fora do prazo', tone: 'warning' };
  }
  return null;
}

/**
 * O que dizer de um pagamento do histórico.
 *
 * @param {{ status: PaymentStatusCode, divergences: Divergence[], reversals: Reversal[] }} payment
 * @returns {{ label: string, tone: PaymentTone, notes: string[] }} a situação em poucas palavras, o
 *   tom dela, e uma nota para cada movimento de dinheiro que ela sozinha não conta
 */
export function describePayment(payment) {
  const { label, tone } = correctedStatus(payment) ?? PAYMENT_STATUSES[payment.status];
  return {
    label,
    tone,
    notes: [
      ...payment.divergences.map(
        (divergence) =>
          `${divergenceNote(divergence, payment.status)} ${treatmentNote(divergence)}`,
      ),
      ...payment.reversals.map(reversalNote),
    ],
  };
}
