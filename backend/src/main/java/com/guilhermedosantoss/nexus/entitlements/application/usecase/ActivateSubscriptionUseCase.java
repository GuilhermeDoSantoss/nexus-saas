package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Starts the PRO period that a payment bought ({@code UC-ENT-04}, {@code PAY-04}). This is the only
 * way to the PRO plan: there is no operator, route or script that gives it without a payment.
 *
 * <p>The answer is whether a period was started. It is {@code false} when the organization already
 * has a paid period in force: a second payment does not extend it nor start another ({@code
 * GOV-39}), and the caller, who knows about the money, records that it has to go back. A period
 * that already ended is not in the way. Nor is a suspended one, which nothing writes today: whether
 * a reversal should block another purchase is still to be decided (ADR-012).
 *
 * <p>Joins the caller's tenant transaction and never opens one: the confirmation of the payment,
 * the period and their audit events are committed together or not at all. The caller has already
 * locked the plan state with {@link LockProjectQuotaUseCase} in that transaction. The lock is what
 * makes the question "is there a period in force?" have one answer for two payments confirmed at
 * the same time, and what a project creation waits for before it reads the new limit.
 *
 * <p>The same payment asked twice fails on the unique index of the database, and takes the
 * transaction with it: the caller only gets here once for each payment, because only the first
 * confirmation changes it.
 *
 * <p>It asks for no permission. Nobody does this on their own behalf; who may start a purchase was
 * decided when it was started.
 */
public interface ActivateSubscriptionUseCase
    extends UseCase<ActivateSubscriptionCommand, Boolean> {}
