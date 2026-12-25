package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ListAuditEventsUseCase}.
 *
 * <p>The matrix first ({@code AUDIT_READ}: OWNER and ADMIN; everyone else {@code 403} before any
 * connection). Then one read-only tenant transaction with exactly two business queries after the
 * tenant is bound, whatever the page size: the page of events, filtered before the limit, and one
 * batch of the current display names of the distinct authors on it ({@link MemberDisplayNames}). No
 * query per event (no N+1). An ADMIN sees events about OWNERs too, as the matrix grants (decision
 * D7).
 *
 * <p>Nothing is written: the trail stays append-only, and this use case has no write port at all.
 */
public final class DefaultListAuditEventsUseCase implements ListAuditEventsUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final AuditTrailQueries trail;
  private final MemberDisplayNames names;

  public DefaultListAuditEventsUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      AuditTrailQueries trail,
      MemberDisplayNames names) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.trail = Objects.requireNonNull(trail, "trail");
    this.names = Objects.requireNonNull(names, "names");
  }

  @Override
  public KeysetSlice<AuditEntry> execute(ListAuditEventsQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.AUDIT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    return transactions.read(
        context,
        () -> {
          List<AuditEntry> read = trail.page(context.tenantId(), query.filter(), query.page());
          Map<IdentityId, String> current =
              names.currentNamesOf(
                  context.tenantId(), read.stream().map(AuditEntry::actor).toList());
          List<AuditEntry> named =
              read.stream()
                  .map(entry ->
                      entry.withActorCurrentName(Optional.ofNullable(current.get(entry.actor()))))
                  .toList();
          return KeysetSlice.of(named, query.page());
        });
  }
}
