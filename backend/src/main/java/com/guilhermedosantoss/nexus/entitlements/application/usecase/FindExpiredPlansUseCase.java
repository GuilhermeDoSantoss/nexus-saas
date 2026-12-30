package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.usecase.NullaryUseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Which organizations have a paid period that ended and is not in their audit trail yet ({@code
 * PAY-06}). It only finds them: {@link RecordPlanExpirationUseCase} decides what is left to record.
 *
 * <p>For the platform's own routine. It answers across organizations, so no request reaches it.
 */
public interface FindExpiredPlansUseCase extends NullaryUseCase<List<TenantId>> {}
