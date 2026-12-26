package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationSlugUnavailableException;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link OrganizationRepository} on the PostgreSQL table {@code tenants}, as the runtime role
 * ({@code ORG-01}).
 *
 * <p><b>Isolation.</b> The table is the tenant root: its Row-Level Security policy compares the
 * row's {@code id} with the tenant bound to the transaction. Each method first asks {@link
 * TenantTransactionGuard} to confirm that the transaction belongs to the organization named, so a
 * call outside {@code TenantTransactionRunner} fails loudly instead of returning nothing. The
 * policy remains what protects the data if this check were ever skipped.
 *
 * <p><b>Privileges.</b> The runtime role holds SELECT, INSERT on {@code (id, slug, name)} and
 * UPDATE on {@code (name, version)} only ({@code ORG-03}). Status, version and creation time start
 * from column defaults, so a new organization is active at version 0 whatever this class sends; the
 * application never writes the slug, the status or the creation time after that. The status changes
 * only through the lifecycle procedure {@code change_organization_status} (ORG-04), run by the
 * database administrator, never by this role. There is no DELETE grant.
 *
 * <p><b>Optimistic concurrency.</b> {@link #rename} compares the version and writes in one
 * statement and returns the new version, so of two changes made from the same version exactly one
 * writes; the other finds no row and writes nothing.
 *
 * <p><b>Errors.</b> Only a unique violation of {@code tenants_slug_key}, identified by the
 * constraint name the server reports, means "slug taken". Any other failure (a primary key
 * collision, a check constraint that disagrees with the domain, a policy that rejects the row, a
 * lost connection) is a defect or an outage and propagates unchanged, to be answered as such by the
 * error handler. Treating every integrity error as a duplicate slug would hide real defects behind
 * a plausible message.
 *
 * <p>Status values are stored as the Blueprint names them ({@code ACTIVE}, {@code SUSPENDED}) and
 * mapped explicitly, so renaming an enum constant can never change what is stored or read.
 */
@Component
final class JdbcOrganizationRepository implements OrganizationRepository, OrganizationStatusLock {

  /** Name of the unique constraint on the slug, as declared in the changeset. */
  static final String SLUG_CONSTRAINT = "tenants_slug_key";

  private static final String INSERT =
      """
      insert into public.tenants (id, slug, name)
      values (:id, :slug, :name)
      """;

  // The version check and the write are one statement; RETURNING gives the version this write
  // produced. Zero rows means the stored version moved (or the organization is not active): the
  // caller reports a failed precondition and nothing was changed.
  private static final String RENAME =
      """
      update public.tenants
         set name = :name, version = version + 1
       where id = :id
         and version = :expectedVersion
         and status = 'ACTIVE'
      returning version
      """;

  private static final String FIND_BY_ID =
      """
      select id, slug, name, status, version
        from public.tenants
       where id = :id
      """;

  // FOR SHARE: a concurrent suspension (an UPDATE of this row) waits until the transaction that
  // read the organization as active ends; concurrent readers do not block each other.
  private static final String LOCK_STATUS =
      """
      select status
        from public.tenants
       where id = :id
         for share
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcOrganizationRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = jdbc;
    this.guard = guard;
  }

  @Override
  public void add(Organization organization) {
    if (organization.version() != 0 || organization.status() != OrganizationStatus.ACTIVE) {
      throw new IllegalArgumentException("Only a new organization can be added");
    }
    guard.requireActive(organization.id());
    try {
      jdbc.sql(INSERT)
          .param("id", organization.id().value())
          .param("slug", organization.slug().value())
          .param("name", organization.name().value())
          .update();
    } catch (DuplicateKeyException duplicate) {
      if (SLUG_CONSTRAINT.equals(violatedConstraint(duplicate))) {
        throw new OrganizationSlugUnavailableException(duplicate);
      }
      throw duplicate;
    }
  }

  @Override
  public OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion) {
    guard.requireActive(id);
    List<Long> versions =
        jdbc.sql(RENAME)
            .param("id", id.value())
            .param("name", name.value())
            .param("expectedVersion", expectedVersion)
            .query(Long.class)
            .list();
    return versions.isEmpty() ? OptionalLong.empty() : OptionalLong.of(versions.getFirst());
  }

  @Override
  public Optional<OrganizationStatus> lockStatus(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(LOCK_STATUS)
        .param("id", tenantId.value())
        .query(String.class)
        .optional()
        .map(OrganizationStatus::valueOf);
  }

  @Override
  public Optional<Organization> findById(TenantId id) {
    guard.requireActive(id);
    return jdbc.sql(FIND_BY_ID).param("id", id.value()).query(this::toOrganization).optional();
  }

  private Organization toOrganization(ResultSet row, int rowNumber) throws SQLException {
    return Organization.restore(
        new TenantId(row.getObject("id", UUID.class)),
        new OrganizationName(row.getString("name")),
        new OrganizationSlug(row.getString("slug")),
        status(row.getString("status")),
        row.getLong("version"));
  }

  private static OrganizationStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> OrganizationStatus.ACTIVE;
      case "SUSPENDED" -> OrganizationStatus.SUSPENDED;
      // Unreachable while the tenants_status_valid constraint holds; failing is the safe answer.
      default -> throw new IllegalStateException("Unknown organization status in the store");
    };
  }

  /**
   * The constraint named by the server in the error, or null. Read from the server's own message
   * (field {@code n}), never parsed from the localized text.
   */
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
