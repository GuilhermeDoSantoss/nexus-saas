package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Um evento da trilha como a API do navegador o mostra (AUD-03). {@code actor.kind} diz quem fez:
 * {@code IDENTITY} para uma pessoa da plataforma; {@code PLATFORM_OPERATOR} para a equipe de
 * operação (uma suspensão ou uma reativação, ORG-04), cujo identificador não é mostrado; {@code
 * SYSTEM} para o que a plataforma fez sozinha (o plano ativado por um pagamento, PAY-04). Para uma
 * identidade, {@code actor.currentDisplayName} é o nome do autor agora, ou {@code null} quando ele
 * não é mais membro ativo ou não tem nome (decisão D5): o identificador está ali para isso, e não
 * existe nome histórico. {@code previousRole} e {@code newRole} só vêm preenchidos em mudanças de
 * papel. Nunca há e-mail, token, identificador de correlação nem texto livre.
 */
public record AuditEventResponse(
    String id,
    String occurredAt,
    String action,
    String resourceType,
    String resourceId,
    Actor actor,
    String previousRole,
    String newRole) {

  /**
   * Quem fez: o tipo de autor; para uma identidade, o identificador e o nome atual, quando há; para
   * um operador da plataforma ou para a própria plataforma, nenhum dos dois ({@code null}).
   */
  public record Actor(String kind, String identityId, String currentDisplayName) {}

  static AuditEventResponse of(AuditEntry entry) {
    return new AuditEventResponse(
        entry.id().toString(),
        entry.occurredAt().toString(),
        entry.action(),
        entry.resourceType(),
        entry.resourceId(),
        new Actor(
            entry.actorKind().name(),
            entry.actor().map(Object::toString).orElse(null),
            entry.actorCurrentName().orElse(null)),
        entry.previousRole().map(TenantRole::name).orElse(null),
        entry.newRole().map(TenantRole::name).orElse(null));
  }
}
