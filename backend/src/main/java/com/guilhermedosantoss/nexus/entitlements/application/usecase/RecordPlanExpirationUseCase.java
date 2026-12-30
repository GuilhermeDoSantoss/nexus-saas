package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Writes into the audit trail of an organization that its paid period ended ({@code PAY-06},
 * FR-ENT-08, decision D2 of ADR-012).
 *
 * <p><b>It changes nothing about the plan.</b> The organization is back on FREE at the exact end of
 * the period, computed from its dates, whether this ran or not. What would be missing without it is
 * the line of the trail that says that the plan ended, which nobody else writes, because nobody
 * does anything at that moment. The event is dated when it was recorded: usually within a minute of
 * the end, and later if the application was stopped.
 *
 * <p>Each end is recorded once, however many times and in however many instances this runs. An
 * organization without anything to record is left as it is.
 *
 * <p>For the platform's own routine: it works in whatever organization it is given, without asking
 * who wants it, so only its schedule may start it (architecture rule).
 */
public interface RecordPlanExpirationUseCase extends UnitUseCase<TenantId> {}
