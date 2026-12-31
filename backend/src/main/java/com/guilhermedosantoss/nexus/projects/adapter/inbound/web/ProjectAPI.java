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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Projetos de uma organização, API do navegador ({@code PRJ-01} a {@code PRJ-06}). Exige sessão; a
 * organização vem da rota, pelo tenant resolver. Respostas comuns a todas as rotas: {@code 401} sem
 * sessão; {@code 403 tenant.suspended}; {@code 404 tenant.not_found} sem membership ativa; um
 * bearer token não é uma sessão.
 *
 * <p><b>Criar</b>: {@code POST .../projects} com {@code {"name": "...", "description": "..."}},
 * exige o token CSRF.
 *
 * <ul>
 *   <li>{@code 201} com o projeto, um {@code Location} que o nomeia e um {@code ETag} que nomeia a
 *       versão dele;
 *   <li>{@code 400 project.invalid_name}, {@code project.invalid_description} ou {@code
 *       request.validation_failed}; {@code 403} sem um token CSRF válido; {@code 403
 *       authorization.permission_denied} para MEMBER e VIEWER, ou para um papel perdido durante a
 *       requisição; {@code 404 tenant.not_found} também para uma membership revogada durante a
 *       requisição;
 *   <li>{@code 409 entitlements.quota_exceeded} no limite de projetos ativos do plano; nada é
 *       criado;
 *   <li>{@code 503} quando a quota da organização continua travada além do limite de espera, ou o
 *       banco está indisponível; nada é criado e a requisição pode ser repetida.
 * </ul>
 *
 * <p><b>Listar</b>: {@code GET .../projects?limit=50&cursor=...}, do mais novo ao mais antigo,
 * empates pelo identificador. OWNER e ADMIN veem todos os projetos; MANAGER, MEMBER e VIEWER veem
 * os projetos de que participam (FR-PRJ-03). {@code limit} de 1 a 100 (padrão 50), senão {@code 400
 * request.validation_failed}; um cursor que esta API não emitiu para esta organização: {@code 400
 * project.invalid_cursor}.
 *
 * <p><b>Ler</b>: {@code GET .../projects/{projectId}}: {@code 200} com o projeto e o {@code ETag}
 * dele. Um projeto que não existe, é de outra organização ou não é visível para quem chama responde
 * {@code 404 project.not_found}, igual nos três casos (FR-PRJ-04).
 *
 * <p><b>Mudar</b>: {@code PATCH .../projects/{projectId}} com {@code If-Match} e qualquer parte de
 * {@code {"name": "...", "description": "..."}} (ver {@link UpdateProjectRequest}), exige o token
 * CSRF. OWNER e ADMIN mudam qualquer projeto; um MANAGER, os projetos de que participa (FR-PRJ-05).
 *
 * <ul>
 *   <li>{@code 200} com o projeto como foi gravado e o novo {@code ETag}; uma mudança que não
 *       altera nada responde o projeto atual e não move a versão;
 *   <li>{@code 400} como na criação, ou {@code request.invalid_precondition} para um {@code
 *       If-Match} malformado; {@code 403 authorization.permission_denied} para MEMBER e VIEWER, ou
 *       para um membro que lê o projeto mas não o muda mais depois de uma troca de papel; {@code
 *       404 project.not_found} como na leitura, inclusive para um MANAGER que não participa;
 *   <li>{@code 409 project.archived}; {@code 412 project.version_mismatch} quando {@code If-Match}
 *       não nomeia a versão atual; {@code 428 request.precondition_required} sem {@code If-Match}
 *       ou com {@code *};
 *   <li>{@code 503} quando o projeto continua travado por outra mudança além do limite de espera.
 * </ul>
 *
 * <p><b>Arquivar</b>: {@code DELETE .../projects/{projectId}} com {@code If-Match}, exige o token
 * CSRF. Nada é apagado: o projeto passa a {@code ARCHIVED}, continua legível e listado, não aceita
 * mais mudança, e a sua vaga na quota do plano é devolvida, em uma transação. Os mesmos papéis de
 * uma mudança (FR-PRJ-07).
 *
 * <ul>
 *   <li>{@code 204} arquivado, ou já arquivado e com a etiqueta atual: nada mais acontece, nenhuma
 *       vaga é devolvida duas vezes;
 *   <li>{@code 403}, {@code 404}, {@code 428}, {@code 400} e {@code 412} como em uma mudança; uma
 *       repetição com a etiqueta da versão anterior ao arquivamento responde {@code 412};
 *   <li>{@code 503} quando a quota da organização ou o projeto continua travado além do limite de
 *       espera.
 * </ul>
 *
 * <p><b>Participantes</b> (PRJ-05). {@code GET
 * .../projects/{projectId}/members?limit=50&cursor=...}: os participantes na ordem da identidade,
 * para quem lê o projeto ({@code 404 project.not_found} nos outros casos, como na leitura); um
 * projeto arquivado lista os seus. {@code PUT .../members/{identityId}} atribui e {@code DELETE
 * .../members/{identityId}} remove, os dois com o token CSRF, os dois idempotentes e com resposta
 * {@code 204}: atribuir quem já participa ou remover uma participação que não existe não muda nada.
 * OWNER, ADMIN e um MANAGER participante gerenciam (FR-PRJ-06); MEMBER e VIEWER recebem {@code
 * 403}; um MANAGER que não participa, {@code 404 project.not_found}; um projeto arquivado, {@code
 * 409 project.archived}; atribuir uma identidade sem membership ativa nesta organização, {@code 404
 * project.member_not_found}. Sem {@code If-Match}: uma participação é um elemento de um conjunto,
 * gravada ou removida, nunca versionada, e mudá-la não muda a versão nem o {@code ETag} do projeto.
 *
 * <p><b>Histórico</b> (PRJ-06, FR-PRJ-09). {@code GET
 * .../projects/{projectId}/history?limit=50&cursor=...}: o que aconteceu com o projeto, do mais
 * antigo ao mais recente, lido da trilha de auditoria. OWNER e ADMIN leem o de qualquer projeto; um
 * MANAGER, o dos projetos de que participa ({@code 404 project.not_found} para os outros); MEMBER e
 * VIEWER recebem {@code 403} para qualquer identificador, sem que se diga se o projeto existe. Um
 * projeto arquivado mantém o seu. As tarefas não aparecem aqui.
 *
 * <p>A API de integração ({@code /api/v1}) lê projetos com os mesmos corpos e cursores, e não
 * escreve nenhum nem lê o histórico: {@link IntegrationProjectAPI} ({@code API-07}).
 */
