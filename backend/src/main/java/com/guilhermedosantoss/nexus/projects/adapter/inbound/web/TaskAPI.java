package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Tarefas de um projeto, na API do navegador ({@code TSK-02}). Exige sessão; a organização vem da
 * rota, pelo resolvedor de acesso. Respostas comuns: {@code 401} sem sessão; {@code 403
 * tenant.suspended}; {@code 404 tenant.not_found} sem uma membership ativa.
 *
 * <p><b>Criar</b>: {@code POST .../projects/{projectId}/tasks} com {@code {"title", "description",
 * "assigneeId", "dueDate"}} e o token de CSRF. OWNER, ADMIN e um MANAGER que participa do projeto
 * (FR-TSK-01). {@code 201} com {@code Location}, {@code ETag "0"} e a tarefa, que nasce {@code
 * TODO}; {@code 403} para MEMBER e VIEWER; {@code 404 project.not_found} para um projeto que quem
 * chama não lê; {@code 409 project.archived}; {@code 400 task.invalid_title}, {@code
 * task.invalid_description} ou {@code task.invalid_due_date}; {@code 422
 * task.assignee_not_participant} quando o responsável não é um participante ativo do projeto, ou
 * {@code task.assignee_not_eligible} quando é um VIEWER (TSK-03).
 *
 * <p><b>Listar</b>: {@code GET
 * .../projects/{projectId}/tasks?status=&assigneeId=&limit=50&cursor=}, da mais recente à mais
 * antiga, com desempate pelo identificador, para quem lê o projeto. {@code limit} de 1 a 100 (50
 * por padrão); um filtro que não é uma situação ou um identificador canônico, {@code 400
 * task.invalid_filter}; um cursor que esta API não emitiu para este projeto e estes filtros, {@code
 * 400 task.invalid_cursor}. Projetos arquivados listam as tarefas deles.
 *
 * <p><b>Ler</b>: {@code GET .../projects/{projectId}/tasks/{taskId}}: a tarefa, com a versão dela
 * no {@code ETag}; {@code 404 task.not_found} para uma tarefa de outro projeto ou que não existe.
 *
 * <p><b>Mudar</b> (TSK-03): {@code PATCH .../tasks/{taskId}} com {@code If-Match}, o token de CSRF
 * e qualquer um entre {@code title}, {@code description}, {@code status}, {@code assigneeId} e
 * {@code dueDate} ({@link UpdateTaskRequest}). Cada parte precisa da permissão dela: detalhes,
 * {@code TASK_UPDATE}; responsável, {@code TASK_ASSIGN}; situação, {@code TASK_UPDATE_PROGRESS}; um
 * MEMBER responsável só muda a situação da própria tarefa. {@code 200} com a tarefa e o novo {@code
 * ETag}, ou a tarefa como estava quando nada muda; {@code 403} para uma parte que quem chama não
 * pode mudar; {@code 404 project.not_found} ou {@code task.not_found}; {@code 409 project.archived}
 * ou {@code task.invalid_transition}; {@code 422 task.assignee_not_participant} ou {@code
 * task.assignee_not_eligible} (um VIEWER, também ao reabrir uma tarefa concluída que é dele);
 * {@code 400 task.invalid_status}, {@code task.invalid_title}, {@code task.invalid_due_date};
 * {@code 412 task.version_mismatch}; {@code 428 request.precondition_required}.
 *
 * <p>A API de integração ({@code /api/v1}) lê tarefas com os mesmos corpos, filtros e cursores e
 * não grava nenhuma: {@link IntegrationProjectAPI} ({@code API-07}).
 */
public interface TaskAPI {

  String TASKS_PATH = ProjectAPI.PROJECT_PATH + "/tasks";

  String TASK_PATH = TASKS_PATH + "/{taskId}";

  @Tag(name = "Tarefas")
  @Operation(
      operationId = "createTask",
      summary = "Criar tarefa",
      description =
          "OWNER, ADMIN e MANAGER participante. A tarefa nasce `TODO`, com prazo opcional; o"
              + " responsável precisa participar do projeto e nunca é VIEWER.")
  @ApiResponse(
      responseCode = "201",
      description = "Tarefa criada",
      headers = {
        @Header(
            name = "Location",
            description = "URL do recurso criado",
            schema = @Schema(type = "string")),
        @Header(
            name = "ETag",
            description = "Versão atual, para o próximo `If-Match`",
            schema = @Schema(type = "string"))
      },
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
      status = 400,
      codes = {"task.invalid_title", "task.invalid_description", "task.invalid_due_date"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "project.not_found")
  @ProblemResponse(status = 409, codes = "project.archived")
  @ProblemResponse(
      status = 422,
      codes = {"task.assignee_not_participant", "task.assignee_not_eligible"})
  @PostMapping(
      path = TASKS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<TaskResponse> create(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Valid @RequestBody CreateTaskRequest request);

  @Tag(name = "Tarefas")
  @Operation(
      operationId = "listTasks",
      summary = "Listar tarefas",
      description =
          "Tarefas do projeto, mais recentes primeiro, para quem lê o projeto. Filtros opcionais"
              + " por estado e responsável.")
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
  TaskPageResponse list(
      TenantAccess access,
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

  @Tag(name = "Tarefas")
  @Operation(
      operationId = "getTask",
      summary = "Ler tarefa",
      description = "A tarefa e sua `ETag`.")
  @ApiResponse(
      responseCode = "200",
      description = "A tarefa",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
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
  ResponseEntity<TaskResponse> get(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("taskId") String taskId);

  @Tag(name = "Tarefas")
  @Operation(
      operationId = "updateTask",
      summary = "Alterar tarefa",
      description =
          "Qualquer combinação de título, descrição, prazo, estado e responsável, com `If-Match`."
              + " Cada parte exige sua permissão; o MEMBER responsável só move o estado da própria"
              + " tarefa. Estados: TODO, IN_PROGRESS, BLOCKED, DONE, CANCELED; DONE reabre para"
              + " IN_PROGRESS e CANCELED é terminal. Projeto arquivado é só leitura.")
  @ApiResponse(
      responseCode = "200",
      description = "Tarefa como gravada",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = TaskResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "9c1d2e3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f", "projectId": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "title": "Revisar textos da home", "description": null, "status": "IN_PROGRESS", "assigneeId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "dueDate": "2027-01-15", "createdBy": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "createdAt": "2026-12-26T10:00:00Z", "updatedAt": "2026-12-26T10:00:00Z"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {
        "task.invalid_title",
        "task.invalid_description",
        "task.invalid_status",
        "task.invalid_due_date",
        "request.invalid_precondition"
      })
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(
      status = 404,
      codes = {"project.not_found", "task.not_found"})
  @ProblemResponse(
      status = 409,
      codes = {"project.archived", "task.invalid_transition"})
  @ProblemResponse(status = 412, codes = "task.version_mismatch")
  @ProblemResponse(
      status = 422,
      codes = {"task.assignee_not_participant", "task.assignee_not_eligible"})
  @ProblemResponse(status = 428, codes = "request.precondition_required")
  @PatchMapping(
      path = TASK_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<TaskResponse> update(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("taskId") String taskId,
      @Parameter(
              description = "A `ETag` da última leitura. Obrigatório: sem ele ou com `*`, `428`.")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch,
      @Valid @RequestBody UpdateTaskRequest request);
}
