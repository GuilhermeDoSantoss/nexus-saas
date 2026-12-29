package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link AuditTrailQueries} in one statement over {@code audit_events}, as the runtime role with
 * its column grant (decision D4) and under Row-Level Security.
 *
 * <p>The statement is assembled from fixed fragments only: each filter adds a constant condition
 * with a bound parameter, never a value written into the text. The order {@code occurred_at desc,
 * id desc} with the keyset {@code (occurred_at, id) < (:afterAt, :afterId)} is served by {@code
 * audit_events_tenant_occurred_idx (tenant_id, occurred_at, id)} read backwards, so a page costs
 * the rows it returns, not the size of the trail; the filters are part of the same scan.
 */
@Component
final class JdbcAuditTrailQueries implements AuditTrailQueries {

  private static final String PAGE =
      "select id, occurred_at, action, resource_type, resource_id, actor_kind, actor_identity_id,"
          + " previous_role, new_role from public.audit_events where tenant_id = :tenantId"
          // In the statement and not over its result, so a page is never short because of them.
          + " and resource_type <> :financial";
  private static final String BY_ACTION = " and action = :action";
  private static final String BY_RESOURCE_TYPE = " and resource_type = :resourceType";
  private static final String BY_RESOURCE_ID = " and resource_id = :resourceId";
  private static final String FROM = " and occurred_at >= :from";
  private static final String TO = " and occurred_at < :to";
  private static final String AFTER = " and (occurred_at, id) < (:afterAt, :afterId)";
  private static final String ORDER = " order by occurred_at desc, id desc limit :rows";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcAuditTrailQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<AuditEntry> page(
      TenantId tenantId, AuditFilter filter, PageRequest<AuditCursor> page) {
    guard.requireActive(tenantId);
    StringBuilder sql = new StringBuilder(PAGE);
    filter.action().ifPresent(value -> sql.append(BY_ACTION));
    filter.resourceType().ifPresent(value -> sql.append(BY_RESOURCE_TYPE));
    filter.resourceId().ifPresent(value -> sql.append(BY_RESOURCE_ID));
    filter.from().ifPresent(value -> sql.append(FROM));
    filter.to().ifPresent(value -> sql.append(TO));
    page.after().ifPresent(value -> sql.append(AFTER));
    sql.append(ORDER);
    JdbcClient.StatementSpec statement =
        jdbc.sql(sql.toString())
            .param("tenantId", tenantId.value())
            .param("financial", AuditAction.FINANCIAL_RESOURCE_TYPE)
            .param("rows", page.rowsToRead());
    filter.action().ifPresent(value -> statement.param("action", value));
    filter.resourceType().ifPresent(value -> statement.param("resourceType", value));
    filter.resourceId().ifPresent(value -> statement.param("resourceId", value));
    filter.from().ifPresent(value -> statement.param("from", Timestamp.from(value)));
    filter.to().ifPresent(value -> statement.param("to", Timestamp.from(value)));
    page.after()
        .ifPresent(cursor ->
            statement
                .param("afterAt", Timestamp.from(cursor.occurredAt()))
                .param("afterId", cursor.id()));
    return statement.query((row, number) -> entry(row)).list();
  }

  private static AuditEntry entry(ResultSet row) throws SQLException {
    AuditActorKind kind = actorKind(row.getString("actor_kind"));
    return new AuditEntry(
        row.getObject("id", UUID.class),
        row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
        row.getString("action"),
        row.getString("resource_type"),
        row.getString("resource_id"),
        kind,
        // A platform operator's identifier is read by nobody here: it is not an identity, and the
        // organization does not see it. The platform itself has none.
        kind == AuditActorKind.IDENTITY
            ? Optional.of(new IdentityId(row.getObject("actor_identity_id", UUID.class)))
            : Optional.empty(),
        Optional.empty(),
        role(row.getString("previous_role")),
        role(row.getString("new_role")));
  }

  // Mapped explicitly: an unknown stored kind is a defect, never silently read as another kind.
  private static AuditActorKind actorKind(String stored) {
    return switch (stored) {
      case "IDENTITY" -> AuditActorKind.IDENTITY;
      case "PLATFORM_OPERATOR" -> AuditActorKind.PLATFORM_OPERATOR;
      case "SYSTEM" -> AuditActorKind.SYSTEM;
      default -> throw new IllegalStateException("unknown audit actor kind: " + stored);
    };
  }

  private static Optional<TenantRole> role(String stored) {
    return Optional.ofNullable(stored).map(TenantRole::valueOf);
  }
}
