package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Writes, in the tenant transaction that is already open, that the paid periods of the organization
 * that are over ended ({@code PAY-06}, ADR-012, decision D2).
 *
 * <p><b>Two callers, one record.</b> The platform's routine does it for everybody ({@link
 * RecordPlanExpirationUseCase}), and the purchase of another period does it for whoever buys before
 * the routine got there. Whoever comes first writes it, and the other finds nothing to write.
 *
 * <p><b>Why a purchase does it.</b> The period it buys only begins in the confirmation of the
 * payment, another transaction, which can come before the next round of the routine. Recorded here,
 * the end of a plan is in the trail before the beginning of the next one. For that the purchase
 * asks <em>after</em> it was told that no paid period is in force ({@link
 * IsPaidPlanInForceUseCase}): the clock is read again, later, so what was over for that answer is
 * over here too. The confirmation itself could not do it: events of one transaction have the same
 * instant, and the trail would show them in any order.
 *
 * <p>Joins the caller's read-write tenant transaction and never opens one; called outside one, it
 * fails before touching the database. The wait for a period that another transaction is changing is
 * bounded; past the bound the call fails as a transient error.
 */
public interface RecordEndedPeriodsUseCase extends UnitUseCase<TenantContext> {}
