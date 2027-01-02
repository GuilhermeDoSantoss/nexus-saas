package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

/** Trabalha na organização do pagamento de que a mensagem fala, seja qual for. */
public interface ReceivePaymentNotificationUseCase {

  String execute(String charge);
}
