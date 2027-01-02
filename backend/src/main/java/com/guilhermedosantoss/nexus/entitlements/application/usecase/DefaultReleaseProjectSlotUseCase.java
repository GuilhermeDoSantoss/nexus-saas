package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * O {@link ReleaseProjectSlotUseCase} padrão. A diminuição e o piso dela são um comando só, então
 * nenhum entrelaçamento leva o contador abaixo de zero; a constraint {@code
 * usage_active_projects_not_negative} reforça isso no banco.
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
