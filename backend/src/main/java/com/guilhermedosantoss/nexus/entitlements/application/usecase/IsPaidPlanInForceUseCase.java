package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Whether the organization has a paid period in force right now ({@code PAY-03}, ADR-012): with
 * one, it cannot buy another, because the product sells no renewal and no purchase in advance.
 *
 * <p>The answer is as good as the moment it is asked. The caller asks <em>after</em> it has stored
 * the new payment, in the same transaction: storing may have waited for another payment that was
 * being confirmed, and an answer obtained before that wait would let the organization that has just
 * paid be charged again.
 *
 * <p>Joins the caller's tenant transaction and never opens one; called outside one, it fails before
 * touching the database. It takes no lock and asks for no permission: who may buy is decided by the
 * caller.
 *
 * @throws IllegalStateException if the organization has no usage counter or no FREE baseline (a
 *     broken provisioning)
 */
public interface IsPaidPlanInForceUseCase extends UseCase<TenantContext, Boolean> {}
