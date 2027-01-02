package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries.VisibleProject;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Quem pode ler as tarefas de um projeto (TSK-02): quem lê o projeto (FR-TSK-02, matriz 3.4, {@code
 * TASK_READ}): OWNER e ADMIN em todo projeto; MANAGER, MEMBER e VIEWER nos projetos de que
 * participam. Um projeto que quem chama não pode ler responde {@code 404 project.not_found}, como a
 * leitura do próprio projeto, então uma rota de tarefas não confirma nada sobre um projeto
 * escondido. Tem de rodar dentro da transação de leitura que depois lê as tarefas.
 */
final class TaskReading {

  private final PermissionGuard guard;
  private final ProjectQueries projects;

  TaskReading(PermissionGuard guard, ProjectQueries projects) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.projects = Objects.requireNonNull(projects, "projects");
  }

  void requireReadable(TenantAccess access, ProjectId projectId) {
    VisibleProject found =
        projects
            .find(access.context().tenantId(), projectId, access.context().identityId())
            .orElseThrow(ProjectNotFoundException::new);
    if (!guard
        .decide(access, Permission.TASK_READ, ResourceFacts.task(found.readerAssigned(), false))
        .allowed()) {
      throw new ProjectNotFoundException();
    }
  }
}
