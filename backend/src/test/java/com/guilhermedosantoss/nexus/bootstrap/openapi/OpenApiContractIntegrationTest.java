package com.guilhermedosantoss.nexus.bootstrap.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import io.swagger.v3.core.util.Yaml31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springdoc.webmvc.api.OpenApiResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * O contrato OpenAPI 3.1 (API-03): gerado da aplicação em execução, precisa ser byte a byte o
 * {@code openapi/nexus-api.yaml} versionado, para o código e o contrato publicado não se afastarem;
 * e precisa ser um contrato completo e honesto.
 *
 * <p>Para regenerar o arquivo depois de uma mudança deliberada em uma rota, rode os testes de
 * integração com {@code -PupdateOpenApi}: o teste então grava o documento em vez de compará-lo, e o
 * diff do arquivo é revisado no pull request como código.
 *
 * <p>Verificações de qualidade, cada uma falhando com as operações em falta: toda rota de navegador
 * da aplicação está no contrato; toda operação tem um id único, um resumo, uma tag conhecida, a
 * sessão como segurança (e o cabeçalho CSRF para uma mudança), uma resposta de sucesso e um 401;
 * todo código de erro que o contrato nomeia existe em {@code docs/api/ERROR_CATALOG.md} com o mesmo
 * status, e todo exemplo traz o seu próprio código e status; nenhum tipo que o próprio servidor
 * resolve vaza para dentro.
 */
@IntegrationTest
class OpenApiContractIntegrationTest {

  private static final String CONTRACT = "openapi/nexus-api.yaml";
  private static final String CATALOG = "docs/api/ERROR_CATALOG.md";
  private static final Pattern CATALOG_ROW =
      Pattern.compile("(?m)^\\| `([a-z_]+(?:\\.[a-z_]+)+)` \\| [^|]+ \\| `(\\d{3})` \\|");
  private static final Set<String> CHANGES = Set.of("POST", "PUT", "PATCH", "DELETE");

  @Autowired private OpenApiResource openApi;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping mappings;

  @Test
  void theGeneratedContractIsTheVersionedOne() throws IOException {
    String generated = generate();
    assertThat(generate()).as("generation is deterministic").isEqualTo(generated);

    if (Boolean.getBoolean("nexus.openapi.update")) {
      Path target = Path.of(System.getProperty("nexus.repository-root")).resolve(CONTRACT);
      Files.createDirectories(target.getParent());
      Files.writeString(target, generated, StandardCharsets.UTF_8);
      return;
    }
    assertThat(RepositoryFiles.read(CONTRACT))
        .as(
            "openapi/nexus-api.yaml is not the contract the code generates. If the change of"
                + " route is intended, regenerate it with"
                + " ./gradlew :backend:integrationTest --tests '*OpenApiContract*' -PupdateOpenApi"
                + " and review the diff")
        .isEqualTo(generated);
  }

  @Test
  void everyBrowserAndIntegrationRouteIsDocumentedOnce() throws IOException {
    Set<String> browser = implementedUnder("/app/api/");
    Set<String> integration = implementedUnder("/api/v1/");
    Set<String> documented = new TreeSet<>();
    operations(contract()).forEach((key, operation) -> documented.add(key));

    assertThat(documented).containsAll(browser).containsAll(integration);
    assertThat(documented).contains("GET /oauth2/authorization/keycloak", "POST /app/logout");
    assertThat(browser).hasSize(34);
    assertThat(integration).hasSize(4);
  }

