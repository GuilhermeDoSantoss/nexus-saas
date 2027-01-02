package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * O que uma capacidade pede para registrar: uma ação do catálogo fechado e o recurso de que ela
 * trata, no contexto de tenant da operação. O autor é a identidade desse contexto ou, com {@link
 * #bySystem}, ninguém: nunca é um argumento à parte, então quem chama não pode atribuir uma ação a
 * outra pessoa.
 *
 * <p>Conferido na construção (AUD-04): a ação vem de {@link AuditAction}, o tipo de recurso é o da
 * própria ação, o identificador tem a forma que ela define (um UUID ou um par deles, nunca texto
 * livre), e só uma mudança de papel leva papéis, sempre os dois. Não é possível construir um
 * registro que pusesse qualquer outra coisa na trilha.
 *
 * @param context a organização e a identidade da operação auditada
 * @param action o item do catálogo, por exemplo {@link AuditAction#ORGANIZATION_PROVISIONED}
 * @param resourceId o identificador do recurso, no {@link AuditAction.IdentifierFormat} da ação
 * @param previousRole numa mudança de papel, o que o membro tinha; nos demais casos, {@code null}
 * @param newRole numa mudança de papel, o que o membro recebeu; nos demais casos, {@code null}
 * @param bySystem se foi a plataforma que fez sozinha, e não a identidade do contexto, que então só
 *     diz em qual organização
 */
public record AuditRecord(
    TenantContext context,
    AuditAction action,
    String resourceId,
    TenantRole previousRole,
    TenantRole newRole,
    boolean bySystem) {

  public AuditRecord {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(action, "action");
    action.requireIdentifier(resourceId);
    // Uma mudança de papel leva os dois papéis; qualquer outra ação não leva nenhum. Meio par é
    // recusado.
    boolean bothRoles = previousRole != null && newRole != null;
    boolean noRoles = previousRole == null && newRole == null;
    if (action.carriesRoles() ? !bothRoles : !noRoles) {
      throw new IllegalArgumentException(
          action.code() + (action.carriesRoles() ? " needs both roles" : " carries no roles"));
    }
  }

  /** O registro de uma ação que não é mudança de papel. */
  public AuditRecord(TenantContext context, AuditAction action, String resourceId) {
    this(context, action, resourceId, null, null, false);
  }

  /**
   * O registro de algo que pessoa nenhuma fez: a plataforma soube, ou decidiu, sozinha (por
   * exemplo, que o provedor recebeu o dinheiro de um pagamento).
   */
  public static AuditRecord bySystem(TenantContext context, AuditAction action, String resourceId) {
    return new AuditRecord(context, action, resourceId, null, null, true);
  }

  /**
   * Uma mudança de papel do membro {@code resourceId}: o evento diz qual papel ele tinha e qual
   * recebeu.
   */
  public static AuditRecord roleChange(
      TenantContext context,
      AuditAction action,
      String resourceId,
      TenantRole previousRole,
      TenantRole newRole) {
    return new AuditRecord(
        context,
        action,
        resourceId,
        Objects.requireNonNull(previousRole, "previousRole"),
        Objects.requireNonNull(newRole, "newRole"),
        false);
  }

  /** O tipo do recurso, sempre o da própria ação. */
  public String resourceType() {
    return action.resourceType();
  }
}
