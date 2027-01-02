package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * Organizações na superfície do navegador.
 *
 * <p>{@code POST /app/api/v1/organizations} cria uma organização para a pessoa da sessão, que se
 * torna OWNER dela, no plano FREE. Contrato:
 *
 * <ul>
 *   <li>{@code 201} com {@code Location} e a organização; uma repetição com a mesma {@code
 *       Idempotency-Key} e o mesmo corpo devolve o mesmo {@code 201}, sem criar nada;
 *   <li>{@code 400} para {@code Idempotency-Key} ausente ou malformada ({@code
 *       request.invalid_parameter}, {@code provisioning.invalid_idempotency_key}) e para corpo
 *       inválido ({@code request.validation_failed}, {@code organization.invalid_name}, {@code
 *       organization.invalid_slug});
 *   <li>{@code 401} sem sessão; {@code 403} sem um token de CSRF válido ou com um bearer token
 *       ({@code tenant.service_principal_not_linked});
 *   <li>{@code 409} para slug já em uso ({@code organization.slug_unavailable}) ou chave
 *       reutilizada com outro corpo ({@code provisioning.idempotency_key_reused});
 *   <li>{@code 503} com o banco indisponível; nada é criado.
 * </ul>
 *
 * <p>As organizações da pessoa ({@code ORG-03}):
 *
 * <ul>
 *   <li>{@code GET /app/api/v1/organizations} lista as organizações da pessoa da sessão, com nome,
 *       slug, situação e o papel dela; {@code 200} com a lista vazia quando não há nenhuma.
 *       Memberships revogadas não aparecem; organizações suspensas aparecem com a situação delas.
 *       Nenhum parâmetro pode nomear outra pessoa.
 *   <li>{@code GET /app/api/v1/organizations/{tenantId}} lê uma organização pelo resolvedor de
 *       acesso ({@code 404 tenant.not_found} sem uma membership ativa, {@code 403 tenant.suspended}
 *       quando suspensa), com o papel de quem chama e um {@code ETag} forte que nomeia a versão
 *       dela e esse papel ({@code "3.owner"}): o papel está no corpo, então uma mudança de papel
 *       muda a tag.
 *   <li>{@code PATCH /app/api/v1/organizations/{tenantId}} com {@code {"name": "..."}} e {@code
 *       If-Match} muda o nome de exibição. As recusas que não dependem de {@code If-Match} vêm
 *       primeiro e o ignoram (RFC 9110, seção 13.2.1): só OWNER ({@code 403
 *       authorization.permission_denied}); {@code 409} ou {@code 404} quando o papel ou a
 *       membership de quem chama mudou durante a requisição. Depois vem a precondição: {@code 428
 *       request.precondition_required} sem {@code If-Match} ou com {@code *}; {@code 400
 *       request.invalid_precondition} quando a sintaxe de {@code If-Match} não é válida; {@code 412
 *       organization.version_mismatch} quando nenhuma tag listada é a atual; {@code 200} com o novo
 *       {@code ETag}.
 * </ul>
 *
 * <p>Não existe uma operação de "trocar de organização": a organização de toda requisição é a da
 * rota dela, autorizada pelo servidor só para aquela requisição, então duas abas abertas em duas
 * organizações nunca afetam uma à outra.
 *
 * <p>Não é exposta na API de integração ({@code /api/v1}): nenhum contrato entre máquinas para
 * criar ou configurar organizações foi decidido, e um service principal não tem papel (ADR-016).
 */
public interface OrganizationAPI {

  String PATH = "/app/api/v1/organizations";
  String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
  String ORGANIZATION_PATH = PATH + "/{tenantId}";

