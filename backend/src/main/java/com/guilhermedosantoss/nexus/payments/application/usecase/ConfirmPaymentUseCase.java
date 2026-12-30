package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Pergunta ao provedor o que aconteceu com um pagamento e aplica a resposta: o único caminho até um
 * pagamento confirmado e até o plano PRO ({@code UC-PAY-05}, {@code PAY-04}, ADR-007).
 *
 * <p>A confirmação do pagamento, o período PRO e os eventos de auditoria são uma única transação: a
 * organização tem todos ou nenhum. Por mais vezes que isto rode para o mesmo pagamento, e por mais
 * que rode ao mesmo tempo, um só período começa.
 *
 * <p>É também o que livra uma organização de um Pix que ninguém pagou: passado o prazo para pagar,
 * e se nada o mostra pago, o pagamento expira ({@code PAY-06}).
 *
 * <p>Quem chama só diz que é hora de perguntar, e ninguém acredita nele. São dois: a reconciliação
 * ({@link ReconcilePaymentUseCase}), porque chegou a hora ou porque o provedor anunciou algo
 * ({@link ReceivePaymentNotificationUseCase}), e a compra por outro método, que precisa saber o que
 * houve com a cobrança aberta antes de fazer uma nova ({@link CreatePaymentUseCase}).
 *
 * <p>Não pede permissão, porque não obedece a ninguém: a resposta depende só do que o provedor
 * mostra. A frequência das perguntas é responsabilidade de quem chama: a reconciliação tem a sua
 * agenda, e a compra pergunta uma vez por requisição, contida pelo limite de contratações.
 *
 * <p><strong>Nunca é chamado dentro de uma transação</strong>: o provedor pode levar segundos. O
 * gateway se recusa a ser consultado com uma aberta, então quem esquecer disso falha em vez de
 * segurar locks.
 *
 * @throws PaymentNotFoundException se a organização não tem esse pagamento
 * @throws IllegalArgumentException se o provedor mostra a cobrança que este pagamento tem como sua
 *     como sendo de outro. Nada é alterado: uma das duas associações está errada
 */
public interface ConfirmPaymentUseCase
    extends UseCase<ConfirmPaymentCommand, ConfirmationOutcome> {}
