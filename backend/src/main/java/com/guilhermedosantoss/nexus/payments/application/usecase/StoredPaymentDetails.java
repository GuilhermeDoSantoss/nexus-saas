package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;

/** The one place that decides which part of a stored payment leaves the module. */
final class StoredPaymentDetails {

  private StoredPaymentDetails() {}

  static PaymentDetails of(StoredPayment stored) {
    Payment payment = stored.payment();
    return new PaymentDetails(
        payment.id(),
        payment.terms().plan(),
        payment.method(),
        payment.status(),
        payment.terms().price(),
        payment.terms().periodDays(),
        stored.pixCode(),
        payment.expiresAt(),
        payment.confirmedAt(),
        stored.createdAt());
  }
}
