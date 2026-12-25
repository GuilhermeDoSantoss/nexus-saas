package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Locks the organization's usage counter until the caller's transaction ends (PRJ-04, ADR-006),
 * without changing it: the first step of any change that may release a project slot.
 *
 * <p>Why a step of its own: the global lock order puts {@code usage} before {@code projects}, but
 * whether a slot is released is only known after the project is locked and checked. So archiving
 * locks the counter first with this use case, then the project, and only then calls {@link
 * ReleaseProjectSlotUseCase}. Joins the caller's tenant transaction and never opens one; called
 * outside one, it fails before touching the database. The wait is bounded; past the bound the call
 * fails as a transient error, never as a business refusal.
 *
 * @throws IllegalStateException if the organization has no counter (a broken provisioning)
 */
public interface LockProjectQuotaUseCase extends UnitUseCase<TenantContext> {}
