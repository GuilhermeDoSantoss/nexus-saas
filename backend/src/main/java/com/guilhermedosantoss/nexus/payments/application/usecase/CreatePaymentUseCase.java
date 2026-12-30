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
 *   <li>outro método enquanto há uma cobrança aberta: o provedor é consultado sobre ela, e só se a
 *       mostrar encerrada sem dinheiro uma nova é feita ({@code R-20}).
 * </ul>
 *
 * <p>As recusas, todas antes de uma nova cobrança ser pedida:
 *
 * @throws PaymentKeyReusedException se a chave já foi usada em outra compra
 * @throws PaidPlanInForceException se a organização tem um período pago em vigor, inclusive o da
 *     cobrança aberta que acabou de se descobrir paga
 * @throws PaymentInProgressException se há uma cobrança aberta por outro método e o provedor não a
 *     mostra encerrada, ou se ele anunciou uma cobrança da organização e ainda não respondeu por
 *     ela: qualquer das duas ainda pode trazer dinheiro
 * @throws PurchaseNotDecidedException se o provedor foi consultado sobre a cobrança aberta e,
 *     depois disso, não foi possível decidir a compra: nada foi cobrado, mas aquela cobrança pode
 *     ter mudado
 * @throws PurchasesUnavailableException se este ambiente não tem provedor de pagamento
 * @throws ChargeResultNotStoredException a única depois de a nova cobrança ser pedida: a resposta
 *     não pôde ser guardada, e o pagamento continua aberto
 */
public interface CreatePaymentUseCase extends UseCase<CreatePaymentCommand, PaymentDetails> {}
