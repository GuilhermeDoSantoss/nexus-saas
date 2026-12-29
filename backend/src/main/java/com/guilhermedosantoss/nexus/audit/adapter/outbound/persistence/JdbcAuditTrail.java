package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.AfterCommit;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Types;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link AuditTrail} over {@code audit_events}.
 *
 * <p>Order: the guard first (the active tenant transaction must be the event's organization), then
 * one {@code INSERT}. The time is the database's. The correlation id is taken from the logging
 * context the correlation filter fills for every HTTP request ({@code correlationId}), so the
 * business record and the technical logs of one request can be joined without threading the id
 * through every use case; outside a request it is absent. Only a value of the format the filter
 * accepts is stored, so nothing else can be smuggled into the column through the logging context. A
 * role change also stores the previous and the new role ({@code ACC-02}); other events store
 * neither. An event without an actor is stored without one, and the database itself writes that the
 * platform is its author ({@code PAY-04}): this role may not write the kind of author.
 *
 * <p>Business metric (OBS-02): every appended event is counted by action ({@code
 * nexus_audit_events_total}) <em>after</em> the transaction commits, through a transaction
 * synchronization, so an operation that rolls back is never counted; organizations provisioned,
 * invitations created and accepted, projects created and tasks completed are all audited actions,
 * so they need no counter of their own. The action is a closed catalogue; no tenant or identity is
 * a label. Events written by the operator procedure in SQL (suspension, reactivation) do not pass
 * through here and are not counted.
 */
@Component
final class JdbcAuditTrail implements AuditTrail {

  static final String CORRELATION_ID_LOGGING_KEY = "correlationId";

  private static final Pattern CORRELATION_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{7,63}");

  private static final String APPEND =
      """
      insert into public.audit_events
        (tenant_id, id, actor_identity_id, action, resource_type, resource_id, correlation_id,
         previous_role, new_role)
      values
        (:tenantId, :id, :actor, :action, :resourceType, :resourceId, :correlationId,
         :previousRole, :newRole)
      """;

  // One row per element of the two arrays, in their order; every other value is shared by the
  // batch. The arrays are parameters, so the statement text never depends on the data.
  private static final String APPEND_ALL =
      """
      insert into public.audit_events
        (tenant_id, id, actor_identity_id, action, resource_type, resource_id, correlation_id)
      select :tenantId, batch.id, :actor, :action, :resourceType, batch.resource_id, :correlationId
        from unnest(:ids, :resourceIds) as batch (id, resource_id)
      """;

  private static final String EVENTS_METER = "nexus.audit.events";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;
  private final MeterRegistry meters;

  JdbcAuditTrail(JdbcClient jdbc, TenantTransactionGuard guard, MeterRegistry meters) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
    this.meters = Objects.requireNonNull(meters, "meters");
  }

  @Override
  public void append(AuditEvent event) {
    Objects.requireNonNull(event, "event");
    guard.requireActive(event.tenantId());
    jdbc.sql(APPEND)
        .param("tenantId", event.tenantId().value())
        .param("id", event.id())
        .param("actor", actorOf(event), Types.OTHER)
        .param("action", event.action())
        .param("resourceType", event.resourceType())
        .param("resourceId", event.resourceId())
        .param("correlationId", currentCorrelationId())
        .param("previousRole", roleName(event.previousRole()), Types.VARCHAR)
        .param("newRole", roleName(event.newRole()), Types.VARCHAR)
        .update();
    countAfterCommit(event.action(), 1);
  }

  @Override
  public void appendAll(List<AuditEvent> events) {
    Objects.requireNonNull(events, "events");
    if (events.isEmpty()) {
      throw new IllegalArgumentException("An empty batch has nothing to append");
    }
    AuditEvent first = events.getFirst();
    for (AuditEvent event : events) {
      if (!event.tenantId().equals(first.tenantId())
          || !event.actor().equals(first.actor())
          || !event.action().equals(first.action())
          || !event.resourceType().equals(first.resourceType())
          || event.previousRole() != null) {
        throw new IllegalArgumentException("A batch holds one action of one actor");
      }
    }
    guard.requireActive(first.tenantId());
    jdbc.sql(APPEND_ALL)
        .param("tenantId", first.tenantId().value())
        .param("actor", actorOf(first), Types.OTHER)
        .param("action", first.action())
        .param("resourceType", first.resourceType())
        .param("correlationId", currentCorrelationId())
        .param("ids", events.stream().map(AuditEvent::id).toArray(UUID[]::new))
        .param("resourceIds", events.stream().map(AuditEvent::resourceId).toArray(String[]::new))
        .update();
    countAfterCommit(first.action(), events.size());
  }

  private static UUID actorOf(AuditEvent event) {
    return event.actor().map(IdentityId::value).orElse(null);
  }

  // Stored as the names the database checks (audit_events_role_change_valid); explicit, so renaming
  // a constant can never change what the trail says.
  private static String roleName(TenantRole role) {
    if (role == null) {
      return null;
    }
    return switch (role) {
      case OWNER -> "OWNER";
      case ADMIN -> "ADMIN";
      case MANAGER -> "MANAGER";
      case MEMBER -> "MEMBER";
      case VIEWER -> "VIEWER";
    };
  }

  private static String currentCorrelationId() {
    String value = MDC.get(CORRELATION_ID_LOGGING_KEY);
    return value != null && CORRELATION_ID.matcher(value).matches() ? value : null;
  }

  // Counted when the transaction commits, never before: a rollback leaves the counter as it was
  // (AfterCommit; without a managed transaction nothing is counted, and the guard above already
  // requires one).
  private void countAfterCommit(String action, int events) {
    AfterCommit.run(() -> meters.counter(EVENTS_METER, "action", action).increment(events));
  }
}
