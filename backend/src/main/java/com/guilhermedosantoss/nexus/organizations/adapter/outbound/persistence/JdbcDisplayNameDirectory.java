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
 * O {@link DisplayNameDirectory} por {@code lookup.display_names} ({@code GOV-27}, ADR-015).
 *
 * <p>A role de runtime não pode ler identidades. A função restrita só responde sobre membros ativos
 * da organização da transação (ela mesma lê qual é), então nem uma lista de identificadores de
 * outras pessoas devolve algo sobre elas. A guarda confirma antes que a transação é de {@code
 * tenantId}, como em todo adaptador restrito à organização.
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
