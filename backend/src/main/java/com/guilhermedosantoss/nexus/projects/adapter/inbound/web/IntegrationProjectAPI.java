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
 * Projetos e tarefas de uma organização, na API de integração ({@code API-07}; Blueprint: {@code
 * /api/v1} para parceiros, entre máquinas, com JWT e os mesmos casos de uso). Só leitura: não há
 * escrita nesta superfície, e as transações por trás dela são só de leitura no banco.
 *
 * <p><b>Quem chega até ela.</b> Um bearer token do fluxo Client Credentials do provedor de
 * identidade, validado pelo resource server (assinatura, vencimento, emissor, audiência). Cada rota
 * exige exatamente um scope, de um catálogo fechado ({@code IntegrationRouteCatalog}): {@code
 * projects:read} nas duas rotas de projeto, {@code tasks:read} nas duas de tarefa; qualquer outra
 * rota ou método sob {@code /api/v1} é negado ({@code 403 auth.access_denied}, {@code
 * insufficient_scope}). A organização da rota tem de ser a que o service principal está vinculado,
 * conferida no PostgreSQL em toda requisição: sem vínculo, com um vínculo revogado ou com outra
 * organização, a resposta é {@code 404 tenant.not_found}; com uma organização suspensa, {@code 403
 * tenant.suspended}. Nenhuma claim do token nomeia a organização.
 *
 * <p><b>O que lê.</b> A organização inteira, como OWNER e ADMIN: uma integração age pela
 * organização e não participa de projetos. Os corpos, cursores, filtros e limites são os da API do
 * navegador: do mais recente ao mais antigo, com desempate pelo identificador, {@code limit} de 1 a
 * 100 (50 por padrão), e um cursor que não foi emitido para esta organização (ou projeto e filtro)
 * responde {@code 400}. Não há {@code ETag}: aqui não há o que mudar.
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
