package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Uma página da trilha de auditoria da organização (AUD-03).
 *
 * @param access o acesso já resolvido de quem chama; nunca é montado com dados do cliente
 * @param filter a que se restringir
 * @param page a posição e o tamanho, que a borda já ligou a esta organização e a este filtro
 */
public record ListAuditEventsQuery(
    TenantAccess access, AuditFilter filter, PageRequest<AuditCursor> page) {

  public ListAuditEventsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(filter, "filter");
    Objects.requireNonNull(page, "page");
  }
}
