package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.UUID;

/**
 * O pedido de uma página do que a trilha guarda sobre um projeto (PRJ-06).
 *
 * <p>O projeto chega como {@code UUID} e não com o tipo do módulo {@code projects}: a trilha só
 * conhece identificadores de recurso, e depender do outro módulo criaria um ciclo, porque ele já
 * depende deste para registrar os seus eventos.
 *
 * @param tenantId a organização da transação em curso
 * @param projectId o projeto, que quem chama já conferiu existir e poder ser lido
 * @param page a posição depois da qual continuar e quantos eventos trazer
 */
public record ProjectTrailQuery(TenantId tenantId, UUID projectId, PageRequest<AuditCursor> page) {

  public ProjectTrailQuery {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(page, "page");
  }
}
