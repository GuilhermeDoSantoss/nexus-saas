/**
 * O desenho de cada meio de pagamento, o mesmo na contratação e no histórico.
 *
 * Fica à parte de utils/payments.js, que só tem palavras e regras e não depende da biblioteca de
 * ícones. Os desenhos são genéricos: a marca do Pix e as das bandeiras têm dono e regras de uso, e a
 * interface não as reproduz.
 */
import { CreditCard, Landmark, QrCode } from 'lucide';

/** @typedef {import('../utils/payments.js').PaymentMethodCode} PaymentMethodCode */

/** @type {Readonly<Record<PaymentMethodCode, import('lucide').IconNode>>} */
export const PAYMENT_METHOD_ICONS = Object.freeze({
  PIX: QrCode,
  // O débito sai direto da conta: o desenho é o do banco, para não se confundir com o crédito.
  DEBIT_CARD: Landmark,
  CREDIT_CARD: CreditCard,
});
