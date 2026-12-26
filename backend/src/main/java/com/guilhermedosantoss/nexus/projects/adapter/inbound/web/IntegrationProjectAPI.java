package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Projects and tasks of an organization, integration API ({@code API-07}, Blueprint: partner M2M
 * {@code /api/v1} with JWT, same use cases). Read only: there is no write on this surface, and the
 * transactions behind it are read-only in the database.
 *
 * <p><b>Who reaches it.</b> A bearer token from the identity provider's Client Credentials flow,
 * validated by the resource server (signature, expiry, issuer, audience). Each route requires
 * exactly one scope, from a closed catalog ({@code IntegrationRouteCatalog}): {@code projects:read}
 * for the two project routes, {@code tasks:read} for the two task routes; any other route or method
 * under {@code /api/v1} is denied ({@code 403 auth.access_denied}, {@code insufficient_scope}). The
 * organization of the route must be the one the service principal is linked to, checked at every
 * request against PostgreSQL: no link, a revoked link or another organization answer {@code 404
 * tenant.not_found}; a suspended organization {@code 403 tenant.suspended}. No claim of the token
 * names the organization.
 *
 * <p><b>What it reads.</b> The whole organization, as OWNER and ADMIN do: an integration acts for
 * the organization and has no assignments. The bodies, cursors, filters and limits are those of the
 * browser API: newest first, ties by identifier, {@code limit} 1 to 100 (default 50), a cursor not
 * issued for this organization (or project and filter) answers {@code 400}. No {@code ETag}: there
 * is nothing to change here.
 */
public interface IntegrationProjectAPI {

  String PROJECTS_PATH = "/api/v1/organizations/{tenantId}/projects";

  String PROJECT_PATH = PROJECTS_PATH + "/{projectId}";

  String TASKS_PATH = PROJECT_PATH + "/tasks";

  String TASK_PATH = TASKS_PATH + "/{taskId}";

  @Tag(name = "Integração")
  @Operation(
      operationId = "integrationListProjects",
      summary = "Listar projetos (integração)",
      description =
          "Todos os projetos da organização vinculada ao client, ativos e arquivados, mais recentes"
              + " primeiro. Exige o scope `projects:read`.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de projetos",
      content =
          @Content(
              schema = @Schema(implementation = ProjectPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "name": "Lançamento do site", "description": "Nova versão do site institucional", "status": "ACTIVE", "createdAt": "2026-12-22T11:30:00Z", "updatedAt": "2026-12-24T16:02:11Z"}], "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "project.invalid_cursor")
  @GetMapping(path = PROJECTS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectPageResponse list(
      IntegrationAccess access,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Integração")
  @Operation(
      operationId = "integrationGetProject",
      summary = "Ler projeto (integração)",
      description =
          "Um projeto inexistente ou de outra organização responde o mesmo `404"
              + " project.not_found`. Exige o scope `projects:read`.")
  @ApiResponse(
      responseCode = "200",
      description = "O projeto",
      content =
          @Content(
              schema = @Schema(implementation = ProjectResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "name": "Lançamento do site", "description": "Nova versão do site institucional", "status": "ACTIVE", "createdAt": "2026-12-22T11:30:00Z", "updatedAt": "2026-12-24T16:02:11Z"}
                          """)))
  @ProblemResponse(status = 404, codes = "project.not_found")
  @GetMapping(path = PROJECT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectResponse get(IntegrationAccess access, @PathVariable("projectId") String projectId);

  @Tag(name = "Integração")
  @Operation(
      operationId = "integrationListTasks",
      summary = "Listar tarefas (integração)",
      description =
          "Tarefas do projeto, mais recentes primeiro, com os filtros opcionais por estado e"
              + " responsável. Exige o scope `tasks:read`.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de tarefas",
      content =
          @Content(
              schema = @Schema(implementation = TaskPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "9c1d2e3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f", "projectId": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "title": "Revisar textos da home", "description": null, "status": "TODO", "assigneeId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "dueDate": "2027-01-15", "createdBy": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "createdAt": "2026-12-26T10:00:00Z", "updatedAt": "2026-12-26T10:00:00Z"}], "nextCursor": null}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"task.invalid_filter", "task.invalid_cursor"})
  @ProblemResponse(status = 404, codes = "project.not_found")
  @GetMapping(path = TASKS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  TaskPageResponse listTasks(
      IntegrationAccess access,
      @PathVariable("projectId") String projectId,
      @Parameter(description = "Estado exato: TODO, IN_PROGRESS, BLOCKED, DONE ou CANCELED.")
          @RequestParam(name = "status", required = false)
          String status,
      @Parameter(description = "Identificador canônico do responsável.")
          @RequestParam(name = "assigneeId", required = false)
          String assigneeId,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Integração")
  @Operation(
      operationId = "integrationGetTask",
      summary = "Ler tarefa (integração)",
      description = "A tarefa do projeto. Exige o scope `tasks:read`.")
  @ApiResponse(
      responseCode = "200",
      description = "A tarefa",
      content =
          @Content(
              schema = @Schema(implementation = TaskResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "9c1d2e3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f", "projectId": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "title": "Revisar textos da home", "description": null, "status": "TODO", "assigneeId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "dueDate": "2027-01-15", "createdBy": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "createdAt": "2026-12-26T10:00:00Z", "updatedAt": "2026-12-26T10:00:00Z"}
                          """)))
  @ProblemResponse(
      status = 404,
      codes = {"project.not_found", "task.not_found"})
  @GetMapping(path = TASK_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  TaskResponse getTask(
      IntegrationAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("taskId") String taskId);
}