  private Set<String> implementedUnder(String prefix) {
    Set<String> implemented = new TreeSet<>();
    for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
      for (String path : info.getPatternValues()) {
        if (path.startsWith(prefix)) {
          info.getMethodsCondition()
              .getMethods()
              .forEach(method -> implemented.add(method.name() + " " + path));
        }
      }
    }
    return implemented;
  }

  @Test
  void everyOperationIsCompleteAndSecured() throws IOException {
    Set<String> knownTags = new HashSet<>();
    ApiTags.ALL.forEach(tag -> knownTags.add(tag.getName()));
    Set<String> ids = new HashSet<>();
    List<String> defects = new ArrayList<>();

    operations(contract())
        .forEach((key, operation) -> {
          String method = key.substring(0, key.indexOf(' '));
          if (!ids.add(String.valueOf(operation.getOperationId()))) {
            defects.add(key + ": duplicated operationId");
          }
          if (operation.getSummary() == null || operation.getSummary().isBlank()) {
            defects.add(key + ": no summary");
          }
          if (operation.getTags() == null
              || operation.getTags().size() != 1
              || !knownTags.contains(operation.getTags().getFirst())) {
            defects.add(key + ": not exactly one known tag " + operation.getTags());
          }
          if (operation.getResponses().keySet().stream()
              .noneMatch(code -> code.matches("2\\d\\d|302"))) {
            defects.add(key + ": no success answer");
          }
          if (key.endsWith("/oauth2/authorization/keycloak")) {
            return;
          }
          List<String> schemes =
              operation.getSecurity() == null || operation.getSecurity().isEmpty()
                  ? List.of()
                  : List.copyOf(operation.getSecurity().getFirst().keySet());
          if (key.contains(" /api/v1/")) {
            // API de integração: o bearer token com exatamente um scope, nunca a sessão nem o CSRF.
            List<String> scopes =
                schemes.equals(List.of(OpenApiConfiguration.INTEGRATION_SCHEME))
                    ? operation
                        .getSecurity()
                        .getFirst()
                        .get(OpenApiConfiguration.INTEGRATION_SCHEME)
                    : List.of();
            if (scopes.size() != 1) {
              defects.add(key + ": not secured by the integration token with exactly one scope");
            }
            if (!method.equals("GET")) {
              defects.add(key + ": the integration API reads only");
            }
            if (!operation.getResponses().containsKey("401")
                || !operation.getResponses().containsKey("403")) {
              defects.add(key + ": no 401 or 403");
            }
            return;
          }
          if (!schemes.contains(OpenApiConfiguration.SESSION_SCHEME)) {
            defects.add(key + ": not secured by the session");
          }
          if (CHANGES.contains(method) != schemes.contains(OpenApiConfiguration.CSRF_SCHEME)) {
            defects.add(key + ": CSRF requirement does not match the method");
          }
          if (!operation.getResponses().containsKey("401")) {
            defects.add(key + ": no 401");
          }
        });

    assertThat(defects).isEmpty();
  }

  @Test
  void everyNamedErrorCodeIsInTheCatalogWithItsStatusAndExample() throws IOException {
    Map<String, String> catalog = new HashMap<>();
    Matcher row = CATALOG_ROW.matcher(RepositoryFiles.read(CATALOG));
    while (row.find()) {
      catalog.put(row.group(1), row.group(2));
    }
    assertThat(catalog).as("catalog rows parsed").hasSizeGreaterThan(60);
    List<String> defects = new ArrayList<>();

    operations(contract())
        .forEach((key, operation) ->
            operation
                .getResponses()
                .forEach((status, response) -> {
                  for (String code : problemCodes(response)) {
                    if (!status.equals(catalog.get(code))) {
                      defects.add(
                          key
                              + " "
                              + status
                              + " "
                              + code
                              + ": catalogue says "
                              + catalog.get(code));
                    }
                    Example example =
                        response
                            .getContent()
                            .get("application/problem+json")
                            .getExamples()
                            .get(code);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> body = (Map<String, Object>) example.getValue();
                    if (!code.equals(body.get("code"))
                        || !status.equals(String.valueOf(body.get("status")))) {
                      defects.add(key + " " + status + " " + code + ": example does not match");
                    }
                  }
                }));

    assertThat(defects).isEmpty();
  }

  @Test
  void noServerResolvedTypeLeaksIntoTheContract() throws IOException {
    assertThat(contract().getComponents().getSchemas().keySet())
        .doesNotContain(
            "TenantAccess",
            "AuthenticatedIdentity",
            "ProviderEmail",
            "IntegrationAccess",
            "TenantContext",
            "JsonNode");
    assertThat(generate())
        .doesNotContain("TextOrNull")
        .doesNotContain("in: query\n        name: access");
  }

  private String generate() throws IOException {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v3/api-docs.yaml");
    return new String(
        openApi.openapiYaml(request, "/v3/api-docs.yaml", Locale.ROOT), StandardCharsets.UTF_8);
  }

  private OpenAPI contract() throws IOException {
    return Yaml31.mapper().readValue(generate(), OpenAPI.class);
  }

  private static Map<String, Operation> operations(OpenAPI contract) {
    Map<String, Operation> all = new java.util.TreeMap<>();
    contract
        .getPaths()
        .forEach((path, item) ->
            item.readOperationsMap()
                .forEach((method, operation) -> all.put(method.name() + " " + path, operation)));
    return all;
  }

  @SuppressWarnings("unchecked")
  private static List<String> problemCodes(ApiResponse response) {
    Object codes =
        response.getExtensions() == null
            ? null
            : response.getExtensions().get(OpenApiConfiguration.PROBLEM_CODES_EXTENSION);
    return codes == null ? List.of() : (List<String>) codes;
  }
}
