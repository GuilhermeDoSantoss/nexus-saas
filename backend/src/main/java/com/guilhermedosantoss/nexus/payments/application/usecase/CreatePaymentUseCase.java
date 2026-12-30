package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Inicia a compra do plano PRO ({@code PAY-03}, UC-PAY-01): guarda o pagamento, pede a cobrança ao
 * provedor e guarda a resposta. <strong>Nunca ativa o plano</strong>: o máximo que a resposta do
 * provedor pode fazer aqui é dar a quem paga algo para pagar.
 *
 * <p>Só um OWNER. O preço, a moeda e o período vêm do catálogo.
 *
 * <p><b>O que quem chama recebe</b> é sempre um pagamento no estado atual, que pode ser o que já
 * existia:
 *
 * <ul>
 *   <li>a mesma chave e a mesma compra outra vez: o original, sem perguntar ao provedor;
 *   <li>outra chave enquanto há uma cobrança aberta pelo mesmo método: essa, para que voltar à
 *       página retome a compra em vez de começar uma segunda;
 *   <li>outro método enquanto um Pix espera por quem paga: o Pix é abandonado e uma nova cobrança é
 *       feita.
 * </ul>
 *
 * <p>As recusas, todas antes de o provedor ser chamado:
 *
 * @throws PaymentKeyReusedException se a chave já foi usada em outra compra
 * @throws PaidPlanInForceException se a organização tem um período pago em vigor
 * @throws PaymentInProgressException se há uma cobrança aberta por outro método e ninguém sabe o
 *     resultado dela
 * @throws PurchasesUnavailableException se este ambiente não tem provedor de pagamento
 * @throws ChargeResultNotStoredException a única depois de o provedor ser chamado: a resposta não
 *     pôde ser guardada, e o pagamento continua aberto
 */
public interface CreatePaymentUseCase extends UseCase<CreatePaymentCommand, PaymentDetails> {}
