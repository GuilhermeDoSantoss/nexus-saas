package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Writes down that the payment provider has something to say about a charge ({@code UC-PAY-04},
 * {@code PAY-05}, ADR-007, section 6).
 *
 * <p><b>A notification is a reason to ask, and never evidence.</b> Nothing about the payment
 * changes here. The reconciliation asks the provider within seconds, with our credentials, and only
 * that answer confirms a payment ({@link ConfirmPaymentUseCase}). That is why the same message sent
 * ten times, two messages in the wrong order, or one that should never have been believed end in
 * the same place: one more question.
 *
 * <p><strong>Only for messages already proven to come from the provider.</strong> It enters the
 * organization of the payment without a person in it, so nobody's permission is checked. The
 * organization is the one of the payment that the platform finds, and never one that the message
 * names.
 *
 * <p>When it returns, the notification is stored: the provider may forget it. When it fails,
 * nothing was stored, and the sender has to be told so.
 */
public interface ReceivePaymentNotificationUseCase
    extends UseCase<PaymentNotification, NotificationOutcome> {}
