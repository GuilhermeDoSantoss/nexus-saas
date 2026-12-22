package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link UsageRepository} over {@code usage}: one row per organization, opened at zero by the
 * column default. A second open fails on the primary key, which is what provisioning wants.
 */
@Component
final class JdbcUsageRepository implements UsageRepository {

  private static final String OPEN = "insert into public.usage (tenant_id) values (:tenantId)";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcUsageRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public void open(TenantId tenantId) {
    guard.requireActive(tenantId);
    jdbc.sql(OPEN).param("tenantId", tenantId.value()).update();
  }
}
