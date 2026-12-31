package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.port.ProjectTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ProjectTrailQueries} em uma instrução sobre {@code audit_events}, como a role da aplicação
 * e sob Row-Level Security. Só fragmentos fixos e parâmetros: nenhum valor entra no texto.
 *
 * <p>O histórico tem dois lados, porque a trilha guarda dois tipos de recurso, e os dois usam
 * {@code audit_events_tenant_resource_idx (tenant_id, resource_type, resource_id, occurred_at,
 * id)}:
 *
 * <ul>
 *   <li><b>O projeto.</b> O recurso é o próprio projeto, então o índice já entrega na ordem e a
 *       leitura para no limite da página.
 *   <li><b>As participações.</b> O recurso é o par {@code <projeto>:<identidade>}. O índice
 *       encontra as do projeto pela faixa do par, mas as entrega por pessoa, e não por data: são
 *       lidas todas e ordenadas aqui.
 * </ul>
 *
 * <p><b>O lado das participações não tem limite próprio, de propósito.</b> Com ordem e limite ali,
 * o planejador pode supor que achará logo as participações e percorrer por data a trilha da
 * organização inteira: medido em 235 mil eventos, descartou 210 mil para devolver 51. Sem eles,
 * este lado custa sempre as participações do próprio projeto (5.000 delas: 4 ms), qualquer que seja
 * o tamanho da trilha. Um índice por expressão sobre o projeto não resolveria: sob Row-Level
 * Security, o PostgreSQL só leva ao índice funções {@code leakproof}, e a que extrairia o projeto
 * do par não é.
 */
@Component
final class JdbcProjectTrailQueries implements ProjectTrailQueries {

  private static final String LATER = " and (occurred_at, id) > (:afterAt, :afterId)";
  private static final String OLDEST_FIRST = " order by occurred_at, id limit :rows";

  private static final String OF_PROJECT =
      AuditRows.OF_ORGANIZATION + " and resource_type = :project and resource_id = :projectId";

  // A faixa vai do menor ao maior identificador possível e serve ao índice. starts_with repete a
  // condição sem depender da ordenação de texto do banco: nada de outro projeto passa por ela.
  private static final String OF_MEMBERS =
      AuditRows.OF_ORGANIZATION
          + " and resource_type = :member and resource_id between :firstMember and :lastMember"
          + " and starts_with(resource_id, :memberPrefix)";
  private static final String FIRST_IDENTITY = "00000000-0000-0000-0000-000000000000";
  private static final String LAST_IDENTITY = "ffffffff-ffff-ffff-ffff-ffffffffffff";

  private static final String FIRST_PAGE = history("");
  private static final String NEXT_PAGE = history(LATER);

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectTrailQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  private static String history(String position) {
    return "select * from (("
        + OF_PROJECT
        + position
        + OLDEST_FIRST
        + ") union all ("
        + OF_MEMBERS
        + position
        + ")) history"
        + OLDEST_FIRST;
  }

  @Override
  public List<AuditEntry> page(TenantId tenantId, UUID projectId, PageRequest<AuditCursor> page) {
    guard.requireActive(tenantId);
    String memberPrefix = projectId + ":";
    JdbcClient.StatementSpec statement =
        jdbc.sql(page.after().isPresent() ? NEXT_PAGE : FIRST_PAGE)
            .param("tenantId", tenantId.value())
            .param("project", AuditAction.PROJECT_CREATED.resourceType())
            .param("projectId", projectId.toString())
            .param("member", AuditAction.PROJECT_MEMBER_ASSIGNED.resourceType())
            .param("firstMember", memberPrefix + FIRST_IDENTITY)
            .param("lastMember", memberPrefix + LAST_IDENTITY)
            .param("memberPrefix", memberPrefix)
            .param("rows", page.rowsToRead());
    page.after()
        .ifPresent(cursor ->
            statement
                .param("afterAt", Timestamp.from(cursor.occurredAt()))
                .param("afterId", cursor.id()));
    return statement.query((row, number) -> AuditRows.entry(row)).list();
  }
}
