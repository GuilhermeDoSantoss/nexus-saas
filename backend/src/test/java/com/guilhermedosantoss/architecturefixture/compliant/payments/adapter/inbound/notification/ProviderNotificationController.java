package com.guilhermedosantoss.architecturefixture.compliant.payments.adapter.inbound.notification;

import com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase.ReceivePaymentNotificationUseCase;

/** The one that proves who sent the message, and so the only one that may write it down. */
public final class ProviderNotificationController {

  private final ReceivePaymentNotificationUseCase receiveNotification;

  public ProviderNotificationController(ReceivePaymentNotificationUseCase receiveNotification) {
    this.receiveNotification = receiveNotification;
  }

  public void receive(String chargeOfAProvenMessage) {
    receiveNotification.execute(chargeOfAProvenMessage);
  }
}
