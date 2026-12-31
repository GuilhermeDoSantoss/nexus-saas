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
 * O contrato OpenAPI 3.1 da API do navegador (API-03) e da API de integração ({@code API-07}): o
 * que é comum a todas as rotas é acrescentado aqui, uma vez, e cada interface {@code *API} declara
 * só o que é seu.
 *
 * <p>Por que o contrato é gerado e versionado, e não servido: o documento descreve cada rota,
 * código de erro e regra de segurança, o que ajuda quem procura uma brecha na API e não dá a quem
 * lê o portfólio nada que um arquivo não dê. Por isso o springdoc e esta configuração vivem só no
 * classpath de teste: a produção leva as anotações OpenAPI das interfaces {@code *API} e nada capaz
 * de servi-las (sem springdoc, sem swagger-core, sem Jackson 2; o {@code ProductionClasspathTest}
 * confere o lockfile). O {@code OpenApiContractIntegrationTest} gera o documento e o compara com
 * {@code openapi/nexus-api.yaml} byte a byte, e assim o código e o contrato publicado não divergem.
 *
 * <p>O que cada operação recebe de {@link #commonAnswers()}, decidido a partir da própria rota:
 *
 * <ul>
 *   <li>a sessão do navegador como requisito de segurança, mais o cabeçalho CSRF em uma alteração;
 *       em uma rota da API de integração (um parâmetro {@link IntegrationAccess}), o token com o
 *       scope exato que o catálogo de rotas de produção exige para ela, e nenhum CSRF;
 *   <li>{@code 401} (sem sessão, ou com uma que expirou; na API de integração, sem token ou com um
 *       recusado), {@code 403 auth.csrf_rejected} em uma alteração da API do navegador, {@code 403
 *       auth.access_denied} na API de integração (scope errado, operação não declarada);
 *   <li>em uma rota de organização (um parâmetro {@link TenantAccess} ou {@link
 *       IntegrationAccess}): {@code 404 tenant.not_found} e {@code 403 tenant.suspended},
 *       resolvidos antes de a rota executar (na API de integração, contra o vínculo do service
 *       principal);
 *   <li>{@code 400} só onde a rota pode produzi-lo: um corpo JSON (malformado ou inválido), um
 *       parâmetro com restrição ({@code limit}), um parâmetro ou cabeçalho obrigatório ou com tipo;
 *   <li>{@code 413 request.body_too_large} em uma rota com corpo e {@code 429
 *       request.rate_limited}, com {@code Retry-After}, em toda rota (SEC-02);
 *   <li>{@code 503} quando o banco está indisponível, e nada foi alterado;
 *   <li>{@code 500 platform.outcome_unknown} em uma alteração: o banco não a confirmou (R-19);
 *   <li>os códigos que a rota declara com {@link ProblemResponse}.
 * </ul>
 *
 * <p>Cada status de erro vira uma resposta {@code application/problem+json} (RFC 9457), cuja
 * descrição lista os códigos e que traz um exemplo sintético por código, mais a lista na extensão
 * {@code x-problem-codes}, que o teste do contrato compara com o catálogo de erros.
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

  // Parâmetros que o próprio servidor resolve e que um cliente nunca envia: a identidade da sessão,
  // o e-mail que o provedor de identidade verificou, e o acesso à organização que o resolvedor
  // produziu a partir da rota. Sem isto eles apareceriam como parâmetros de consulta.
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

  /** Acrescenta a cada operação as respostas que todas as rotas têm; ver a descrição da classe. */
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

      // A organização da rota é lida pelo resolvedor de tenant, e não por um @PathVariable, então o
      // springdoc não a declara; todo identificador do caminho é um UUID canônico.
      if (tenantScoped) {
        addPathParameter(operation, "tenantId");
      }
      if (operation.getParameters() != null) {
        operation.getParameters().stream()
            .filter(parameter -> "path".equals(parameter.getIn()))
            .forEach(OpenApiConfiguration::describeIdentifier);
      }

      // 400 só onde a rota pode produzi-lo: um corpo JSON pode ser malformado ou inválido; um
      // parâmetro com restrição (limit), inválido; e um parâmetro ou cabeçalho com tipo ou
      // obrigatório pode faltar ou vir com o tipo errado.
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
      if (change) {
        add(codes, 500, "platform.outcome_unknown");
      }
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
   * As duas rotas da sessão que o Spring Security atende, e não um controller: o início do login e
   * a saída. A interface chama as duas, então o contrato as mostra como qualquer outra rota.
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

  // O único scope que o catálogo de produção exige para esta rota. Uma rota da API de integração
  // fora do catálogo seria inalcançável, então a geração falha.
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

  // Uma restrição do Bean Validation em um parâmetro (limit: @Min/@Max) responde
  // request.validation_failed.
  private static boolean hasConstrainedParameter(HandlerMethod handler) {
    return Arrays.stream(handler.getMethodParameters())
        .flatMap(parameter -> Arrays.stream(parameter.getParameterAnnotations()))
        .anyMatch(annotation ->
            annotation.annotationType().getPackageName().equals("jakarta.validation.constraints"));
  }

  // Um cabeçalho ou parâmetro obrigatório pode faltar, e um que não é texto (int, enum) pode vir
  // com o tipo errado.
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

  // A rota da operação com identificadores sintéticos, usada como {@code instance} dos exemplos.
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

  // Uma resposta por status: os códigos na descrição e em x-problem-codes, e um exemplo de cada um,
  // todos no formato Problem.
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

  // Os detalhes de problema da RFC 9457 com as duas extensões que toda resposta desta API traz.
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
