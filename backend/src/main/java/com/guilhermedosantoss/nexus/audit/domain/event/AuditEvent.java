package com.guilhermedosantoss.nexus.audit.domain.event;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Um evento da trilha de auditoria, antes de ser gravado.
 *
 * <p>As invariantes são as mesmas que o banco confere: a ação são palavras minúsculas separadas por
 * pontos ({@code organization.provisioned}), o tipo de recurso é uma palavra minúscula, e o
 * identificador do recurso é um UUID canônico ou um par deles ({@link AuditShapes}). Conferir aqui
 * primeiro dá a quem chama um erro de programação claro, em vez de uma violação de constraint no
 * meio da transação; o banco confere de novo porque é a última barreira. O instante do evento não
 * está aqui: quem o carimba é o banco, então quem chama não pode antedatar um.
 *
 * <p>Uma mudança de papel leva o papel anterior e o novo do membro ({@code ACC-02}), os dois ou
 * nenhum, e nunca o mesmo papel duas vezes: são dois valores fechados, não metadados livres, então
 * nenhum dado pessoal pode entrar por eles. Todo outro evento deixa os dois vazios.
 *
 * @param tenantId a organização a que o evento pertence
 * @param id o identificador do evento
 * @param actor a identidade que fez a ação; vazia quando a plataforma a fez sozinha
 * @param action o que aconteceu
 * @param resourceType o tipo de recurso sobre o qual se agiu
 * @param resourceId qual recurso
 * @param previousRole o papel que o membro tinha, numa mudança de papel; nos demais casos, {@code
 *     null}
 * @param newRole o papel que o membro recebeu, numa mudança de papel; nos demais casos, {@code
 *     null}
 */
public record AuditEvent(
    TenantId tenantId,
    UUID id,
    Optional<IdentityId> actor,
    String action,
    String resourceType,
    String resourceId,
    TenantRole previousRole,
    TenantRole newRole) {

  public AuditEvent {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(actor, "actor");
    require(action, AuditShapes.isAction(action), "action");
    require(resourceType, AuditShapes.isResourceType(resourceType), "resourceType");
    require(resourceId, AuditShapes.isResourceId(resourceId), "resourceId");
    if ((previousRole == null) != (newRole == null)) {
      throw new IllegalArgumentException("A role change needs both the previous and the new role");
    }
    if (previousRole != null && previousRole == newRole) {
      throw new IllegalArgumentException("A role change must change the role");
    }
  }

  /** Um evento de uma pessoa que não é mudança de papel. */
  public AuditEvent(
      TenantId tenantId,
      UUID id,
      IdentityId actor,
      String action,
      String resourceType,
      String resourceId) {
    this(tenantId, id, Optional.of(actor), action, resourceType, resourceId, null, null);
  }

  // As formas são as de AuditShapes, comuns aos filtros da consulta e repetidas nas constraints.
  private static void require(String value, boolean wellShaped, String name) {
    Objects.requireNonNull(value, name);
    if (!wellShaped) {
      throw new IllegalArgumentException("Invalid audit " + name + ": " + value);
    }
  }
}
