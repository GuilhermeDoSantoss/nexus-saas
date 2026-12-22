package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembership;
import com.guilhermedosantoss.nexus.organizations.application.dto.ActiveMembershipQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ActiveMembershipLookup} on the two restricted lookup functions of ADR-013, as the runtime
 * role ({@code ISO-06}).
 *
 * <p><b>One statement, one snapshot.</b> The identity ({@code lookup.identity_of_principal}) and
 * the active memberships ({@code lookup.memberships_of_principal}) are read by a single statement,
 * so both come from the same database snapshot: a revocation or a suspension committed before the
 * statement is seen by it, and no state in between two reads can be mixed. It is one round trip per
 * resolution, whatever the number of organizations the person belongs to; the organization filter
 * is applied to the function's result, at most one row per organization by the primary key of
 * {@code memberships}.
 *
 * <p><b>No tenant context, no transaction.</b> Both functions are {@code SECURITY DEFINER}, owned
 * by {@code nexus_lookup}; they return only rows of the principal named in their arguments, which
 * is why they can run before a tenant is chosen. The runtime role still cannot read {@code
 * identities}, {@code memberships} or {@code tenants} across tenants directly. Outside a
 * transaction the statement commits on its own, like any read.
 *
 * <p><b>Failures.</b> A database failure propagates unchanged (the edge answers {@code 503} for an
 * unreachable database). A result that the constraints should make impossible (an unknown role or
 * state, a membership without an identity, two rows for one organization) fails with {@link
 * IllegalStateException}: the store is inconsistent and no access is granted.
 *
 * <p>Nothing is logged: the subject identifies a person.
 */
@Component
final class JdbcActiveMembershipLookup implements ActiveMembershipLookup {

  // The identity function runs once per returned row, and at most one row is returned.
  private static final String FIND =
      """
      select lookup.identity_of_principal(:issuer, :subject) as identity_id,
             m.tenant_id,
             m.role,
             m.tenant_status
        from lookup.memberships_of_principal(:issuer, :subject) as m
       where m.tenant_id = :tenantId
      """;

  private final JdbcClient jdbc;

  JdbcActiveMembershipLookup(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<ActiveMembership> find(ActiveMembershipQuery query) {
    List<ActiveMembership> rows =
        jdbc.sql(FIND)
            .param("issuer", query.issuer())
            .param("subject", query.subject())
            .param("tenantId", query.tenantId().value())
            .query(JdbcActiveMembershipLookup::toMembership)
            .list();
    if (rows.size() > 1) {
      throw new IllegalStateException("More than one membership for one organization");
    }
    return rows.stream().findFirst();
  }

  private static ActiveMembership toMembership(ResultSet row, int rowNumber) throws SQLException {
    UUID identity = row.getObject("identity_id", UUID.class);
    if (identity == null) {
      throw new IllegalStateException("Membership found for a principal without an identity");
    }
    return new ActiveMembership(
        new IdentityId(identity),
        new TenantId(row.getObject("tenant_id", UUID.class)),
        role(row.getString("role")),
        suspended(row.getString("tenant_status")));
  }

  // Explicit names, so renaming a constant can never change what is read. The defaults are
  // unreachable while the CHECK constraints of memberships and tenants hold; failing is the safe
  // answer if they ever do not.
  private static TenantRole role(String stored) {
    return switch (stored) {
      case "OWNER" -> TenantRole.OWNER;
      case "ADMIN" -> TenantRole.ADMIN;
      case "MANAGER" -> TenantRole.MANAGER;
      case "MEMBER" -> TenantRole.MEMBER;
      case "VIEWER" -> TenantRole.VIEWER;
      default -> throw new IllegalStateException("Unknown membership role in the store");
    };
  }

  private static boolean suspended(String stored) {
    return switch (stored) {
      case "ACTIVE" -> false;
      case "SUSPENDED" -> true;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
