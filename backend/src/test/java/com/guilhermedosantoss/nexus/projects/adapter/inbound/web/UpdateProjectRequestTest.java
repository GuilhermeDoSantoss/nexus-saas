package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * O corpo de uma mudança de projeto como o conversor e o validador reais o leem (PRJ-03): um campo
 * deixado de fora, um enviado como {@code null} e um enviado com texto são três pedidos diferentes.
 */
class UpdateProjectRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Validator VALIDATOR =
      Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  void anOmittedFieldIsKept() {
    UpdateProjectRequest request = read("{\"name\":\"Novo\"}");

    assertThat(request.nameChange()).isEqualTo(FieldChange.to("Novo"));
    assertThat(request.descriptionChange()).isEqualTo(FieldChange.keep());
    assertThat(VALIDATOR.validate(request)).isEmpty();
  }

  @Test
  void aNullFieldAsksForRemoval() {
    UpdateProjectRequest request = read("{\"name\":null,\"description\":null}");

    assertThat(request.nameChange()).isEqualTo(FieldChange.to(null));
    assertThat(request.descriptionChange()).isEqualTo(FieldChange.to(null));
    assertThat(VALIDATOR.validate(request)).isEmpty();
  }

  @Test
  void anEmptyBodyAndUnknownFieldsChangeNothing() {
    UpdateProjectRequest request = read("{\"status\":\"ARCHIVED\",\"version\":9}");

    assertThat(request.nameChange()).isEqualTo(FieldChange.keep());
    assertThat(request.descriptionChange()).isEqualTo(FieldChange.keep());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":42}",
        "{\"name\":{}}",
        "{\"description\":[]}",
        "{\"description\":true}"
      })
  void anotherJsonTypeFailsValidation(String body) {
    assertThat(VALIDATOR.validate(read(body))).hasSize(1);
  }

  @Test
  void textBeyondTheRawBoundsOfCreationFailsValidation() {
    assertThat(VALIDATOR.validate(read("{\"name\":\"" + "n".repeat(601) + "\"}"))).hasSize(1);
    assertThat(VALIDATOR.validate(read("{\"description\":\"" + "d".repeat(8001) + "\"}")))
        .hasSize(1);
    assertThat(VALIDATOR.validate(read("{\"name\":\"" + "n".repeat(600) + "\"}"))).isEmpty();
  }

  private static UpdateProjectRequest read(String body) {
    return JSON.readValue(body, UpdateProjectRequest.class);
  }
}
