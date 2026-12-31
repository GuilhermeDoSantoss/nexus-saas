/**
 * Módulo de pagamentos: checkout, cobranças, confirmação e deduplicação. Um OWNER pode começar uma
 * compra e lê-la, e o provedor por trás de {@link
 * com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway} é o simulado. {@link
 * com.guilhermedosantoss.nexus.payments.application.usecase.ConfirmPaymentUseCase} pergunta ao
 * provedor sobre um pagamento e, quando o dinheiro está lá, o confirma e ativa o plano PRO ({@code
 * PAY-04}). Uma rotina dentro da aplicação pergunta sobre todo pagamento sem desfecho, e dá como
 * expirado um Pix não pago ({@code PAY-06}). As notificações do provedor são o {@code PAY-05}.
 *
 * <p>Nenhuma chamada ao provedor pode acontecer dentro de uma transação de banco. Veja o ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
