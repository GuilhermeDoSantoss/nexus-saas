package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * Default {@link ReleaseProjectSlotUseCase}. The decrement and its floor are one statement, so no
 * interleaving can take the counter below zero; the {@code usage_active_projects_not_negative}
 * constraint backs it in the database.
 */
public final class DefaultReleaseProjectSlotUseCase implements ReleaseProjectSlotUseCase {

  private final ProjectQuotaRepository quota;

  public DefaultReleaseProjectSlotUseCase(ProjectQuotaRepository quota) {
    this.quota = Objects.requireNonNull(quota, "quota");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    if (!quota.removeActiveProject(context.tenantId())) {
      throw new IllegalStateException(
          "The usage counter has no active project to release; it never goes below zero");
    }
  }
}
