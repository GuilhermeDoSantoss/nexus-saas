package com.guilhermedosantoss.nexus.bootstrap.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.AcceptInvitationRequest;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.ChangeMemberRoleRequest;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.CreateInvitationRequest;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.CreateOrganizationRequest;
import com.guilhermedosantoss.nexus.organizations.adapter.inbound.web.UpdateOrganizationSettingsRequest;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.payments.adapter.inbound.web.CreatePaymentRequest;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.CreateProjectRequest;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.CreateTaskRequest;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.UpdateProjectRequest;
import com.guilhermedosantoss.nexus.projects.adapter.inbound.web.UpdateTaskRequest;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import io.swagger.v3.core.util.Yaml31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Todo exemplo do contrato OpenAPI (API-03) é um que a API aceitaria ou poderia responder, e nenhum
 * parece um segredo.
 *
 * <ul>
 *   <li>Cada corpo de requisição é remontado com os exemplos das propriedades do esquema dele, lido
 *       pelo Jackson 3 no DTO real, exatamente como a aplicação o lê, e validado pelo Bean
 *       Validation e pelos objetos de valor do próprio domínio. Um exemplo que a API recusaria
 *       falha aqui.
 *   <li>Cada exemplo de sucesso só nomeia campos que o esquema dele declara, em toda profundidade,
 *       então o exemplo não pode se afastar da resposta que ilustra.
 *   <li>Nenhum exemplo de texto é um e-mail fora de {@code example.com}, nem um valor longo e opaco
 *       que um detector de segredos classificaria como credencial (a causa do INC-02).
 * </ul>
 */
class OpenApiExamplesConformanceTest {

  private static final String CONTRACT = "openapi/nexus-api.yaml";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Validator VALIDATOR =
      Validation.buildDefaultValidatorFactory().getValidator();
  private static final Pattern OPAQUE = Pattern.compile("[A-Za-z0-9_\\-]{32,}");
  private static final Pattern CANONICAL_UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  private static final Map<String, Class<?>> REQUESTS =
      Map.of(
          "CreateOrganizationRequest", CreateOrganizationRequest.class,
          "UpdateOrganizationSettingsRequest", UpdateOrganizationSettingsRequest.class,
          "CreateInvitationRequest", CreateInvitationRequest.class,
          "AcceptInvitationRequest", AcceptInvitationRequest.class,
          "ChangeMemberRoleRequest", ChangeMemberRoleRequest.class,
          "CreateProjectRequest", CreateProjectRequest.class,
          "UpdateProjectRequest", UpdateProjectRequest.class,
          "CreateTaskRequest", CreateTaskRequest.class,
          "UpdateTaskRequest", UpdateTaskRequest.class,
          "CreatePaymentRequest", CreatePaymentRequest.class);

  @Test
  @SuppressWarnings("rawtypes")
  void everyRequestExamplePassesBeanValidationAndTheDomain() throws IOException {
    OpenAPI contract = contract();
    Map<String, Schema> schemas = contract.getComponents().getSchemas();
    assertThat(schemas.keySet()).containsAll(REQUESTS.keySet());

    for (Map.Entry<String, Class<?>> request : REQUESTS.entrySet()) {
      Map<String, Object> body = example(schemas.get(request.getKey()));
      assertThat(body).as(request.getKey() + " has examples").isNotEmpty();
      Object dto = JSON.readValue(JSON.writeValueAsString(body), request.getValue());
      assertThat(VALIDATOR.validate(dto)).as(request.getKey() + " " + body).isEmpty();
      assertThatCode(() -> domain(request.getKey(), body))
          .as(request.getKey())
          .doesNotThrowAnyException();
    }
  }

  @Test
  void everySuccessExampleNamesOnlyDeclaredFields() throws IOException {
    OpenAPI contract = contract();
    List<String> defects = new ArrayList<>();
    contract
        .getPaths()
        .forEach((path, item) ->
            item.readOperationsMap()
                .forEach((method, operation) ->
                    operation
                        .getResponses()
                        .forEach((status, response) -> {
                          if (!status.startsWith("2") || response.getContent() == null) {
                            return;
                          }
                          MediaType media = response.getContent().get("application/json");
                          if (media == null || media.getExample() == null) {
                            return;
                          }
                          compare(
                              method + " " + path + " " + status,
                              JSON.convertValue(media.getExample(), Object.class),
                              media.getSchema(),
                              contract,
                              defects);
                        })));
    assertThat(defects).isEmpty();
  }

