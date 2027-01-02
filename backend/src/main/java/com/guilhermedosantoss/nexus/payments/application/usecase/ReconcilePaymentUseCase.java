package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.List;

/**
 * Pergunta ao provedor sobre um pagamento cuja hora chegou, sem ninguém ter pedido ({@code
 * UC-PAY-06}, {@code PAY-06}, ADR-007, seção 8). É isto que faz o resultado de um pagamento chegar
 * quando nenhuma notificação chega, e também o que age sobre as que chegam ({@link
 * ReceivePaymentNotificationUseCase}).
 *
 * <p>A resposta traz o que cada pergunta mudou, na ordem em que foram feitas: uma em quase todo
 * pagamento, e mais uma para cada outra cobrança que o provedor anunciou. É vazia quando o provedor
 * não foi perguntado: outro worker pegou o pagamento, ou não há mais nada a descobrir sobre ele.
 * Vários workers podem receber o mesmo pagamento ao mesmo tempo, e um deles pergunta.
 *
 * <p>Quando uma das perguntas falha, as outras ainda são feitas, e o que elas mudaram fica gravado.
 * O que quem chamou recebe então é a falha, e não a resposta.
 *
 * <p><strong>Só para pagamentos que a própria plataforma achou</strong> ({@link
 * FindDuePaymentsUseCase}): ele entra na organização do pagamento sem uma pessoa, então a permissão
 * de ninguém é conferida. Como {@link ConfirmPaymentUseCase}, nunca é chamado dentro de uma
 * transação.
 */
public interface ReconcilePaymentUseCase extends UseCase<DuePayment, List<ConfirmationOutcome>> {}
