package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Takes one active project slot of the organization's plan in force (ENT-02), or refuses with
 * {@code entitlements.quota_exceeded}. The only way another module consumes project quota: the
 * limit, the plan and the counter stay inside {@code entitlements}.
 *
 * <p><b>Joins the caller's transaction, never opens one.</b> The slot must be taken in the same
 * transaction that creates the project, so that a rollback of either gives the slot back: there is
 * no reservation to release later, and none can be abandoned. Called outside a read-write tenant
 * transaction it fails before touching the counter.
 *
 * <p><b>Concurrency.</b> The counter row is locked for the rest of the transaction: concurrent
 * creations in one organization are serialized, and each sees the count the previous one committed;
 * organizations never wait for each other. A wait longer than the lock timeout fails as a transient
 * error ({@code 503}), not as a quota refusal.
 */
public interface ReserveProjectSlotUseCase extends UnitUseCase<TenantContext> {}
