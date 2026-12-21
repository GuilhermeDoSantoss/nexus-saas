package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipAlreadyExistsException;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link MembershipRepository} on the tenant-scoped table {@code memberships}, as the runtime role
 * ({@code ORG-06}).
 *
 * <p><b>Isolation.</b> The canonical policy compares {@code tenant_id} with the tenant bound to the
 * transaction; each method first asks {@link TenantTransactionGuard} to confirm the transaction
 * belongs to the organization named, so a call outside {@code TenantTransactionRunner} fails loudly
 * instead of reading nothing. The statements still filter by {@code tenant_id}: the policy is the
 * last barrier, not the only one (ISO-02).
 *
 * <p><b>Privileges.</b> The runtime role holds SELECT and INSERT on {@code (tenant_id, identity_id,
 * role)} only: status, creation and revocation time start from the column defaults, so a new
 * membership is always active. No UPDATE or DELETE: revocation and role changes arrive with member
 * administration.
 *
 * <p><b>Errors.</b> Only a unique violation of {@code memberships_pkey} means "already a member". A
 * missing identity or organization (foreign keys), a check constraint or a policy refusal is a
 * defect of the caller and propagates unchanged.
 *
 * <p>Role and status are stored as the names the Blueprint uses and mapped explicitly, so renaming
 * an enum constant can never change what is stored or read.
 */
@Component
final class JdbcMembershipRepository implements MembershipRepository {

  /** The primary key (tenant_id, identity_id), as declared in the changeset. */
  static final String PRIMARY_KEY = "memberships_pkey";

  private static final String INSERT =
      """
      insert into public.memberships (tenant_id, identity_id, role)
      values (:tenantId, :identityId, :role)
      """;

  private static final String FIND =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id = :identityId
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcMembershipRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = jdbc;
    this.guard = guard;
  }

  @Override
  public void add(Membership membership) {
    if (membership.status() != MembershipStatus.ACTIVE) {
      throw new IllegalArgumentException("Only an active membership can be added");
    }
    guard.requireActive(membership.tenantId());
    try {
      jdbc.sql(INSERT)
          .param("tenantId", membership.tenantId().value())
          .param("identityId", membership.identityId().value())
          .param("role", membership.role().name())
          .update();
    } catch (DuplicateKeyException duplicate) {
      if (PRIMARY_KEY.equals(violatedConstraint(duplicate))) {
        throw new MembershipAlreadyExistsException(duplicate);
      }
      throw duplicate;
    }
  }

  @Override
  public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("identityId", identityId.value())
        .query(JdbcMembershipRepository::toMembership)
        .optional();
  }

  private static Membership toMembership(ResultSet row, int rowNumber) throws SQLException {
    return Membership.restore(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        new IdentityId(row.getObject("identity_id", UUID.class)),
        role(row.getString("role")),
        status(row.getString("status")));
  }

  // Unreachable defaults while the memberships_role_valid and memberships_status_valid
  // constraints hold; failing is the safe answer if they ever do not.
  private static MembershipRole role(String stored) {
    return switch (stored) {
      case "OWNER" -> MembershipRole.OWNER;
      case "ADMIN" -> MembershipRole.ADMIN;
      case "MANAGER" -> MembershipRole.MANAGER;
      case "MEMBER" -> MembershipRole.MEMBER;
      case "VIEWER" -> MembershipRole.VIEWER;
      default -> throw new IllegalStateException("Unknown membership role in the store");
    };
  }

  private static MembershipStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> MembershipStatus.ACTIVE;
      case "REVOKED" -> MembershipStatus.REVOKED;
      default -> throw new IllegalStateException("Unknown membership status in the store");
    };
  }

  /** The constraint the server names in the error (field {@code n}), or null. */
  private static String violatedConstraint(DuplicateKeyException duplicate) {
    for (Throwable cause = duplicate; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException psql) {
        ServerErrorMessage message = psql.getServerErrorMessage();
        return message == null ? null : message.getConstraint();
      }
    }
    return null;
  }
}
