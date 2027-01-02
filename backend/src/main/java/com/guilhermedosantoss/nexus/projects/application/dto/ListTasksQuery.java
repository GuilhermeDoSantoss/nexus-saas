package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Uma página das tarefas de um projeto (TSK-02).
 *
 * @param access o acesso já resolvido de quem chama
 * @param projectId o projeto que a rota nomeia
 * @param filter os filtros opcionais de situação e responsável
 * @param page a posição depois da qual continuar
 */
public record ListTasksQuery(
    TenantAccess access, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> page) {

  public ListTasksQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(filter, "filter");
    Objects.requireNonNull(page, "page");
  }
}
