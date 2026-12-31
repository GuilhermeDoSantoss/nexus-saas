package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectHistoryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectMembersQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.ArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.AssignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectHistoryUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectMembersUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ListProjectsUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.ProjectMemberNotFoundException;
import com.guilhermedosantoss.nexus.projects.application.usecase.ProjectNotFoundException;
import com.guilhermedosantoss.nexus.projects.application.usecase.UnassignProjectMemberUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.VersionPrecondition;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller fino de {@link ProjectAPI}: converte, delega, traduz. Autorização, escopo, quota,
 * precondições e auditoria são dos casos de uso; nada aqui olha o papel.
 *
 * <p>O {@code ETag} é só a versão do projeto, sem variante: a representação é a mesma para todo
 * membro que pode lê-lo ({@link ProjectResponse}). Um identificador de projeto que não é um UUID
 * versão 4 canônico não nomeia projeto nenhum e responde como um que não existe.
 */
@RestController
class ProjectController implements ProjectAPI {

  private final CreateProjectUseCase create;
  private final ListProjectsUseCase list;
  private final GetProjectUseCase get;
  private final UpdateProjectUseCase update;
  private final ArchiveProjectUseCase archive;
  private final ListProjectMembersUseCase listMembers;
  private final AssignProjectMemberUseCase assignMember;
  private final UnassignProjectMemberUseCase unassignMember;
  private final ListProjectHistoryUseCase listHistory;

  ProjectController(
      CreateProjectUseCase create,
      ListProjectsUseCase list,
      GetProjectUseCase get,
      UpdateProjectUseCase update,
      ArchiveProjectUseCase archive,
      ListProjectMembersUseCase listMembers,
      AssignProjectMemberUseCase assignMember,
      UnassignProjectMemberUseCase unassignMember,
      ListProjectHistoryUseCase listHistory) {
    this.create = Objects.requireNonNull(create, "create");
    this.list = Objects.requireNonNull(list, "list");
    this.get = Objects.requireNonNull(get, "get");
    this.update = Objects.requireNonNull(update, "update");
    this.archive = Objects.requireNonNull(archive, "archive");
    this.listMembers = Objects.requireNonNull(listMembers, "listMembers");
    this.assignMember = Objects.requireNonNull(assignMember, "assignMember");
    this.unassignMember = Objects.requireNonNull(unassignMember, "unassignMember");
    this.listHistory = Objects.requireNonNull(listHistory, "listHistory");
  }

  @Override
  public ResponseEntity<ProjectResponse> create(TenantAccess access, CreateProjectRequest request) {
    CreatedProject created =
        create.execute(new CreateProjectCommand(access, request.name(), request.description()));
    URI location =
        URI.create(
            PROJECT_PATH
                .replace("{tenantId}", access.context().tenantId().toString())
                .replace("{projectId}", created.id().toString()));
    return ResponseEntity.created(location)
        .eTag(VersionPrecondition.entityTag(created.version()))
        .body(ProjectResponse.of(created));
  }

  @Override
  public ProjectPageResponse list(TenantAccess access, int limit, String cursor) {
    TenantId tenantId = access.context().tenantId();
    Optional<ProjectCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(ProjectCursorCodec.decode(cursor, tenantId));
    return ProjectPageResponse.of(
        list.execute(new ListProjectsQuery(access, new PageRequest<>(after, limit))), tenantId);
  }

  @Override
  public ResponseEntity<ProjectResponse> get(TenantAccess access, String projectId) {
    return withVersion(get.execute(new GetProjectQuery(access, project(projectId))));
  }

  @Override
  public ResponseEntity<ProjectResponse> update(
      TenantAccess access, String projectId, String ifMatch, UpdateProjectRequest request) {
    return withVersion(
        update.execute(
            new UpdateProjectCommand(
                access,
                project(projectId),
                request.nameChange(),
                request.descriptionChange(),
                VersionPrecondition.condition(ifMatch))));
  }

  @Override
  public void archive(TenantAccess access, String projectId, String ifMatch) {
    archive.execute(
        new ArchiveProjectCommand(
            access, project(projectId), VersionPrecondition.condition(ifMatch)));
  }

  @Override
  public ProjectMemberPageResponse listMembers(
      TenantAccess access, String projectId, int limit, String cursor) {
    TenantId tenantId = access.context().tenantId();
    ProjectId project = project(projectId);
    Optional<IdentityId> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(ProjectMemberCursorCodec.decode(cursor, tenantId, project));
    return ProjectMemberPageResponse.of(
        listMembers.execute(
            new ListProjectMembersQuery(access, project, new PageRequest<>(after, limit))),
        tenantId,
        project);
  }

  @Override
  public void assignMember(TenantAccess access, String projectId, String identityId) {
    assignMember.execute(memberCommand(access, projectId, identityId));
  }

  @Override
  public void unassignMember(TenantAccess access, String projectId, String identityId) {
    unassignMember.execute(memberCommand(access, projectId, identityId));
  }

  @Override
  public ProjectHistoryPageResponse listHistory(
      TenantAccess access, String projectId, int limit, String cursor) {
    TenantId tenantId = access.context().tenantId();
    ProjectId project = project(projectId);
    Optional<AuditCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(ProjectHistoryCursorCodec.decode(cursor, tenantId, project));
    return ProjectHistoryPageResponse.of(
        listHistory.execute(
            new ListProjectHistoryQuery(access, project, new PageRequest<>(after, limit))),
        tenantId,
        project);
  }

  // Uma identidade da rota que não é um UUID v4 canônico não nomeia membro da organização.
  private static ProjectMemberCommand memberCommand(
      TenantAccess access, String projectId, String identityId) {
    return new ProjectMemberCommand(
        access,
        project(projectId),
        ProjectMemberCursorCodec.ProjectMemberPaths.identity(identityId)
            .orElseThrow(ProjectMemberNotFoundException::new));
  }

  private static ProjectId project(String projectId) {
    return ProjectId.parse(projectId).orElseThrow(ProjectNotFoundException::new);
  }

  private static ResponseEntity<ProjectResponse> withVersion(ProjectDetails project) {
    return ResponseEntity.ok()
        .eTag(VersionPrecondition.entityTag(project.version()))
        .body(ProjectResponse.of(project));
  }
}
