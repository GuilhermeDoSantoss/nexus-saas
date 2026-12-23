package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.DisplayNameDirectory;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link DisplayNameDirectory} through {@code lookup.display_names} ({@code GOV-27}, ADR-015).
 *
 * <p>The runtime role cannot read identities. The restricted function answers only for active
 * members of the organization of the transaction (it reads the transaction's tenant itself), so
 * even a list of identifiers of other people's identities returns nothing about them. The guard
 * first confirms that the transaction belongs to {@code tenantId}, as every tenant-scoped adapter
 * does.
 */
@Component
final class JdbcDisplayNameDirectory implements DisplayNameDirectory {

  private static final String DISPLAY_NAMES =
      "select identity_id, display_name from lookup.display_names(:identities)"
          + " where display_name is not null";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcDisplayNameDirectory(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Map<IdentityId, String> namesOf(TenantId tenantId, Collection<IdentityId> identities) {
    guard.requireActive(tenantId);
    if (identities.isEmpty()) {
      return Map.of();
    }
    UUID[] ids = identities.stream().map(IdentityId::value).toArray(UUID[]::new);
    Map<IdentityId, String> names = new LinkedHashMap<>();
    jdbc.sql(DISPLAY_NAMES)
        .param("identities", ids)
        .query((row, number) -> {
          names.put(
              new IdentityId(row.getObject("identity_id", UUID.class)),
              row.getString("display_name"));
          return null;
        })
        .list();
    return Map.copyOf(names);
  }
}
