package com.guilhermedosantoss.architecturefixture.violating.payments.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.ReceivePaymentNotificationUseCase;

/** Violation: a request of anybody would pass for a message of the payment provider. */
public final class NotificationForgingController {

  private final ReceivePaymentNotificationUseCase receiveNotification;

  public NotificationForgingController(ReceivePaymentNotificationUseCase receiveNotification) {
    this.receiveNotification = receiveNotification;
  }

  public void receive(String chargeSentByTheClient) {
    receiveNotification.execute(chargeSentByTheClient);
  }
}
