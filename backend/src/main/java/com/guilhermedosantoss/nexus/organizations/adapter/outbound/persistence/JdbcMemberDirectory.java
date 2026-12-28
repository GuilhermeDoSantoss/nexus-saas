package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link MemberDirectory} on {@code memberships}, as the runtime role ({@code ACC-02}).
 *
 * <p><b>Isolation.</b> Each method first asks {@link TenantTransactionGuard} to confirm the
 * transaction belongs to the organization named; the statements filter by {@code tenant_id} and the
 * canonical policy filters again, so a page can only ever hold this organization's members.
 *
 * <p><b>Cost.</b> One statement per page, no per-row query. Keyset pagination on the primary key
 * {@code (tenant_id, identity_id)}: the index delivers the rows of one organization already in
 * identity order, starting after the last identity of the previous page, so a page costs the same
 * however deep it is. The caller bounds the page size.
 *
 * <p><b>Two statements per page method</b> (first page, next page) instead of a nullable parameter,
 * so each keeps a plain plan on the index.
 */
@Component
final class JdbcMemberDirectory implements MemberDirectory {

  private static final String MEMBERS_FIRST_PAGE =
      """
      select identity_id, role, status, created_at, revoked_at
        from public.memberships
       where tenant_id = :tenantId
         and status = :status
       order by identity_id
       limit :size
      """;

  private static final String MEMBERS_NEXT_PAGE =
      """
      select identity_id, role, status, created_at, revoked_at
        from public.memberships
       where tenant_id = :tenantId
         and status = :status
         and identity_id > :after
       order by identity_id
       limit :size
      """;

  // Only the identifier is selected: the collaboration view must not be able to receive any other
  // column, whatever the caller does with the result.
  private static final String ACTIVE_FIRST_PAGE =
      """
      select identity_id
        from public.memberships
       where tenant_id = :tenantId
         and status = 'ACTIVE'
       order by identity_id
       limit :size
      """;

  private static final String ACTIVE_NEXT_PAGE =
      """
      select identity_id
        from public.memberships
       where tenant_id = :tenantId
         and status = 'ACTIVE'
         and identity_id > :after
       order by identity_id
       limit :size
      """;

  // Stays inside the key range of one organization; the only use is one number per dashboard.
  private static final String COUNT_ACTIVE =
      "select count(*) from public.memberships where tenant_id = :tenantId and status = 'ACTIVE'";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcMemberDirectory(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<MemberSummary> members(
      TenantId tenantId, MembershipStatus status, Optional<IdentityId> after, int size) {
    guard.requireActive(tenantId);
    requirePositive(size);
    JdbcClient.StatementSpec statement =
        jdbc.sql(after.isPresent() ? MEMBERS_NEXT_PAGE : MEMBERS_FIRST_PAGE)
            .param("tenantId", tenantId.value())
            .param("status", status.name())
            .param("size", size);
    after.ifPresent(identity -> statement.param("after", identity.value()));
    return statement.query(JdbcMemberDirectory::toSummary).list();
  }

  @Override
  public List<IdentityId> activeMembers(TenantId tenantId, Optional<IdentityId> after, int size) {
    guard.requireActive(tenantId);
    requirePositive(size);
    JdbcClient.StatementSpec statement =
        jdbc.sql(after.isPresent() ? ACTIVE_NEXT_PAGE : ACTIVE_FIRST_PAGE)
            .param("tenantId", tenantId.value())
            .param("size", size);
    after.ifPresent(identity -> statement.param("after", identity.value()));
    return statement
        .query((row, number) -> new IdentityId(row.getObject("identity_id", UUID.class)))
        .list();
  }

  @Override
  public long countActiveMembers(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(COUNT_ACTIVE).param("tenantId", tenantId.value()).query(Long.class).single();
  }

  private static void requirePositive(int size) {
    if (size < 1) {
      throw new IllegalArgumentException("A page holds at least one member");
    }
  }

  private static MemberSummary toSummary(ResultSet row, int rowNumber) throws SQLException {
    Timestamp revokedAt = row.getTimestamp("revoked_at");
    return new MemberSummary(
        new IdentityId(row.getObject("identity_id", UUID.class)),
        JdbcMembershipRepository.role(row.getString("role")),
        JdbcMembershipRepository.status(row.getString("status")),
        row.getTimestamp("created_at").toInstant(),
        revokedAt == null ? null : revokedAt.toInstant());
  }
}
