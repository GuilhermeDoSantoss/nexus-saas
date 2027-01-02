package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Um evento da trilha como a consulta o mostra (AUD-03). Nada aqui é texto livre: a ação, o tipo de
 * recurso e o identificador do recurso são as formas fechadas que a trilha grava, e os papéis de
 * uma mudança de papel são dois valores fechados.
 *
 * @param actorKind que tipo de autor fez (ORG-04: um operador da plataforma não é uma identidade;
 *     PAY-04: a própria plataforma não tem ninguém por trás)
 * @param actor a identidade do autor; presente exatamente quando {@code actorKind} é {@code
 *     IDENTITY} (o identificador de um operador da plataforma não aparece para a organização)
 * @param actorCurrentName o nome de exibição do autor <b>agora</b>, se ele ainda é membro ativo e
 *     tem nome; vazio nos demais casos (decisão D5: é um caminho alternativo, não um erro). A
 *     trilha não guarda nome nenhum, então não há nome histórico a mostrar
 * @param previousRole o papel antes de uma mudança de papel; vazio em qualquer outro evento
 * @param newRole o papel depois de uma mudança de papel; vazio em qualquer outro evento
 */
public record AuditEntry(
    UUID id,
    Instant occurredAt,
    String action,
    String resourceType,
    String resourceId,
    AuditActorKind actorKind,
    Optional<IdentityId> actor,
    Optional<String> actorCurrentName,
    Optional<TenantRole> previousRole,
    Optional<TenantRole> newRole) {

  public AuditEntry {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(resourceType, "resourceType");
    Objects.requireNonNull(resourceId, "resourceId");
    Objects.requireNonNull(actorKind, "actorKind");
    Objects.requireNonNull(actor, "actor");
    if (actor.isPresent() != (actorKind == AuditActorKind.IDENTITY)) {
      throw new IllegalArgumentException("an identity author, and only one, has an identity");
    }
    Objects.requireNonNull(actorCurrentName, "actorCurrentName");
    Objects.requireNonNull(previousRole, "previousRole");
    Objects.requireNonNull(newRole, "newRole");
  }

  /** O mesmo evento com o nome atual do autor, depois que o lote de nomes é conhecido. */
  public AuditEntry withActorCurrentName(Optional<String> name) {
    return new AuditEntry(
        id,
        occurredAt,
        action,
        resourceType,
        resourceId,
        actorKind,
        actor,
        name,
        previousRole,
        newRole);
  }
}
