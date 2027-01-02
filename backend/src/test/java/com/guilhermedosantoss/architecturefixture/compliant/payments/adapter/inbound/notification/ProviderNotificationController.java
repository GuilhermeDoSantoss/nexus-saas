package com.guilhermedosantoss.architecturefixture.compliant.payments.adapter.inbound.notification;

import com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase.ReceivePaymentNotificationUseCase;

/** Aquele que prova quem enviou a mensagem e, por isso, o único que pode gravá-la. */
public final class ProviderNotificationController {

  private final ReceivePaymentNotificationUseCase receiveNotification;

  public ProviderNotificationController(ReceivePaymentNotificationUseCase receiveNotification) {
    this.receiveNotification = receiveNotification;
  }

  public void receive(String chargeOfAProvenMessage) {
    receiveNotification.execute(chargeOfAProvenMessage);
  }
}
