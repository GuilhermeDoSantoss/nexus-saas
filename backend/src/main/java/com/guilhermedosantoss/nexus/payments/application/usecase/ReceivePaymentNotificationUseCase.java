package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Anota que o provedor de pagamento tem algo a dizer sobre uma cobrança ({@code UC-PAY-04}, {@code
 * PAY-05}, ADR-007, seção 6).
 *
 * <p><b>Uma notificação é um motivo para perguntar, e nunca uma prova.</b> Nada do pagamento muda
 * aqui. A reconciliação pergunta ao provedor em segundos, com as nossas credenciais, e só essa
 * resposta confirma um pagamento ({@link ConfirmPaymentUseCase}). Por isso a mesma mensagem enviada
 * dez vezes, duas mensagens fora de ordem, ou uma em que nunca se deveria ter acreditado terminam
 * no mesmo lugar: mais uma pergunta.
 *
 * <p><strong>Só para mensagens cuja origem no provedor já foi provada.</strong> O caso de uso entra
 * na organização do pagamento sem que haja uma pessoa nela, então a permissão de ninguém é
 * conferida. A organização é a do pagamento que a plataforma encontra, e nunca uma que a mensagem
 * cite.
 *
 * <p>Quando ele retorna, a notificação está gravada, e o provedor pode esquecê-la. Quando falha,
 * não há essa garantia, e quem enviou precisa saber para enviar de novo. Se a falha foi a
 * confirmação que ficou sem resposta (R-19), a notificação pode já estar gravada: a repetição é a
 * mesma mensagem outra vez, e não muda nada.
 */
public interface ReceivePaymentNotificationUseCase
    extends UseCase<PaymentNotification, NotificationOutcome> {}
