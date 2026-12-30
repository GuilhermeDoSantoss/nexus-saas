package com.guilhermedosantoss.nexus.payments.application.dto;

/**
 * What became of a notification of the payment provider ({@code PAY-05}). In none of the cases did
 * a payment change: that only happens when the provider is asked.
 */
public enum NotificationOutcome {
  /** Written down. The provider is asked about the charge within seconds. */
  RECORDED,
  /**
   * No payment made with this provider has that charge or that identifier. It is what a sale made
   * outside this platform, with the same account, looks like. Sending it again would not help.
   */
  UNKNOWN_CHARGE,
  /**
   * The payment already has as many charges waiting for an answer as are ever asked about, and this
   * one is new. No legitimate payment gets here: it exists so that whoever knows the identifier of
   * a payment cannot make the platform ask about charges without end.
   */
  TOO_MANY_CHARGES
}
