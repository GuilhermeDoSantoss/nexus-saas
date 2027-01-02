package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReceivePaymentNotificationUseCase;

/** Violação: uma requisição de qualquer um passaria por uma mensagem do provedor de pagamento. */
public final class NotificationForgingController {

  private final ReceivePaymentNotificationUseCase receiveNotification;

  public NotificationForgingController(ReceivePaymentNotificationUseCase receiveNotification) {
    this.receiveNotification = receiveNotification;
  }

  public void receive(String chargeSentByTheClient) {
    receiveNotification.execute(chargeSentByTheClient);
  }
}
