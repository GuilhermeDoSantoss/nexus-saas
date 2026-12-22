package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Gives a newly provisioned organization its starting plan and opens its usage counter at zero.
 *
 * <p>Published for the provisioning of {@code organizations} (ORG-02), which calls it inside its
 * own tenant transaction: the plan and the counter are written in that transaction, so they exist
 * exactly when the organization does. Called outside a tenant transaction it opens its own, which
 * only tests do.
 */
public interface StartFreePlanUseCase extends UnitUseCase<TenantContext> {}
