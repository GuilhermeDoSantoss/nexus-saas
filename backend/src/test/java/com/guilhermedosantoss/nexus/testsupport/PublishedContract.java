package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.core.util.Yaml31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * O contrato OpenAPI publicado, para conferir contra ele uma resposta verdadeira: uma que torna um
 * campo nulo, renomeia outro ou emite um valor fora do enum sem atualizar o contrato aparece aqui.
 */
public final class PublishedContract {

  private static final Pattern CANONICAL_UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

  private static final OpenAPI CONTRACT = readContract();

  private PublishedContract() {}

  /** O que nesta resposta não é o que o contrato diz; vazio quando ela o cumpre. */
  public static List<String> violationsOf(
      String method, String template, int status, JsonNode body) {
    List<String> violations = new ArrayList<>();
    Schema<?> schema = responseSchema(method, template, status);
    validate(body, schema, method + " " + template + " $", violations);
    return violations;
  }

  /** As operações do contrato que respondem um sucesso com corpo JSON. */
  public static Set<String> operationsWithJsonSuccess() {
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

  private static Schema<?> responseSchema(String method, String template, int status) {
    PathItem path = CONTRACT.getPaths().get(template);
    assertThat(path).as("path %s in the contract", template).isNotNull();
    Operation operation = path.readOperationsMap().get(PathItem.HttpMethod.valueOf(method));
    ApiResponse response = operation.getResponses().get(Integer.toString(status));
    assertThat(response)
        .as("%s %s answers %d in the contract", method, template, status)
        .isNotNull();
    return response.getContent().get("application/json").getSchema();
  }

  // O subconjunto de JSON Schema que o contrato usa: $ref, anyOf, listas de tipos, required,
  // properties (e nenhuma não declarada), items, enum e os quatro formatos de texto.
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
    // O modelo do swagger tipa o mapa de propriedades com um Schema sem parâmetro.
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
