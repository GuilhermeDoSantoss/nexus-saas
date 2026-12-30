package com.guilhermedosantoss.architecturefixture.compliant.payments.application.usecase;

/** Works in the organization of whatever payment the message is about. */
public interface ReceivePaymentNotificationUseCase {

  String execute(String charge);
}
