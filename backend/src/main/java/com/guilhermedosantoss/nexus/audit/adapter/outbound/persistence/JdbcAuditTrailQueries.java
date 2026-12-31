package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link AuditTrailQueries} em um só comando sobre {@code audit_events}, com a role de runtime, o
 * seu grant por coluna (decisão D4) e sob Row-Level Security.
 *
 * <p>O comando é montado só de fragmentos fixos: cada filtro acrescenta uma condição constante com
 * um parâmetro vinculado, nunca um valor escrito no texto. A ordem {@code occurred_at desc, id
 * desc} com o keyset {@code (occurred_at, id) < (:afterAt, :afterId)} é servida pelo índice {@code
 * audit_events_tenant_occurred_idx (tenant_id, occurred_at, id)} lido de trás para a frente, então
 * uma página custa as linhas que devolve, e não o tamanho da trilha; os filtros fazem parte da
 * mesma varredura.
 */
@Component
final class JdbcAuditTrailQueries implements AuditTrailQueries {

  private static final String PAGE =
      AuditRows.OF_ORGANIZATION
          // No comando e não sobre o resultado dele, para uma página nunca vir curta por causa
          // deles.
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
    return statement.query((row, number) -> AuditRows.entry(row)).list();
  }
}
