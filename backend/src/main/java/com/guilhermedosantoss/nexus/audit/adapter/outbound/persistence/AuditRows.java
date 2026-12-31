package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * As colunas que toda leitura da trilha pede e como uma linha delas vira um {@link AuditEntry}.
 * Fica em um só lugar para que as duas consultas ({@link JdbcAuditTrailQueries} e {@link
 * JdbcProjectTrailQueries}) mostrem o mesmo evento da mesma forma, e para que nenhuma peça uma
 * coluna a mais: o código de atendimento, por exemplo, a role da aplicação nem pode ler.
 */
final class AuditRows {

  /** Os eventos de uma organização; quem usa acrescenta as suas condições e a sua ordem. */
  static final String OF_ORGANIZATION =
      "select id, occurred_at, action, resource_type, resource_id, actor_kind, actor_identity_id,"
          + " previous_role, new_role from public.audit_events where tenant_id = :tenantId";

  private AuditRows() {}

  static AuditEntry entry(ResultSet row) throws SQLException {
    AuditActorKind kind = actorKind(row.getString("actor_kind"));
    return new AuditEntry(
        row.getObject("id", UUID.class),
        row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
        row.getString("action"),
        row.getString("resource_type"),
        row.getString("resource_id"),
        kind,
        // O identificador de um operador da plataforma não é lido aqui: não é uma identidade, e a
        // organização não o vê. A própria plataforma não tem nenhum.
        kind == AuditActorKind.IDENTITY
            ? Optional.of(new IdentityId(row.getObject("actor_identity_id", UUID.class)))
            : Optional.empty(),
        Optional.empty(),
        role(row.getString("previous_role")),
        role(row.getString("new_role")));
  }

  // Mapeado um a um: um tipo guardado que o código não conhece é um defeito, e nunca é lido em
  // silêncio como outro.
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