  @Test
  void noExampleLooksLikeASecretOrARealAddress() {
    List<String> defects = new ArrayList<>();
    Matcher.strings(RepositoryFiles.read(CONTRACT))
        .forEach(value -> {
          if (value.contains("@") && !value.endsWith("@example.com")) {
            defects.add("address outside example.com: " + value);
          }
          if (OPAQUE.matcher(value).matches() && !CANONICAL_UUID.matcher(value).matches()) {
            defects.add("opaque value a secret scanner would flag: " + value.length() + " chars");
          }
        });
    assertThat(defects).isEmpty();
  }

  /** Um exemplo mostra um caminho como seria respondido, nunca o modelo da rota. */
  @Test
  void noExampleInstanceKeepsAnIdentifierOfTheTemplate() {
    assertThat(RepositoryFiles.read(CONTRACT).lines())
        .filteredOn(line -> line.strip().startsWith("instance: "))
        .isNotEmpty()
        .noneMatch(line -> line.contains("{"));
  }

  // As conferências do próprio domínio para os campos que as têm, aplicadas aos valores de exemplo.
  private static void domain(String request, Map<String, Object> body) {
    switch (request) {
      case "CreateOrganizationRequest" -> {
        OrganizationName.of(text(body, "name"));
        OrganizationSlug.of(text(body, "slug"));
      }
      case "UpdateOrganizationSettingsRequest" -> OrganizationName.of(text(body, "name"));
      case "CreateInvitationRequest" -> {
        InvitationEmail.of(text(body, "email"));
        MembershipRole.parse(text(body, "role"));
      }
      case "ChangeMemberRoleRequest" -> MembershipRole.parse(text(body, "role"));
      case "CreateProjectRequest", "UpdateProjectRequest" -> {
        ProjectName.of(text(body, "name"));
        ProjectDescription.of(text(body, "description"));
      }
      case "CreateTaskRequest" -> {
        TaskTitle.of(text(body, "title"));
        TaskDescription.of(text(body, "description"));
        assertThat(text(body, "assigneeId")).matches(CANONICAL_UUID);
        LocalDate.parse(text(body, "dueDate"));
      }
      case "UpdateTaskRequest" -> {
        TaskTitle.of(text(body, "title"));
        TaskStatus.valueOf(text(body, "status"));
        assertThat(text(body, "assigneeId")).matches(CANONICAL_UUID);
        LocalDate.parse(text(body, "dueDate"));
      }
      case "CreatePaymentRequest" -> {
        PaidPlan.valueOf(text(body, "plan"));
        PaymentMethod.valueOf(text(body, "method"));
      }
      default -> {
        // AcceptInvitationRequest: um token opaco, que só a consulta no banco julga.
      }
    }
  }

  private static String text(Map<String, Object> body, String field) {
    Object value = body.get(field);
    return value == null ? null : value.toString();
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static Map<String, Object> example(Schema schema) {
    Map<String, Object> body = new LinkedHashMap<>();
    Map<String, Schema> properties = schema.getProperties();
    if (properties != null) {
      properties.forEach((name, property) -> {
        if (property.getExample() != null) {
          body.put(name, property.getExample());
        }
      });
    }
    return body;
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void compare(
      String where, Object value, Schema schema, OpenAPI contract, List<String> defects) {
    Schema resolved = resolve(schema, contract);
    if (resolved == null) {
      return;
    }
    if (value instanceof Map<?, ?> object) {
      Map<String, Schema> properties = resolved.getProperties();
      if (properties == null) {
        return;
      }
      object.forEach((key, child) -> {
        if (!properties.containsKey(key)) {
          defects.add(where + ": field '" + key + "' not in the schema");
        } else {
          compare(where + "." + key, child, properties.get(key), contract, defects);
        }
      });
    } else if (value instanceof List<?> list && resolved.getItems() != null) {
      list.forEach(item -> compare(where + "[]", item, resolved.getItems(), contract, defects));
    }
  }

  @SuppressWarnings("rawtypes")
  private static Schema resolve(Schema schema, OpenAPI contract) {
    if (schema == null || schema.get$ref() == null) {
      return schema;
    }
    String name = schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1);
    return contract.getComponents().getSchemas().get(name);
  }

  private static OpenAPI contract() throws IOException {
    return Yaml31.mapper().readValue(RepositoryFiles.read(CONTRACT), OpenAPI.class);
  }

  /** Os textos do contrato YAML que são linhas de exemplo ou de valor. */
  private static final class Matcher {

    private static final Pattern SCALAR =
        Pattern.compile("(?m)^\\s*(?:-\\s+)?[A-Za-z_]+:\\s+\"?([^\"\\n{\\[]+?)\"?\\s*$");

    static List<String> strings(String yaml) {
      List<String> values = new ArrayList<>();
      java.util.regex.Matcher matcher = SCALAR.matcher(yaml);
      while (matcher.find()) {
        values.add(matcher.group(1).strip());
      }
      return values;
    }
  }
}
