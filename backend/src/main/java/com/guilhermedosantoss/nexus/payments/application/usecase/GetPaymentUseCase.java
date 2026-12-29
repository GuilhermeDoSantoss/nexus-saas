package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Reads one payment of the organization as it is stored now ({@code PAY-03}, UC-PAY-02), including
 * the code of a Pix without an outcome, so that whoever reloads the page can pay it. Past its
 * deadline it can no longer be paid, and the reader learns that from {@code expiresAt}.
 *
 * <p>Only an OWNER. It does not ask the provider anything: how often that happens is decided by the
 * platform ({@code PAY-06}), never by a browser that reloads.
 *
 * @throws PaymentNotFoundException if the organization has no such payment, which is also the
 *     answer for a payment of another organization
 */
public interface GetPaymentUseCase extends UseCase<GetPaymentQuery, PaymentDetails> {}
