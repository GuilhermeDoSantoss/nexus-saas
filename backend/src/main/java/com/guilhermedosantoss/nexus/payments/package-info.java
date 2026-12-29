/**
 * Payments module: checkout, charges, confirmation and deduplication. An OWNER can start a purchase
 * and read it, and the provider behind {@link
 * com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway} is the simulated one.
 * {@link com.guilhermedosantoss.nexus.payments.application.usecase.ConfirmPaymentUseCase} asks the
 * provider about a payment and, when the money is there, confirms it and activates the PRO plan
 * ({@code PAY-04}). A routine inside the application asks about every payment without an outcome,
 * and gives an unpaid Pix as expired ({@code PAY-06}). The notifications of the provider are {@code
 * PAY-05}.
 *
 * <p>No provider call may happen inside a database transaction. See ADR-007.
 */
package com.guilhermedosantoss.nexus.payments;
