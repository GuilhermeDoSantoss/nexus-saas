package com.guilhermedosantoss.nexus.bootstrap.openapi;

import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.PathParameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;

/**
 * The OpenAPI 3.1 contract of the browser API (API-03) and of the integration API ({@code API-07}):
 * what is common to every route, added once here, so each {@code *API} interface declares only what
 * is its own.
 *
 * <p>Why the contract is generated and then versioned instead of served: the document describes
 * every route, error code and security rule, which is useful to an attacker probing the API and
 * gives a portfolio reader nothing a file does not. So springdoc and this configuration live on the
 * test classpath only: production carries the OpenAPI annotations of the {@code *API} interfaces
 * and nothing that could serve them (no springdoc, no swagger-core, no Jackson 2; {@code
 * ProductionClasspathTest} checks the lockfile). {@code OpenApiContractIntegrationTest} generates
 * the document and compares it with {@code openapi/nexus-api.yaml} byte for byte, so the code and
 * the published contract cannot drift.
 *
 * <p>What every operation receives from {@link #commonAnswers()}, decided from the route itself:
 *
 * <ul>
 *   <li>the browser session as security requirement, plus the CSRF header for a change; for a route
 *       of the integration API (an {@link IntegrationAccess} parameter), the bearer token with the
 *       exact scope the production route catalog requires for it, and no CSRF;
 *   <li>{@code 401} (no session, or one that expired; for the integration API, no token or one
 *       refused), {@code 403 auth.csrf_rejected} for a change of the browser API, {@code 403
 *       auth.access_denied} for the integration API (wrong scope, undeclared operation);
 *   <li>for a route of an organization (a {@link TenantAccess} or {@link IntegrationAccess}
 *       parameter): {@code 404 tenant.not_found} and {@code 403 tenant.suspended}, resolved before
 *       the route runs (for the integration API, against the service principal's link);
 *   <li>{@code 400} only where the route can produce it: a JSON body (malformed or invalid), a
 *       constrained parameter ({@code limit}), a required or typed parameter or header;
 *   <li>{@code 413 request.body_too_large} for a route with a body and {@code 429
 *       request.rate_limited}, with {@code Retry-After}, for every route (SEC-02);
 *   <li>{@code 503} when the database is unavailable;
 *   <li>the codes the route declares with {@link ProblemResponse}.
 * </ul>
 *
 * <p>Each error status becomes one {@code application/problem+json} response (RFC 9457) whose
 * description lists its codes and which carries one synthetic example per code, plus the list in
 * the extension {@code x-problem-codes}, which the contract test checks against the error
 * catalogue.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

  static final String SESSION_SCHEME = "browserSession";
  static final String CSRF_SCHEME = "csrfToken";
  static final String INTEGRATION_SCHEME = "integrationToken";
  static final String PROBLEM_SCHEMA = "Problem";
  static final String PROBLEM_CODES_EXTENSION = "x-problem-codes";

  private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";
  private static final String LOGIN = "/oauth2/authorization/keycloak";
  private static final String LOGOUT = "/app/logout";
  private static final Map<String, String> PATH_IDENTIFIERS =
      Map.of(
          "tenantId",
          "Organização. Na API do navegador, resolvida contra a membership ativa da pessoa da"
              + " sessão; na de integração, contra o vínculo ativo do client.",
          "projectId",
          "Projeto da organização.",
          "taskId",
          "Tarefa do projeto.",
          "identityId",
          "Identidade do membro.",
          "invitationId",
          "Convite da organização.",
          "paymentId",
          "Pagamento da organização.");
  private static final String CATALOG =
      "https://github.com/GuilhermeDoSantoss/nexus-saas/blob/main/docs/api/ERROR_CATALOG.md";

  // Parameters the server resolves itself and a client never sends: the session's identity, the
  // e-mail the identity provider verified, and the organization access the tenant resolver
  // produced from the route. Without this they would appear as query parameters.
  static {
    SpringDocUtils.getConfig()
        .addRequestWrapperToIgnore(
            TenantAccess.class,
            AuthenticatedIdentity.class,
            ProviderEmail.class,
            IntegrationAccess.class);
  }

  @Bean
  OpenAPI nexusOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Nexus SaaS — API do navegador e de integração")
                .version("v1")
                .description(ApiDescription.TEXT))
        .servers(
            List.of(
                new Server()
                    .url("/")
                    .description(
                        "Mesma origem da aplicação web: a API é servida pelo BFF, junto da"
                            + " sessão e do cookie CSRF.")))
        .tags(ApiTags.ALL)
        .components(
            new Components()
                .addSecuritySchemes(
                    SESSION_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("NEXUS_SESSION")
                        .description(
                            "Sessão do navegador, criada pelo login OIDC com PKCE em"
                                + " `/oauth2/authorization/keycloak`. O cookie é `HttpOnly`,"
                                + " `Secure` e `SameSite=Lax`; nenhum token chega ao"
                                + " JavaScript."))
                .addSecuritySchemes(
                    CSRF_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name("X-XSRF-TOKEN")
                        .description(
                            "Toda alteração (`POST`, `PUT`, `PATCH`, `DELETE`) repete neste"
                                + " cabeçalho o valor do cookie `XSRF-TOKEN`. Sem ele, `403"
                                + " auth.csrf_rejected`."))
                .addSecuritySchemes(
                    INTEGRATION_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description(
                            "API de integração (`/api/v1`): token de acesso do provedor de"
                                + " identidade, obtido pelo fluxo Client Credentials do client do"
                                + " parceiro. Cada operação lista o único scope que exige. A"
                                + " organização vem do vínculo do client, nunca de um claim."))
                .addSchemas(PROBLEM_SCHEMA, problemSchema()));
  }

  /** Adds the answers every route shares to each operation; see the class description. */
  @Bean
  OperationCustomizer commonAnswers() {
    return (operation, handler) -> {
      Set<RequestMethod> methods = methods(handler.getMethod());
      boolean change =
          methods.stream()
              .anyMatch(method -> method != RequestMethod.GET && method != RequestMethod.HEAD);
      boolean integration =
          Arrays.stream(handler.getMethod().getParameterTypes())
              .anyMatch(IntegrationAccess.class::equals);
      boolean tenantScoped =
          integration
              || Arrays.stream(handler.getMethod().getParameterTypes())
                  .anyMatch(TenantAccess.class::equals);

      SecurityRequirement requirement;
      if (integration) {
        requirement = new SecurityRequirement().addList(INTEGRATION_SCHEME, requiredScope(handler));
      } else {
        requirement = new SecurityRequirement().addList(SESSION_SCHEME);
        if (change) {
          requirement.addList(CSRF_SCHEME);
        }
      }
      operation.setSecurity(List.of(requirement));

      // The organization of the route is read by the tenant resolver, not by a @PathVariable, so
      // springdoc does not declare it; every identifier of the path is a canonical UUID.
      if (tenantScoped) {
        addPathParameter(operation, "tenantId");
      }
      if (operation.getParameters() != null) {
        operation.getParameters().stream()
            .filter(parameter -> "path".equals(parameter.getIn()))
            .forEach(OpenApiConfiguration::describeIdentifier);
      }

      // 400s only where the route can produce them: a JSON body can be malformed or invalid, a
      // constrained parameter (limit) invalid, and a typed or required parameter or header
      // missing or of the wrong type.
      Map<Integer, Set<String>> codes = new TreeMap<>();
      if (hasBody(handler)) {
        add(codes, 400, "request.malformed_body", "request.validation_failed");
        add(codes, 413, "request.body_too_large");
      }
      if (hasConstrainedParameter(handler)) {
        add(codes, 400, "request.validation_failed");
      }
      if (hasBindableParameter(handler)) {
        add(codes, 400, "request.invalid_parameter");
      }
      if (integration) {
        add(codes, 401, "auth.authentication_required", "auth.invalid_token");
        add(codes, 403, "auth.access_denied");
      } else {
        add(codes, 401, "auth.authentication_required", "auth.session_expired");
        if (change) {
          add(codes, 403, "auth.csrf_rejected");
        }
      }
      if (tenantScoped) {
        add(codes, 400, "tenant.invalid_identifier");
        add(codes, 403, "tenant.suspended");
        add(codes, 404, "tenant.not_found");
      }
      for (ProblemResponse declared :
          AnnotatedElementUtils.findMergedRepeatableAnnotations(
              handler.getMethod(), ProblemResponse.class)) {
        add(codes, declared.status(), declared.codes());
      }
      add(codes, 429, "request.rate_limited");
      add(codes, 503, "platform.dependency_unavailable");

      ApiResponses responses =
          operation.getResponses() == null ? new ApiResponses() : operation.getResponses();
      String instance = examplePath(handler.getMethod());
      codes.forEach((status, statusCodes) ->
          responses.addApiResponse(
              String.valueOf(status), problemResponse(status, statusCodes, instance)));
      operation.setResponses(responses);
      return operation;
    };
  }

  /**
   * The two routes of the session that Spring Security serves, not a controller: the start of the
   * login and the logout. A frontend calls both, so the contract shows them like any other route.
   */
  @Bean
  OpenApiCustomizer browserSessionRoutes() {
    return openApi -> {
      Operation login =
          new Operation()
              .operationId("startLogin")
              .summary("Iniciar login")
              .description(
                  "Redireciona ao provedor de identidade (OIDC com PKCE). O retorno em"
                      + " `/login/oauth2/code/keycloak` cria a sessão e leva a `/app/api/v1/session`."
                      + " Não exige sessão.")
              .addTagsItem(ApiTags.SESSION)
              .security(List.of())
              .responses(
                  new ApiResponses()
                      .addApiResponse(
                          "302",
                          new ApiResponse()
                              .description("Redirecionamento ao provedor de identidade")
                              .addHeaderObject(
                                  "Location",
                                  new io.swagger.v3.oas.models.headers.Header()
                                      .description("Endereço de autorização do provedor")
                                      .schema(new StringSchema())))
                      .addApiResponse(
                          "429",
                          problemResponse(
                              429, new TreeSet<>(List.of("request.rate_limited")), LOGIN)));
      Operation logout =
          new Operation()
              .operationId("logout")
              .summary("Encerrar sessão")
              .description(
                  "Encerra a sessão local e apaga o cookie. A sessão no provedor de identidade é"
                      + " encerrada pelo navegador no endereço publicado em `/app/api/v1/session`.")
              .addTagsItem(ApiTags.SESSION)
              .security(
                  List.of(new SecurityRequirement().addList(SESSION_SCHEME).addList(CSRF_SCHEME)))
              .responses(
                  new ApiResponses()
                      .addApiResponse("204", new ApiResponse().description("Sessão encerrada"))
                      .addApiResponse(
                          "401",
                          problemResponse(
                              401, new TreeSet<>(List.of("auth.session_expired")), LOGOUT))
                      .addApiResponse(
                          "403",
                          problemResponse(
                              403, new TreeSet<>(List.of("auth.csrf_rejected")), LOGOUT))
                      .addApiResponse(
                          "429",
                          problemResponse(
                              429, new TreeSet<>(List.of("request.rate_limited")), LOGOUT)));
      openApi.path(LOGIN, new PathItem().get(login));
      openApi.path(LOGOUT, new PathItem().post(logout));
    };
  }

  // The one scope the production catalog requires for this route; a route of the integration API
  // missing from the catalog would be unreachable, so it fails the generation instead.
  private static String requiredScope(HandlerMethod handler) {
    RequestMapping mapping =
        AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), RequestMapping.class);
    String path = mapping == null || mapping.path().length == 0 ? "" : mapping.path()[0];
    Set<String> methods = new TreeSet<>();
    methods(handler.getMethod()).forEach(method -> methods.add(method.name()));
    return IntegrationRouteCatalog.production().routes().stream()
        .filter(route -> route.pathPattern().equals(path))
        .filter(route -> methods.contains(route.method().name()))
        .map(route -> route.requiredScope().value())
        .findFirst()
        .orElseThrow(() ->
            new IllegalStateException("Integration route not in the production catalog: " + path));
  }

  private static void addPathParameter(Operation operation, String name) {
    boolean declared =
        operation.getParameters() != null
            && operation.getParameters().stream()
                .anyMatch(parameter -> name.equals(parameter.getName()));
    if (!declared) {
      operation.addParametersItem(new PathParameter().name(name).required(true));
    }
  }

  private static void describeIdentifier(Parameter parameter) {
    String description = PATH_IDENTIFIERS.get(parameter.getName());
    if (description != null) {
      parameter.setDescription(description);
      parameter.setSchema(new StringSchema().format("uuid"));
    }
  }

  private static Set<RequestMethod> methods(Method method) {
    RequestMapping mapping =
        AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
    return mapping == null ? Set.of() : Set.of(mapping.method());
  }

  private static boolean hasBody(HandlerMethod handler) {
    return Arrays.stream(handler.getMethodParameters())
        .anyMatch(parameter -> parameter.hasParameterAnnotation(RequestBody.class));
  }

  // A Bean Validation constraint on a parameter (limit: @Min/@Max) answers
  // request.validation_failed.
  private static boolean hasConstrainedParameter(HandlerMethod handler) {
    return Arrays.stream(handler.getMethodParameters())
        .flatMap(parameter -> Arrays.stream(parameter.getParameterAnnotations()))
        .anyMatch(annotation ->
            annotation.annotationType().getPackageName().equals("jakarta.validation.constraints"));
  }

  // A required header or parameter can be missing, and a non-text one (int, enum) mistyped.
  private static boolean hasBindableParameter(HandlerMethod handler) {
    return Arrays.stream(handler.getMethodParameters())
        .anyMatch(parameter -> {
          RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
          RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
          boolean required =
              (header != null && header.required())
                  || (param != null
                      && param.required()
                      && param.defaultValue().equals(ValueConstants.DEFAULT_NONE));
          boolean typed =
              (header != null || param != null) && parameter.getParameterType() != String.class;
          return required || typed;
        });
  }

  // The route of the operation with synthetic identifiers, used as the examples' instance.
  private static String examplePath(Method method) {
    RequestMapping mapping =
        AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
    String path = mapping == null || mapping.path().length == 0 ? "/" : mapping.path()[0];
    return path.replace("{tenantId}", "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d")
        .replace("{projectId}", "4a8b2c6d-1e3f-4a5b-8c7d-9e0f1a2b3c4d")
        .replace("{taskId}", "9c1d2e3f-4a5b-4c6d-8e7f-0a1b2c3d4e5f")
        .replace("{identityId}", "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a")
        .replace("{invitationId}", "6e7f8a9b-0c1d-4e2f-9a3b-4c5d6e7f8a9b")
        .replace("{paymentId}", "5f2d7c1e-8a4b-4c3d-9e6f-1a2b3c4d5e6f");
  }

  private static void add(Map<Integer, Set<String>> codes, int status, String... values) {
    codes.computeIfAbsent(status, ignored -> new TreeSet<>()).addAll(List.of(values));
  }

  // One response per status: the codes in the description and in x-problem-codes, one example
  // each, all of the Problem shape.
  private static ApiResponse problemResponse(int status, Set<String> codes, String instance) {
    ProblemStatus kind = ProblemStatus.of(status);
    MediaType media = new MediaType().schema(new Schema<>().$ref(PROBLEM_SCHEMA));
    Map<String, Example> examples = new LinkedHashMap<>();
    for (String code : codes) {
      examples.put(
          code,
          new Example().summary(code).value(ProblemExamples.of(kind, status, code, instance)));
    }
    media.setExamples(examples);
    StringBuilder description = new StringBuilder(kind.titleFor(codes)).append(". Códigos:");
    codes.forEach(code -> description.append(" `").append(code).append('`'));
    description
        .append(". Significado de cada código no [catálogo de erros](")
        .append(CATALOG)
        .append(").");
    ApiResponse response =
        new ApiResponse()
            .description(description.toString())
            .content(new Content().addMediaType(PROBLEM_MEDIA_TYPE, media));
    response.addExtension(PROBLEM_CODES_EXTENSION, List.copyOf(codes));
    if (status == 429) {
      response.addHeaderObject(
          "Retry-After",
          new io.swagger.v3.oas.models.headers.Header()
              .description(
                  "Segundos inteiros a esperar; quem espera esse tempo é admitido (RFC 9110,"
                      + " seção 10.2.3)")
              .schema(new IntegerSchema().minimum(java.math.BigDecimal.ONE)));
    }
    return response;
  }

  // RFC 9457 problem details with the two extensions every answer of this API carries.
  @SuppressWarnings({"rawtypes", "unchecked"})
  private static Schema problemSchema() {
    Schema problem =
        new ObjectSchema()
            .description(
                "Problem Details (RFC 9457). `code` é estável e é o que um cliente deve tratar;"
                    + " `detail` é uma frase fixa por código, que nunca repete valores enviados.")
            .addProperty("type", new StringSchema().description("URI relativa do tipo do problema"))
            .addProperty("title", new StringSchema().description("Título curto do tipo"))
            .addProperty(
                "status", new IntegerSchema().description("Status HTTP, repetido no corpo"))
            .addProperty("detail", new StringSchema().description("Explicação para pessoas"))
            .addProperty(
                "instance", new StringSchema().description("Caminho da requisição, sem query"))
            .addProperty(
                "code",
                new StringSchema().description("Código estável, ex. `organization.last_owner`"))
            .addProperty(
                "correlationId",
                new StringSchema()
                    .description("Mesmo valor do cabeçalho `X-Correlation-Id`, para suporte"))
            .addProperty(
                "details",
                new Schema<>()
                    .types(Set.of("array"))
                    .items(
                        new ObjectSchema()
                            .addProperty(
                                "field",
                                new StringSchema()
                                    .description("Campo recusado; ausente numa regra do objeto"))
                            .addProperty(
                                "code", new StringSchema().description("Regra violada, ex. `Size`"))
                            .addProperty(
                                "message",
                                new StringSchema()
                                    .description(
                                        "Explicação legível da regra; nunca repete o valor"
                                            + " enviado")))
                    .description(
                        "Só em `request.validation_failed`: os campos recusados, sem os valores"));
    problem.setRequired(List.of("type", "title", "status", "detail", "instance", "code"));
    return problem;
  }
}
