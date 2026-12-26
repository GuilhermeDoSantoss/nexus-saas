package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Prepares organizations and memberships for tenant resolution tests ({@code ISO-06}).
 *
 * <p>Organizations and memberships are written the way the application writes them: through the
 * production repositories, as the runtime role, inside a tenant transaction. Revocation and
 * suspension have no production operation yet (member and organization administration), so they are
 * applied by the container superuser, exactly as the stored state those operations will produce:
 * {@code REVOKED} with a revocation time, and {@code SUSPENDED}.
 */
public final class TenantAccessScenario {

  private final OrganizationRepository organizations;
  private final MembershipRepository memberships;
  private final TenantTransactionRunner transactions;

  public TenantAccessScenario(
      OrganizationRepository organizations,
      MembershipRepository memberships,
      TenantTransactionRunner transactions) {
    this.organizations = organizations;
    this.memberships = memberships;
    this.transactions = transactions;
  }

  /** A new, active organization named {@code label} followed by its identifier. */
  public TenantId organization(String label) {
    TenantId id = new TenantId(UUID.randomUUID());
    Organization organization =
        Organization.create(
            id,
            OrganizationName.of(label + " " + id.value()),
            OrganizationSlug.of("org-" + id.value().toString().substring(0, 13)));
    transactions.run(setup(id), () -> organizations.add(organization));
    return id;
  }

  public void grant(TenantId tenant, IdentityId person, MembershipRole role) {
    transactions.run(setup(tenant), () -> memberships.add(Membership.grant(tenant, person, role)));
  }

  /** Revokes an active membership, as member administration will. */
  public static void revoke(TenantId tenant, IdentityId person) throws SQLException {
    superuserUpdate(
        "update public.memberships set status = 'REVOKED', revoked_at = now()"
            + " where tenant_id = ? and identity_id = ? and status = 'ACTIVE'",
        tenant.value(),
        person.value());
  }

  /** Changes the role of a member, as member administration will. */
  public static void changeRole(TenantId tenant, IdentityId person, String role)
      throws SQLException {
    superuserUpdate(
        "update public.memberships set role = ? where tenant_id = ? and identity_id = ?",
        role,
        tenant.value(),
        person.value());
  }

  /**
   * Suspends an active organization, writing the state the operator procedure writes ({@code
   * ORG-04}) without its history and audit event: for tests about the effect of a suspension, not
   * about the procedure itself ({@code OrganizationSuspensionIntegrationTest}).
   */
  public static void suspend(TenantId tenant) throws SQLException {
    superuserUpdate(
        "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
            + " suspension_reason = 'TERMS_VIOLATION' where id = ? and status = 'ACTIVE'",
        tenant.value());
  }

  /** Reactivates a suspended organization. */
  public static void reactivate(TenantId tenant) throws SQLException {
    superuserUpdate(
        "update public.tenants set status = 'ACTIVE', suspended_at = null, suspension_reason = null"
            + " where id = ? and status = 'SUSPENDED'",
        tenant.value());
  }

  // Setup writes need a context; the acting identity is irrelevant to persistence.
  private static TenantContext setup(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private static void superuserUpdate(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
    }
  }
}
