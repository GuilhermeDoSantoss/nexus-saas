package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * The terms of the PRO plan for a purchase, with the organization's plan state locked until the
 * caller's transaction ends ({@code PAY-03}, ADR-006).
 *
 * <p>Why the lock comes with the price: the first step of a purchase has to be the first step of
 * the global lock order. The usage counter is the row that every change of plan takes first, so two
 * purchases of the same organization, or a purchase and an activation, are decided one after the
 * other, and none of them can wait for the other in a cycle.
 *
 * <p>Joins the caller's read-write tenant transaction and never opens one; called outside one, it
 * fails before touching the database. The wait is bounded; past the bound the call fails as a
 * transient error, never as a business refusal. Whether the organization may buy is not decided
 * here: see {@link IsPaidPlanInForceUseCase}.
 *
 * @throws IllegalStateException if the organization has no counter (a broken provisioning) or the
 *     catalog has no price for the plan
 */
public interface LockProPlanOfferUseCase extends UseCase<TenantContext, PlanOffer> {}
