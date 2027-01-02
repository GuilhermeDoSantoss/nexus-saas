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

/**
 * O {@link ListAuditEventsUseCase} padrão.
 *
 * <p>Primeiro a matriz ({@code AUDIT_READ}: OWNER e ADMIN; os demais recebem {@code 403} antes de
 * qualquer conexão). Depois, uma transação de tenant só de leitura com exatamente duas consultas de
 * negócio, depois de a organização ser ligada, seja qual for o tamanho da página: a página de
 * eventos, filtrada antes do limite, e um lote dos nomes atuais dos autores distintos que estão
 * nela ({@link MemberDisplayNames}). Não há uma consulta por evento (sem N+1). Um ADMIN também vê
 * eventos sobre OWNERs, como a matriz concede (decisão D7).
 *
 * <p>Nada é gravado: a trilha continua só recebendo acréscimos, e este caso de uso não tem porta de
 * escrita nenhuma.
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
                  context.tenantId(),
                  read.stream().flatMap(entry -> entry.actor().stream()).toList());
          List<AuditEntry> named =
              read.stream()
                  .map(entry -> entry.withActorCurrentName(entry.actor().map(current::get)))
                  .toList();
          return KeysetSlice.of(named, query.page());
        });
  }
}