public interface ProjectAPI {

  String PROJECTS_PATH = "/app/api/v1/organizations/{tenantId}/projects";

  String PROJECT_PATH = PROJECTS_PATH + "/{projectId}";

  String MEMBERS_PATH = PROJECT_PATH + "/members";

  String MEMBER_PATH = MEMBERS_PATH + "/{identityId}";

  String HISTORY_PATH = PROJECT_PATH + "/history";

  @Tag(name = "Projetos")
  @Operation(
      operationId = "createProject",
      summary = "Criar projeto",
      description =
          "OWNER, ADMIN e MANAGER criam dentro da quota do plano (FREE 5, PRO 50 ativos). A vaga,"
              + " o projeto, o criador como participante e a auditoria entram numa transação; o"
              + " limite nunca é ultrapassado, nem com pedidos simultâneos.")
  @ApiResponse(
      responseCode = "201",
      description = "Projeto criado",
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
              schema = @Schema(implementation = ProjectResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "name": "Lançamento do site", "description": "Nova versão do site institucional", "status": "ACTIVE", "createdAt": "2026-12-22T11:30:00Z", "updatedAt": "2026-12-24T16:02:11Z"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"project.invalid_name", "project.invalid_description"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 409, codes = "entitlements.quota_exceeded")
  @PostMapping(
      path = PROJECTS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> create(
      TenantAccess access, @Valid @RequestBody CreateProjectRequest request);

  @Tag(name = "Projetos")
  @Operation(
      operationId = "listProjects",
      summary = "Listar projetos",
      description =
          "Mais recentes primeiro. OWNER e ADMIN veem todos; os demais papéis, os projetos de que"
              + " participam.")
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
      TenantAccess access,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Projetos")
  @Operation(
      operationId = "getProject",
      summary = "Ler projeto",
      description =
          "Um projeto inexistente, de outra organização ou invisível para o papel responde o"
              + " mesmo `404 project.not_found`.")
  @ApiResponse(
      responseCode = "200",
      description = "O projeto",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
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
  ResponseEntity<ProjectResponse> get(
      TenantAccess access, @PathVariable("projectId") String projectId);

  @Tag(name = "Projetos")
  @Operation(
      operationId = "updateProject",
      summary = "Alterar projeto",
      description =
          "Nome e descrição, com `If-Match`. OWNER e ADMIN alteram qualquer projeto; MANAGER, os"
              + " de que participa. Uma alteração sem efeito devolve o projeto e não move a versão.")
  @ApiResponse(
      responseCode = "200",
      description = "Projeto como gravado",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = ProjectResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d", "name": "Lançamento do site", "description": "Nova versão do site institucional", "status": "ACTIVE", "createdAt": "2026-12-22T11:30:00Z", "updatedAt": "2026-12-24T16:02:11Z"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {
        "project.invalid_name",
        "project.invalid_description",
        "request.invalid_precondition"
      })
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "project.not_found")
  @ProblemResponse(status = 409, codes = "project.archived")
  @ProblemResponse(status = 412, codes = "project.version_mismatch")
  @ProblemResponse(status = 428, codes = "request.precondition_required")
  @PatchMapping(
      path = PROJECT_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> update(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Parameter(
              description = "A `ETag` da última leitura. Obrigatório: sem ele ou com `*`, `428`.")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch,
      @Valid @RequestBody UpdateProjectRequest request);

  @Tag(name = "Projetos")
  @Operation(
      operationId = "archiveProject",
      summary = "Arquivar projeto",
      description =
          "Nada é apagado: o projeto fica `ARCHIVED`, legível e listado, não aceita mais"
              + " alterações e devolve exatamente uma vaga da quota, na mesma transação. Repetir com"
              + " a tag atual não devolve a vaga duas vezes.")
  @ApiResponse(responseCode = "204", description = "Projeto arquivado")
  @ProblemResponse(status = 400, codes = "request.invalid_precondition")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "project.not_found")
  @ProblemResponse(status = 412, codes = "project.version_mismatch")
  @ProblemResponse(status = 428, codes = "request.precondition_required")
  @DeleteMapping(path = PROJECT_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void archive(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Parameter(
              description = "A `ETag` da última leitura. Obrigatório: sem ele ou com `*`, `428`.")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch);

  @Tag(name = "Participantes")
  @Operation(
      operationId = "listProjectMembers",
      summary = "Listar participantes",
      description = "Os participantes do projeto, para quem lê o projeto; também de um arquivado.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de participantes",
      content =
          @Content(
              schema = @Schema(implementation = ProjectMemberPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "assignedAt": "2026-12-22T11:30:00Z"}], "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "project.invalid_cursor")
  @ProblemResponse(status = 404, codes = "project.not_found")
  @GetMapping(path = MEMBERS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectMemberPageResponse listMembers(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Participantes")
  @Operation(
      operationId = "assignProjectMember",
      summary = "Atribuir participante",
      description =
          "OWNER, ADMIN e MANAGER participante. Idempotente: atribuir quem já participa não muda"
              + " nada. Sem `If-Match`: a atribuição não muda a versão do projeto.")
  @ApiResponse(responseCode = "204", description = "Participante atribuído")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(
      status = 404,
      codes = {"project.not_found", "project.member_not_found"})
  @ProblemResponse(status = 409, codes = "project.archived")
  @PutMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void assignMember(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("identityId") String identityId);

  @Tag(name = "Participantes")
  @Operation(
      operationId = "unassignProjectMember",
      summary = "Remover participante",
      description =
          "Idempotente. As tarefas que o participante tinha no projeto ficam sem responsável, na"
              + " mesma transação.")
  @ApiResponse(responseCode = "204", description = "Participante removido")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  // Uma identidade da rota que não é um identificador canônico não nomeia membro da organização.
  @ProblemResponse(
      status = 404,
      codes = {"project.not_found", "project.member_not_found"})
  @ProblemResponse(status = 409, codes = "project.archived")
  @DeleteMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void unassignMember(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("identityId") String identityId);

  @Tag(name = "Projetos")
  @Operation(
      operationId = "listProjectHistory",
      summary = "Histórico do projeto",
      description =
          "Do mais antigo ao mais recente: `project.created`, `project.updated` (nome ou descrição;"
              + " o histórico não guarda os valores), `project.member_assigned`,"
              + " `project.member_unassigned` e `project.archived`. OWNER e ADMIN leem o de qualquer"
              + " projeto; MANAGER, o dos projetos de que participa. `member` só vem preenchido"
              + " quando alguém entrou ou saiu. As pessoas vêm com identificador e nome atual"
              + " (`null` se saíram da organização ou não têm nome); nunca e-mail. As tarefas não"
              + " aparecem aqui.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página do histórico",
      content =
          @Content(
              schema = @Schema(implementation = ProjectHistoryPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "1f2e3d4c-5b6a-4978-8a9b-0c1d2e3f4a5b", "occurredAt": "2026-12-22T11:30:00Z",
                            "action": "project.created",
                            "actor": {"kind": "IDENTITY", "identityId": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "currentDisplayName": "Ana Souza"},
                            "member": null},
                           {"id": "2a3b4c5d-6e7f-4801-9a2b-3c4d5e6f7a8b", "occurredAt": "2026-12-22T14:05:12.480Z",
                            "action": "project.member_assigned",
                            "actor": {"kind": "IDENTITY", "identityId": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "currentDisplayName": "Ana Souza"},
                            "member": {"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "currentDisplayName": "Bruno Lima"}}],
                           "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "project.invalid_cursor")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "project.not_found")
  @GetMapping(path = HISTORY_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectHistoryPageResponse listHistory(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);
}
