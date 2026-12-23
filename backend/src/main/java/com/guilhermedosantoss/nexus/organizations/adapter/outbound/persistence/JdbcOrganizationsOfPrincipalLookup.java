package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationsOfPrincipalLookup;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link OrganizationsOfPrincipalLookup} on the restricted function {@code
 * lookup.organizations_of_principal} (ADR-013), as the runtime role ({@code ORG-03}).
 *
 * <p><b>One statement for the whole list.</b> The function joins identity, memberships and
 * organizations inside the database and returns every organization of the principal at once, in
 * slug order, from one snapshot: no query per organization, and no state mixed from two moments.
 *
 * <p><b>No tenant context.</b> The function is {@code SECURITY DEFINER}, owned by {@code
 * nexus_lookup}, and returns only the rows of the principal named in its arguments. The runtime
 * role still cannot read {@code tenants} or {@code memberships} across organizations directly.
 *
 * <p><b>Failures.</b> A database failure propagates unchanged ({@code 503} at the edge). A value
 * the constraints make impossible (unknown role or status) fails with {@link
 * IllegalStateException}: the store is inconsistent and nothing is returned. Nothing is logged: the
 * subject identifies a person.
 */
@Component
final class JdbcOrganizationsOfPrincipalLookup implements OrganizationsOfPrincipalLookup {

  private static final String LIST =
      """
      select tenant_id, name, slug, tenant_status, role
        from lookup.organizations_of_principal(:issuer, :subject)
      """;

  private final JdbcClient jdbc;

  JdbcOrganizationsOfPrincipalLookup(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public List<MyOrganization> organizationsOf(String issuer, String subject) {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    return jdbc.sql(LIST)
        .param("issuer", issuer)
        .param("subject", subject)
        .query(JdbcOrganizationsOfPrincipalLookup::toOrganization)
        .list();
  }

  private static MyOrganization toOrganization(ResultSet row, int rowNumber) throws SQLException {
    return new MyOrganization(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        row.getString("name"),
        row.getString("slug"),
        status(row.getString("tenant_status")),
        role(row.getString("role")));
  }

  // Explicit names, so renaming a constant can never change what is read. The defaults are
  // unreachable while the CHECK constraints of memberships and tenants hold.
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

  private static OrganizationStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> OrganizationStatus.ACTIVE;
      case "SUSPENDED" -> OrganizationStatus.SUSPENDED;
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }
}
