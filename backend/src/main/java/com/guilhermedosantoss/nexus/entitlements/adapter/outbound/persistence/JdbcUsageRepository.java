package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link UsageRepository} sobre {@code usage}: uma linha por organização, aberta em zero pelo
 * valor padrão da coluna. Abrir uma segunda falha na chave primária, que é o que a criação da
 * organização quer.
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
