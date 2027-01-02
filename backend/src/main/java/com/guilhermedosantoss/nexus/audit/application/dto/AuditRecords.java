package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.List;
import java.util.Objects;

/**
 * Uma ação sobre vários recursos do mesmo tipo numa operação só, por exemplo todos os convites
 * revogados quando quem os emitiu perde a autoridade para concedê-los ({@code GOV-33}). Cada
 * recurso vira um evento próprio, com o mesmo autor, a mesma ação, o mesmo instante da transação e
 * o mesmo identificador de correlação; o lote só muda como eles são gravados.
 *
 * <p>Como em {@link AuditRecord}, o autor é a identidade do contexto, nunca um argumento, a ação
 * vem do catálogo, e a forma de todo identificador é conferida na construção (AUD-04). Uma mudança
 * de papel nunca vai em lote: ela precisa dos próprios papéis.
 *
 * @param context a organização e a identidade da operação auditada
 * @param action o item do catálogo, por exemplo {@link
 *     AuditAction#INVITATION_REVOKED_ON_AUTHORITY_LOSS}
 * @param resourceIds os identificadores, na ordem em que os eventos são gravados; pode estar vazia
 */
public record AuditRecords(TenantContext context, AuditAction action, List<String> resourceIds) {

  public AuditRecords {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(action, "action");
    if (action.carriesRoles()) {
      throw new IllegalArgumentException(action.code() + " needs roles and cannot be batched");
    }
    resourceIds = List.copyOf(Objects.requireNonNull(resourceIds, "resourceIds"));
    resourceIds.forEach(action::requireIdentifier);
  }

  /** O tipo de todos os recursos, sempre o da própria ação. */
  public String resourceType() {
    return action.resourceType();
  }
}
