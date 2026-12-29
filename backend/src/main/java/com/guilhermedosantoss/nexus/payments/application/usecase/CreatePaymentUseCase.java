package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Starts the purchase of the PRO plan ({@code PAY-03}, UC-PAY-01): stores the payment, asks the
 * provider for the charge and stores the answer. <strong>It never activates the plan</strong>: the
 * most that the provider's answer can do here is to give the payer something to pay.
 *
 * <p>Only an OWNER. The price, the currency and the period come from the catalog.
 *
 * <p><b>What the caller receives</b> is always a payment in its current status, which can be the
 * one that already existed:
 *
 * <ul>
 *   <li>the same key and the same purchase again: the original, without asking the provider;
 *   <li>another key while a charge with the same method is open: that one, so that coming back to
 *       the page resumes the purchase instead of starting a second;
 *   <li>another method while a Pix waits for the payer: the Pix is given up and a new one is made.
 * </ul>
 *
 * <p>Refusals, all of them before the provider is called:
 *
 * @throws PaymentKeyReusedException if the key was used for another purchase
 * @throws PaidPlanInForceException if the organization has a paid period in force
 * @throws PaymentInProgressException if a charge with another method is open and nobody knows its
 *     result
 * @throws PurchasesUnavailableException if this environment has no payment provider
 * @throws ChargeResultNotStoredException the only one after the provider was called: its answer
 *     could not be stored, and the payment stays open
 */
public interface CreatePaymentUseCase extends UseCase<CreatePaymentCommand, PaymentDetails> {}
