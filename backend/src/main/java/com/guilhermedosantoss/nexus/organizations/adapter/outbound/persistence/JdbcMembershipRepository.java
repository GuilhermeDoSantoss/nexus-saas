package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipAlreadyExistsException;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipLock;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataAccessException;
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
 * <p><b>Privileges.</b> The runtime role holds SELECT, INSERT on {@code (tenant_id, identity_id,
 * role)} and UPDATE on {@code (role, status)} only: a new membership starts from the column
 * defaults, so it is always active; a membership never moves to another organization or person; the
 * database stamps when it ended (trigger {@code memberships_stamp_revocation}). No DELETE: a
 * removed member is a revoked row.
 *
 * <p><b>Locks ({@code ACC-02}, {@code PRJ-01}, {@code PRJ-05}).</b> Three statements lock
 * membership rows: {@link #lockForAdministration} for update, for member administration; {@link
 * #lockAgainstChange} for share, for a capability that must act with the role the member still
 * holds at commit (project creation); and {@link #lockAllAgainstChange} for share, the same for
 * several members at once in identity order (project participants). Both bound their wait with a
 * transaction-local {@code lock_timeout}; a wait past it fails as {@code
 * CannotAcquireLockException}, a transient error the HTTP edge answers with {@code 503}, after the
 * transaction rolled back with nothing changed.
 *
 * <p><b>Errors.</b> Only a unique violation of {@code memberships_pkey} means "already a member". A
 * missing identity or organization (foreign keys), a check constraint or a policy refusal is a
 * defect of the caller and propagates unchanged.
 *
 * <p>Role and status are stored as the names the Blueprint uses and mapped explicitly, so renaming
 * an enum constant can never change what is stored or read.
 */
@Component
final class JdbcMembershipRepository implements MembershipRepository, MembershipLock {

  /** The primary key (tenant_id, identity_id), as declared in the changeset. */
  static final String PRIMARY_KEY = "memberships_pkey";

  private static final String INSERT =
      """
      insert into public.memberships (tenant_id, identity_id, role)
      values (:tenantId, :identityId, :role)
      """;

  // FOR SHARE: blocks a role change or a revocation (UPDATE) until this transaction ends, without
  // blocking another share lock. In READ COMMITTED, waiting for a change in progress returns the
  // row as that change committed it.
  private static final String LOCK_AGAINST_CHANGE =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id = :identityId
         for share
      """;

  // The same share lock over several rows, taken in identity order in one pass (PRJ-05).
  private static final String LOCK_ALL_AGAINST_CHANGE =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id in (:identityIds)
       order by identity_id
         for share
      """;

  private static final String FIND =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and identity_id = :identityId
      """;

  /**
   * How long a member administration change waits for the rows another one holds. Changes are short
   * (a few statements, no external call), so a wait this long means something is stuck; the caller
   * gets a retryable error instead of holding a connection indefinitely.
   */
  static final String LOCK_TIMEOUT = "5s";

  // SET LOCAL: the bound lasts until the end of this transaction and never leaks to the pooled
  // connection. Not set_config: only the tenant transaction runner names session settings through
  // it (TenantSettingOwnershipTest). A literal, because SET takes no bind parameter.
  private static final String BOUND_LOCK_WAIT = "set local lock_timeout = '" + LOCK_TIMEOUT + "'";

  // The rows a member change depends on, locked in one statement. ORDER BY is applied before the
  // locks and identity_id cannot change, so every transaction that locks membership rows through
  // this statement takes them in one pass, in identity order: among such transactions no waiting
  // cycle forms on these rows (reasoned, not testable deterministically).
  // In READ COMMITTED a statement that waited for a row re-reads its committed version and
  // re-applies the WHERE: an OWNER demoted or removed by the transaction it waited for is no longer
  // returned, which is exactly what keeps two concurrent changes from removing the last two OWNERs.
  // The actor and the target are always returned (when they exist), whatever their role.
  private static final String LOCK_FOR_ADMINISTRATION =
      """
      select tenant_id, identity_id, role, status
        from public.memberships
       where tenant_id = :tenantId
         and (identity_id in (:actor, :target) or (role = 'OWNER' and status = 'ACTIVE'))
       order by identity_id
         for update
      """;

  private static final String UPDATE =
      """
      update public.memberships
         set role = :role, status = :status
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

  @Override
  public LockedMemberships lockForAdministration(
      TenantId tenantId, IdentityId actor, IdentityId target) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    List<Membership> rows;
    try {
      rows =
          jdbc.sql(LOCK_FOR_ADMINISTRATION)
              .param("tenantId", tenantId.value())
              .param("actor", actor.value())
              .param("target", target.value())
              .query(JdbcMembershipRepository::toMembership)
              .list();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "Membership rows");
    }
    Set<IdentityId> owners = new HashSet<>();
    Optional<Membership> actorRow = Optional.empty();
    Optional<Membership> targetRow = Optional.empty();
    for (Membership row : rows) {
      if (row.isActiveOwner()) {
        owners.add(row.identityId());
      }
      if (row.identityId().equals(actor)) {
        actorRow = Optional.of(row);
      }
      if (row.identityId().equals(target)) {
        // A separate instance when the actor acts on itself, so changing the target can never
        // alter the actor value the caller already checked.
        targetRow = Optional.of(copyOf(row));
      }
    }
    return new LockedMemberships(actorRow, targetRow, owners);
  }

  @Override
  public Optional<Membership> lockAgainstChange(TenantId tenantId, IdentityId identityId) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(LOCK_AGAINST_CHANGE)
          .param("tenantId", tenantId.value())
          .param("identityId", identityId.value())
          .query(JdbcMembershipRepository::toMembership)
          .optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A membership row");
    }
  }

  @Override
  public List<Membership> lockAllAgainstChange(TenantId tenantId, Set<IdentityId> identityIds) {
    guard.requireActive(tenantId);
    if (identityIds.isEmpty()) {
      return List.of();
    }
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(LOCK_ALL_AGAINST_CHANGE)
          .param("tenantId", tenantId.value())
          .param("identityIds", identityIds.stream().map(IdentityId::value).toList())
          .query(JdbcMembershipRepository::toMembership)
          .list();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A membership row");
    }
  }

  @Override
  public void update(Membership membership) {
    guard.requireActive(membership.tenantId());
    int updated =
        jdbc.sql(UPDATE)
            .param("tenantId", membership.tenantId().value())
            .param("identityId", membership.identityId().value())
            .param("role", membership.role().name())
            .param("status", membership.status().name())
            .update();
    if (updated != 1) {
      throw new IllegalStateException("A locked membership was not updated");
    }
  }

  private static Membership copyOf(Membership row) {
    return Membership.restore(row.tenantId(), row.identityId(), row.role(), row.status());
  }

  private static Membership toMembership(ResultSet row, int rowNumber) throws SQLException {
    return Membership.restore(
        new TenantId(row.getObject("tenant_id", UUID.class)),
        new IdentityId(row.getObject("identity_id", UUID.class)),
        role(row.getString("role")),
        status(row.getString("status")));
  }

  // Unreachable defaults while the memberships_role_valid and memberships_status_valid
  // constraints hold; failing is the safe answer if they ever do not. Package-private: the member
  // directory reads the same columns and must map them the same way.
  static MembershipRole role(String stored) {
    return switch (stored) {
      case "OWNER" -> MembershipRole.OWNER;
      case "ADMIN" -> MembershipRole.ADMIN;
      case "MANAGER" -> MembershipRole.MANAGER;
      case "MEMBER" -> MembershipRole.MEMBER;
      case "VIEWER" -> MembershipRole.VIEWER;
      default -> throw new IllegalStateException("Unknown membership role in the store");
    };
  }

  static MembershipStatus status(String stored) {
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
