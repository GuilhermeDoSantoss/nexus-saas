package com.guilhermedosantoss.nexus.bootstrap.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators.PaymentOperator;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.swagger.v3.core.util.Yaml31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every successful JSON response of every route, produced by the running application, matches the
 * published contract (API-05): required fields present, {@code null} only where the contract allows
 * it, no undeclared field, values inside their enums and formats.
 *
 * <p>Why a test over real responses: the response shapes ({@link ContractShapesConfiguration}) are
 * declarations. This test is what makes them true, and what fails when a change makes a field
 * nullable, renames one or emits a value outside its enum without updating the contract. The
 * scenario reaches both sides of the nullable fields (a task with and without assignee, due date
 * and description; a first page with a next cursor and a last page without one; audit events with
 * and without roles), and the test fails if any route with a JSON success response was not
 * exercised.
 */
@IntegrationTest
class OpenApiResponseConformanceIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Pattern CANONICAL_UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final String ORGANIZATION = "/app/api/v1/organizations/{tenantId}";
  private static final String PROJECT = ORGANIZATION + "/projects/{projectId}";
  private static final String TASK = PROJECT + "/tasks/{taskId}";
  private static final String INTEGRATION_PROJECT =
      "/api/v1/organizations/{tenantId}/projects/{projectId}";

  private static final OpenAPI CONTRACT = readContract();
  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  private final Set<String> exercised = new TreeSet<>();
  private final List<String> violations = new ArrayList<>();

  OpenApiResponseConformanceIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @Test
  void everySuccessfulResponseOfEveryRouteMatchesThePublishedContract() throws Exception {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    BrowserSession owner = new BrowserSession(port);
    assertThat(owner.signIn(identityProvider, "conformance-owner-" + suffix).statusCode())
        .isEqualTo(302);
    String ownerId = field(get(owner, "/app/api/v1/session", "/app/api/v1/session"), "identityId");
    // The other side of the session's nullable field: the owner above signed in without a name.
    BrowserSession named = new BrowserSession(port);
    assertThat(
            named
                .signIn(identityProvider, "conformance-named-" + suffix, "Conformance Named")
                .statusCode())
        .isEqualTo(302);
    assertThat(field(get(named, "/app/api/v1/session", "/app/api/v1/session"), "displayName"))
        .isEqualTo("Conformance Named");

    // Organization.
    String tenant =
        field(
            send(
                owner,
                "POST",
                "/app/api/v1/organizations",
                "/app/api/v1/organizations",
                Map.of("Idempotency-Key", UUID.randomUUID().toString()),
                "{\"name\":\"Conformidade\",\"slug\":\"conformidade-" + suffix + "\"}"),
            "id");
    get(owner, "/app/api/v1/organizations", "/app/api/v1/organizations");
    String organization = "/app/api/v1/organizations/" + tenant;
    send(
        owner,
        "PATCH",
        organization,
        ORGANIZATION,
        Map.of("If-Match", etag(owner, organization, ORGANIZATION)),
        "{\"name\":\"Conformidade Renomeada\"}");

    // Projects: one with a description, one without; a first page with a cursor and a last one.
    String withDescription =
        field(
            send(
                owner,
                "POST",
                organization + "/projects",
                ORGANIZATION + "/projects",
                Map.of(),
                "{\"name\":\"Com descrição\",\"description\":\"Texto\"}"),
            "id");
    send(
        owner,
        "POST",
        organization + "/projects",
        ORGANIZATION + "/projects",
        Map.of(),
        "{\"name\":\"Sem descrição\"}");
    get(owner, organization + "/projects?limit=1", ORGANIZATION + "/projects");
    get(owner, organization + "/projects", ORGANIZATION + "/projects");
    String project = organization + "/projects/" + withDescription;
    send(
        owner,
        "PATCH",
        project,
        PROJECT,
        Map.of("If-Match", etag(owner, project, PROJECT)),
        "{\"name\":\"Com descrição revista\"}");
    assertThat(owner.send("PUT", project + "/members/" + ownerId, csrf(owner)).statusCode())
        .isEqualTo(204);
    get(owner, project + "/members", PROJECT + "/members");

    // Tasks: one with every optional field, one with none.
    String fullTask =
        field(
            send(
                owner,
                "POST",
                project + "/tasks",
                PROJECT + "/tasks",
                Map.of(),
                "{\"title\":\"Completa\",\"description\":\"Detalhe\",\"assigneeId\":\""
                    + ownerId
                    + "\",\"dueDate\":\"2027-01-15\"}"),
            "id");
    send(owner, "POST", project + "/tasks", PROJECT + "/tasks", Map.of(), "{\"title\":\"Mínima\"}");
    get(owner, project + "/tasks?limit=1", PROJECT + "/tasks");
    get(owner, project + "/tasks", PROJECT + "/tasks");
    String task = project + "/tasks/" + fullTask;
    send(
        owner,
        "PATCH",
        task,
        TASK,
        Map.of("If-Match", etag(owner, task, TASK)),
        "{\"status\":\"IN_PROGRESS\"}");

    // Invitations, acceptance and member administration.
    String email = "conformance-" + suffix + "@example.com";
    String token =
        field(
            send(
                owner,
                "POST",
                organization + "/invitations",
                ORGANIZATION + "/invitations",
                Map.of(),
                "{\"email\":\"" + email + "\",\"role\":\"MEMBER\"}"),
            "token");
    get(owner, organization + "/invitations", ORGANIZATION + "/invitations");
    BrowserSession invitee = new BrowserSession(port);
    assertThat(
            invitee
                .signInWithEmail(identityProvider, "conformance-invitee-" + suffix, email, true)
                .statusCode())
        .isEqualTo(302);
    String inviteeId =
        field(get(invitee, "/app/api/v1/session", "/app/api/v1/session"), "identityId");
    send(
        invitee,
        "POST",
        "/app/api/v1/invitations/accept",
        "/app/api/v1/invitations/accept",
        Map.of(),
        "{\"token\":\"" + token + "\"}");
    get(owner, organization + "/members?limit=1", ORGANIZATION + "/members");
    get(owner, organization + "/members", ORGANIZATION + "/members");
    send(
        owner,
        "PATCH",
        organization + "/members/" + inviteeId,
        ORGANIZATION + "/members/{identityId}",
        Map.of(),
        "{\"role\":\"VIEWER\"}");
    get(owner, organization + "/collaborators", ORGANIZATION + "/collaborators");

    // The summary: with a number of members for the owner and without one for a VIEWER, which the
    // invitee is by now.
    get(owner, organization + "/summary?today=2026-12-28", ORGANIZATION + "/summary");
    get(invitee, organization + "/summary?today=2026-12-28", ORGANIZATION + "/summary");

    // Payments: a Pix with its code and deadline (201), and a card that takes its place, still
    // without a result and with neither (202). Read again, the Pix is over and has no code.
    String payments = organization + "/payments";
    String pix = field(purchase(owner, payments, "PIX", 201), "id");
    purchase(owner, payments, "CREDIT_CARD", 202);
    get(owner, payments + "/" + pix, ORGANIZATION + "/payments/{paymentId}");

    // The history: a payment that is waiting, and money that did not fit, dealt with and not, and
    // that went back. The page of one item has a next one.
    TenantId organizationId = new TenantId(UUID.fromString(tenant));
    UUID late = PaymentFixture.confirmed(organizationId, Instant.now());
    PaymentOperator operator = PaymentOperators.register();
    operator.treat(
        organizationId,
        PaymentFixture.diverged(organizationId, late),
        "MONEY_RETURNED",
        "PAG-TEST-0011");
    PaymentFixture.diverged(organizationId, late);
    operator.reverse(organizationId, new PaymentId(late), "REFUND", "PAG-TEST-0011");
    get(owner, payments, ORGANIZATION + "/payments");
    get(owner, payments + "?limit=1", ORGANIZATION + "/payments");

    // Plan, usage and the audit trail (role change events carry roles, the others do not).
    get(owner, organization + "/subscription", ORGANIZATION + "/subscription");
    get(owner, organization + "/usage", ORGANIZATION + "/usage");
    get(owner, organization + "/audit?limit=2", ORGANIZATION + "/audit");
    get(owner, organization + "/audit", ORGANIZATION + "/audit");

    // Integration API, through a service principal linked to the organization.
    String subject = "conformance-client-" + suffix;
    ServicePrincipalLinkRunbook.run(
        "link",
        Map.of(
            "tenant_id",
            UUID.fromString(tenant),
            "issuer",
            TestIdentityProvider.ISSUER,
            "subject",
            subject));
    String bearer =
        identityProvider.tokenForServicePrincipal(subject, "projects:read tasks:read", Map.of());
    HttpProbe http = new HttpProbe(port);
    String integration = "/api/v1/organizations/" + tenant + "/projects";
    integration(http, bearer, integration, "/api/v1/organizations/{tenantId}/projects");
    integration(http, bearer, integration + "/" + withDescription, INTEGRATION_PROJECT);
    integration(
        http,
        bearer,
        integration + "/" + withDescription + "/tasks",
        INTEGRATION_PROJECT + "/tasks");
    integration(
        http,
        bearer,
        integration + "/" + withDescription + "/tasks/" + fullTask,
        INTEGRATION_PROJECT + "/tasks/{taskId}");

    assertThat(violations).as("responses that do not match the contract").isEmpty();
    assertThat(exercised)
        .as("routes with a JSON success response that the scenario did not reach")
        .containsAll(operationsWithJsonSuccess());
  }

  // ------------------------------------------------------------------------------ requests

  private JsonNode get(BrowserSession browser, String path, String template) {
    return check("GET", template, browser.get(path));
  }

  private JsonNode send(
      BrowserSession browser,
      String method,
      String path,
      String template,
      Map<String, String> headers,
      String body) {
    Map<String, String> all = new HashMap<>(csrf(browser));
    all.putAll(headers);
    return check(method, template, browser.send(method, path, all, body));
  }

  /** A purchase: its status says whether the result is known, so it is asserted too. */
  private JsonNode purchase(BrowserSession browser, String path, String method, int status) {
    Map<String, String> headers = new HashMap<>(csrf(browser));
    headers.put("Idempotency-Key", UUID.randomUUID().toString());
    HttpResponse<String> response =
        browser.send("POST", path, headers, "{\"plan\":\"PRO\",\"method\":\"" + method + "\"}");
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return check("POST", ORGANIZATION + "/payments", response);
  }

  private void integration(HttpProbe http, String bearer, String path, String template) {
    check("GET", template, http.getWithBearerToken(path, bearer));
  }

  // The single-resource read that also gives the version for a change: checked like any other.
  private String etag(BrowserSession browser, String path, String template) {
    HttpResponse<String> read = browser.get(path);
    check("GET", template, read);
    return read.headers().firstValue("ETag").orElseThrow();
  }

  private static Map<String, String> csrf(BrowserSession browser) {
    return browser
        .cookie(BrowserSession.CSRF_COOKIE)
        .map(token -> Map.of(BrowserSession.CSRF_HEADER, token))
        .orElse(Map.of());
  }

  private static String field(JsonNode body, String name) {
    return body.get(name).asString();
  }

  // ----------------------------------------------------------------------------- contract

  private JsonNode check(String method, String template, HttpResponse<String> response) {
    String operation = method + " " + template;
    assertThat(response.statusCode()).as(operation + " " + response.body()).isBetween(200, 299);
    Schema<?> schema = responseSchema(method, template, response.statusCode());
    JsonNode body = JSON.readTree(response.body());
    validate(body, schema, operation + " $", violations);
    exercised.add(operation);
    return body;
  }

  private Schema<?> responseSchema(String method, String template, int status) {
    PathItem path = CONTRACT.getPaths().get(template);
    assertThat(path).as("path %s in the contract", template).isNotNull();
    Operation operation = path.readOperationsMap().get(PathItem.HttpMethod.valueOf(method));
    ApiResponse response = operation.getResponses().get(Integer.toString(status));
    assertThat(response)
        .as("%s %s answers %d in the contract", method, template, status)
        .isNotNull();
    return response.getContent().get("application/json").getSchema();
  }

  private Set<String> operationsWithJsonSuccess() {
    Set<String> operations = new TreeSet<>();
    CONTRACT
        .getPaths()
        .forEach((template, path) ->
            path.readOperationsMap()
                .forEach((method, operation) ->
                    operation
                        .getResponses()
                        .forEach((status, response) -> {
                          Map<String, MediaType> content = response.getContent();
                          if (status.startsWith("2")
                              && content != null
                              && content.containsKey("application/json")) {
                            operations.add(method.name() + " " + template);
                          }
                        })));
    return operations;
  }

  // ---------------------------------------------------------------------------- validation

  // The subset of JSON Schema the contract uses: $ref, anyOf, type lists, required, properties
  // (and no undeclared ones), items, enum and the four string formats.
  private static void validate(JsonNode value, Schema<?> declared, String at, List<String> errors) {
    Schema<?> schema = resolve(declared);
    if (schema.getAnyOf() != null) {
      boolean matched =
          schema.getAnyOf().stream()
              .anyMatch(alternative -> {
                List<String> attempt = new ArrayList<>();
                validate(value, alternative, at, attempt);
                return attempt.isEmpty();
              });
      if (!matched) {
        errors.add(at + " matches no alternative of anyOf");
      }
      return;
    }
    Set<String> types = typesOf(schema);
    if (value.isNull()) {
      if (!types.contains("null")) {
        errors.add(at + " is null, which the contract does not allow");
      }
      return;
    }
    if (types.contains("object") || schema.getProperties() != null) {
      validateObject(value, schema, at, errors);
    } else if (types.contains("array")) {
      if (!value.isArray()) {
        errors.add(at + " is not an array");
        return;
      }
      for (int index = 0; index < value.size(); index++) {
        validate(value.get(index), schema.getItems(), at + "[" + index + "]", errors);
      }
    } else if (types.contains("string")) {
      validateString(value, schema, at, errors);
    } else if (types.contains("integer")) {
      if (!value.isIntegralNumber()) {
        errors.add(at + " is not an integer");
      }
    } else if (types.contains("boolean") && !value.isBoolean()) {
      errors.add(at + " is not a boolean");
    }
  }

  private static void validateObject(
      JsonNode value, Schema<?> schema, String at, List<String> errors) {
    if (!value.isObject()) {
      errors.add(at + " is not an object");
      return;
    }
    // The swagger model types the property map with a raw Schema.
    @SuppressWarnings("rawtypes")
    Map<String, Schema> properties = schema.getProperties();
    List<String> required = schema.getRequired() == null ? List.of() : schema.getRequired();
    for (String name : required) {
      if (!value.has(name)) {
        errors.add(at + "." + name + " is required and absent");
      }
    }
    for (String name : value.propertyNames()) {
      if (!properties.containsKey(name)) {
        errors.add(at + "." + name + " is not declared in the contract");
      } else {
        validate(value.get(name), properties.get(name), at + "." + name, errors);
      }
    }
  }

  private static void validateString(
      JsonNode value, Schema<?> schema, String at, List<String> errors) {
    if (!value.isString()) {
      errors.add(at + " is not a string");
      return;
    }
    String text = value.asString();
    if (schema.getEnum() != null && !schema.getEnum().contains(text)) {
      errors.add(at + " = " + text + " is outside its enum " + schema.getEnum());
    }
    String format = schema.getFormat();
    if (format == null) {
      return;
    }
    try {
      switch (format) {
        case "uuid" -> {
          if (!CANONICAL_UUID.matcher(text).matches()) {
            errors.add(at + " = " + text + " is not a canonical UUID");
          }
        }
        case "date-time" -> OffsetDateTime.parse(text);
        case "date" -> LocalDate.parse(text);
        case "email" -> {
          if (!text.contains("@")) {
            errors.add(at + " = " + text + " is not an e-mail address");
          }
        }
        case "uri" -> {
          if (!URI.create(text).isAbsolute()) {
            errors.add(at + " = " + text + " is not an absolute URI");
          }
        }
        default -> {}
      }
    } catch (RuntimeException invalid) {
      errors.add(at + " = " + text + " is not a valid " + format);
    }
  }

  private static Schema<?> resolve(Schema<?> schema) {
    if (schema.get$ref() == null) {
      return schema;
    }
    String name = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
    return CONTRACT.getComponents().getSchemas().get(name);
  }

  private static OpenAPI readContract() {
    try {
      return Yaml31.mapper()
          .readValue(RepositoryFiles.read("openapi/nexus-api.yaml"), OpenAPI.class);
    } catch (IOException unreadable) {
      throw new java.io.UncheckedIOException(unreadable);
    }
  }

  private static Set<String> typesOf(Schema<?> schema) {
    if (schema.getTypes() != null) {
      return schema.getTypes();
    }
    return schema.getType() == null ? Set.of() : Set.of(schema.getType());
  }
}
