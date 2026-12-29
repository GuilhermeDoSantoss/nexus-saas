package com.guilhermedosantoss.nexus.payments.application.port;

/**
 * Who made the charge of a payment. Stored with the payment, so that a charge of the simulated
 * provider, used in development and in tests, is never asked of the real one, nor the opposite: an
 * identifier only means something to the provider that gave it.
 */
public enum PaymentProvider {

  /** PagBank, the provider adopted by ADR-007. */
  PAGBANK,

  /** The deterministic provider of the laboratory. It moves no money. */
  SIMULATED
}
