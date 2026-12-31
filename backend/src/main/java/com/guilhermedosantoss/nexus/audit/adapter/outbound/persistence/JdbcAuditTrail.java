package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.AfterCommit;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Types;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link AuditTrail} sobre {@code audit_events}.
 *
 * <p>A ordem: primeiro a guarda (a transação de tenant ativa precisa ser a da organização do
 * evento), e depois um {@code INSERT}. A hora é a do banco. O correlation id vem do contexto de log
 * que o filtro de correlação preenche em toda requisição HTTP ({@code correlationId}), para que o
 * registro de negócio e os logs técnicos de uma requisição possam ser ligados sem passar o
 * identificador por todo caso de uso; fora de uma requisição, ele fica ausente. Só um valor no
 * formato que o filtro aceita é gravado, então nada mais consegue entrar na coluna pelo contexto de
 * log. Uma mudança de papel grava também o papel anterior e o novo ({@code ACC-02}); os outros
 * eventos não gravam nenhum dos dois. Um evento sem autor é gravado sem autor, e o próprio banco
 * escreve que o autor é a plataforma ({@code PAY-04}): esta role não pode escrever o tipo de autor.
 *
 * <p>Métrica de negócio (OBS-02): todo evento gravado é contado por ação ({@code
 * nexus_audit_events_total}) <em>depois</em> do commit, por uma sincronização de transação, então
 * uma operação desfeita nunca é contada. Organizações provisionadas, convites criados e aceitos,
 * projetos criados e tarefas concluídas são todos ações auditadas, e não precisam de um contador
 * próprio. A ação vem de um catálogo fechado; nenhum tenant e nenhuma identidade é rótulo. Os
 * eventos que o procedimento do operador grava em SQL (suspensão, reativação) não passam por aqui e
 * não são contados.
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

  // Uma linha por elemento dos dois arrays, na ordem deles; todos os outros valores são comuns ao
  // lote. Os arrays são parâmetros, então o texto da instrução nunca depende dos dados.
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

  /**
   * Toda ação do catálogo tem o seu contador desde o início, em zero. Um que nascesse com o
   * primeiro evento já apareceria valendo um, e o {@code increase()} do Prometheus, que compara
   * duas leituras, perderia a primeira ativação do PRO, ou a primeira organização, depois de cada
   * subida.
   */
  JdbcAuditTrail(JdbcClient jdbc, TenantTransactionGuard guard, MeterRegistry meters) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
    this.meters = Objects.requireNonNull(meters, "meters");
    Arrays.stream(AuditAction.values()).map(AuditAction::code).forEach(this::events);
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

  // Gravados com os nomes que o banco confere (audit_events_role_change_valid); explícitos, para
  // que renomear uma constante nunca mude o que a trilha diz.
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

  // Contado quando a transação é confirmada, e nunca antes: um rollback deixa o contador como
  // estava (AfterCommit; sem uma transação gerenciada nada é contado, e a guarda acima já exige
  // uma).
  private void countAfterCommit(String action, int events) {
    AfterCommit.run(() -> events(action).increment(events));
  }

  private Counter events(String action) {
    return Counter.builder(EVENTS_METER)
        .description("Audited events, by action, counted after the commit")
        .tag("action", action)
        .register(meters);
  }
}
