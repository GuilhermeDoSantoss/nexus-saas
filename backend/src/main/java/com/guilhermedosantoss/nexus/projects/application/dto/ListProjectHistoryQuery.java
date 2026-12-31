package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Uma página do histórico de um projeto, do evento mais antigo ao mais novo (PRJ-06).
 *
 * @param access o acesso resolvido de quem lê
 * @param projectId o projeto que a rota nomeia
 * @param page a posição depois da qual continuar: a do último evento mostrado
 */
public record ListProjectHistoryQuery(
    TenantAccess access, ProjectId projectId, PageRequest<AuditCursor> page) {

  public ListProjectHistoryQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(page, "page");
  }
}
