package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/** Default {@link LockProjectQuotaUseCase}: the counter's row lock, nothing else. */
public final class DefaultLockProjectQuotaUseCase implements LockProjectQuotaUseCase {

  private final ProjectQuotaRepository quota;

  public DefaultLockProjectQuotaUseCase(ProjectQuotaRepository quota) {
    this.quota = Objects.requireNonNull(quota, "quota");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    quota
        .lockUsage(context.tenantId())
        .orElseThrow(() -> new IllegalStateException("The organization has no usage counter"));
  }
}
