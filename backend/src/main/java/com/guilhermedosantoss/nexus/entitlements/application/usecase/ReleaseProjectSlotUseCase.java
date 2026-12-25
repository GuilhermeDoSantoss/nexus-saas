package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Returns one active project slot to the organization (PRJ-04, FR-PRJ-07): the counter goes down by
 * exactly one, in the caller's tenant transaction, so the slot comes back if and only if the change
 * that freed it commits.
 *
 * <p>The only way another module releases quota. Called after {@link LockProjectQuotaUseCase} in
 * the same transaction and after the caller proved that one active project stops being active. The
 * counter never goes below zero: a release with no active project counted is a consistency defect
 * and fails, rolling the whole transaction back.
 *
 * @throws IllegalStateException if the counter is missing or already at zero
 */
public interface ReleaseProjectSlotUseCase extends UnitUseCase<TenantContext> {}
