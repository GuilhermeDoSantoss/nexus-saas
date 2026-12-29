package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Asks the provider what happened to a payment and applies the answer: the only way to a confirmed
 * payment and to the PRO plan ({@code UC-PAY-05}, {@code PAY-04}, ADR-007).
 *
 * <p>The confirmation of the payment, the PRO period and the audit events are one transaction: the
 * organization has all of them or none. However many times this runs for the same payment, and
 * however many at the same time, one period begins.
 *
 * <p>It is also what frees an organization from a Pix that nobody paid: once the time to pay it is
 * over, and nothing shows it as paid, the payment expires ({@code PAY-06}).
 *
 * <p>Whoever calls it only says that it is time to ask, and is not believed. Today it is the
 * reconciliation ({@link ReconcilePaymentUseCase}); the notifications of the provider come with
 * {@code PAY-05}.
 *
 * <p>It asks for no permission, because it obeys nobody: the answer depends only on what the
 * provider shows. The caller is responsible for how often it asks.
 *
 * <p><strong>Never called inside a transaction</strong>: the provider can take seconds. The gateway
 * refuses to be asked while one is open, so a caller that forgets it fails instead of holding
 * locks.
 *
 * @throws PaymentNotFoundException if the organization has no such payment
 * @throws IllegalArgumentException if the provider shows the charge as belonging to another
 *     payment. Nothing is changed: it is not known whose money it is
 */
public interface ConfirmPaymentUseCase
    extends UseCase<ConfirmPaymentCommand, ConfirmationOutcome> {}