  @Tag(name = "Organizações")
  @Operation(
      operationId = "createOrganization",
      summary = "Criar organização",
      description =
          "Cria uma organização para a pessoa da sessão, que vira OWNER, no plano FREE, numa"
              + " transação. Idempotente pela `Idempotency-Key`: a repetição com o mesmo corpo"
              + " devolve o mesmo `201` sem criar nada.")
  @ApiResponse(
      responseCode = "201",
      description = "Organização criada (ou a mesma, numa repetição)",
      headers =
          @Header(
              name = "Location",
              description = "URL do recurso criado",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = OrganizationResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d", "name": "Estúdio Aurora", "slug": "estudio-aurora"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {
        "provisioning.invalid_idempotency_key",
        "organization.invalid_name",
        "organization.invalid_slug"
      })
  @ProblemResponse(status = 403, codes = "tenant.service_principal_not_linked")
  @ProblemResponse(
      status = 409,
      codes = {"organization.slug_unavailable", "provisioning.idempotency_key_reused"})
  @PostMapping(
      path = PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationResponse> create(
      AuthenticatedIdentity creator,
      @Parameter(
              description =
                  "UUID gerado pelo cliente por intenção de criação; a repetição com a mesma chave e o mesmo corpo não cria outra organização.")
          @RequestHeader(IDEMPOTENCY_KEY_HEADER)
          String idempotencyKey,
      @Valid @RequestBody CreateOrganizationRequest request);

  @Tag(name = "Organizações")
  @Operation(
      operationId = "listMyOrganizations",
      summary = "Organizações da pessoa",
      description =
          "As organizações em que a pessoa da sessão tem membership ativa, com o papel em cada"
              + " uma. Suspensas aparecem com o status; revogadas não aparecem. Lista vazia é `200`.")
  @ApiResponse(
      responseCode = "200",
      description = "As organizações",
      content =
          @Content(
              schema = @Schema(implementation = MyOrganizationsResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d", "name": "Estúdio Aurora", "slug": "estudio-aurora", "status": "ACTIVE", "role": "OWNER"}]}
                          """)))
  @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  MyOrganizationsResponse listMine(AuthenticatedIdentity person);

  @Tag(name = "Organizações")
  @Operation(
      operationId = "getOrganization",
      summary = "Ler organização",
      description =
          "A organização da rota, com o papel de quem pergunta. A `ETag` combina a versão e o"
              + " papel (`\"3.owner\"`): trocar de papel troca a tag.")
  @ApiResponse(
      responseCode = "200",
      description = "A organização",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = OrganizationDetailsResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d", "name": "Estúdio Aurora", "slug": "estudio-aurora", "status": "ACTIVE", "role": "OWNER"}
                          """)))
  @GetMapping(path = ORGANIZATION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationDetailsResponse> get(TenantAccess access);

  @Tag(name = "Organizações")
  @Operation(
      operationId = "renameOrganization",
      summary = "Alterar o nome da organização",
      description =
          "Só o OWNER, com `If-Match`. As recusas que não dependem da versão vêm antes da"
              + " precondição (RFC 9110, seção 13.2.1).")
  @ApiResponse(
      responseCode = "200",
      description = "Nome alterado",
      headers =
          @Header(
              name = "ETag",
              description = "Versão atual, para o próximo `If-Match`",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = OrganizationDetailsResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d", "name": "Estúdio Aurora", "slug": "estudio-aurora", "status": "ACTIVE", "role": "OWNER"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"organization.invalid_name", "request.invalid_precondition"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 409, codes = "organization.membership_changed_concurrently")
  @ProblemResponse(status = 412, codes = "organization.version_mismatch")
  @ProblemResponse(status = 428, codes = "request.precondition_required")
  @PatchMapping(
      path = ORGANIZATION_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationDetailsResponse> updateSettings(
      TenantAccess access,
      // É opcional na leitura da requisição, de propósito: quem responde 428 à falta dele é o caso
      // de uso, depois das conferências que vêm primeiro, em vez de o framework responder 400 antes
      // de todas elas.
      @Parameter(
              description = "A `ETag` da última leitura. Obrigatório: sem ele ou com `*`, `428`.")
          @RequestHeader(name = HttpHeaders.IF_MATCH, required = false)
          String ifMatch,
      @Valid @RequestBody UpdateOrganizationSettingsRequest request);
}
