package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.IntegrationTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetProjectForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetTaskForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectsForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListTasksForIntegrationUseCase;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;
import org.springframework.web.bind.annotation.RestController;

/**
 * The integration API's reads of projects and tasks ({@code API-07}); contract in {@link
 * IntegrationProjectAPI}. Validates and converts, delegates to the read use cases and translates
 * their answers into the browser API's bodies. The {@link IntegrationAccess} reaches it only after
 * the scope check of the security chain and the link check of the integration access resolver.
 */
@RestController
class IntegrationProjectController implements IntegrationProjectAPI {

  private final ListProjectsForIntegrationUseCase listProjects;
  private final GetProjectForIntegrationUseCase getProject;
  private final ListTasksForIntegrationUseCase listTasks;
  private final GetTaskForIntegrationUseCase getTask;

  IntegrationProjectController(
      ListProjectsForIntegrationUseCase listProjects,
      GetProjectForIntegrationUseCase getProject,
      ListTasksForIntegrationUseCase listTasks,
      GetTaskForIntegrationUseCase getTask) {
    this.listProjects = Objects.requireNonNull(listProjects, "listProjects");
    this.getProject = Objects.requireNonNull(getProject, "getProject");
    this.listTasks = Objects.requireNonNull(listTasks, "listTasks");
    this.getTask = Objects.requireNonNull(getTask, "getTask");
  }

  @Override
  public ProjectPageResponse list(IntegrationAccess access, int limit, String cursor) {
    TenantId tenantId = access.tenantId();
    Optional<ProjectCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(ProjectCursorCodec.decode(cursor, tenantId));
    return ProjectPageResponse.of(
        listProjects.execute(new IntegrationProjectsQuery(access, new PageRequest<>(after, limit))),
        tenantId);
  }

  @Override
  public ProjectResponse get(IntegrationAccess access, String projectId) {
    return ProjectResponse.of(
        getProject.execute(
            new IntegrationProjectQuery(access, TaskReadParameters.project(projectId))));
  }

  @Override
  public TaskPageResponse listTasks(
      IntegrationAccess access,
      String projectId,
      String status,
      String assigneeId,
      int limit,
      String cursor) {
    TenantId tenantId = access.tenantId();
    ProjectId project = TaskReadParameters.project(projectId);
    TaskFilter filter = TaskReadParameters.filter(status, assigneeId);
    Optional<TaskCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(TaskCursorCodec.decode(cursor, tenantId, project, filter));
    return TaskPageResponse.of(
        listTasks.execute(
            new IntegrationTasksQuery(access, project, filter, new PageRequest<>(after, limit))),
        tenantId,
        project,
        filter);
  }

  @Override
  public TaskResponse getTask(IntegrationAccess access, String projectId, String taskId) {
    return TaskResponse.of(
        getTask.execute(
            new IntegrationTaskQuery(
                access, TaskReadParameters.project(projectId), TaskReadParameters.task(taskId))));
  }
}
