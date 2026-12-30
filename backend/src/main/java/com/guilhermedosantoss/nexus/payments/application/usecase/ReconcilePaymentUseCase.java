package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.List;

/**
 * Asks the provider about one payment whose time has come, without anybody having asked for it
 * ({@code UC-PAY-06}, {@code PAY-06}, ADR-007, section 8). This is what makes the result of a
 * payment arrive when no notification does, and also what acts on the ones that arrive ({@link
 * ReceivePaymentNotificationUseCase}).
 *
 * <p>The answer has what each question changed, in the order they were asked: one for almost every
 * payment, and one more for each other charge that the provider announced. It is empty when the
 * provider was not asked: another worker has taken the payment, or there is nothing else to find
 * out about it. Several workers may receive the same payment at the same time, and one of them
 * asks.
 *
 * <p>When one of the questions fails, the others are still asked, and what they changed is stored.
 * The failure is then what the caller receives, and not the answer.
 *
 * <p><strong>Only for payments that the platform itself found</strong> ({@link
 * FindDuePaymentsUseCase}): it enters the organization of the payment without a person, so nobody's
 * permission is checked. Like {@link ConfirmPaymentUseCase}, never called inside a transaction.
 */
public interface ReconcilePaymentUseCase extends UseCase<DuePayment, List<ConfirmationOutcome>> {}
