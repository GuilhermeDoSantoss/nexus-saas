package com.guilhermedosantoss.nexus.shared.domain.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O formato de um código de erro é contrato público, então os dois lados da regra são fixados aqui.
 */
class ErrorCodeTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "projects.quota_exceeded",
        "auth.invalid_token",
        "payments.pix.qr_code_expired",
        "request.rejected",
        "a1.b2_c3"
      })
  void acceptsDotSeparatedLowercaseSnakeCase(String value) {
    assertThat(ErrorCode.of(value).value()).isEqualTo(value);
    assertThat(ErrorCode.of(value)).hasToString(value);
  }

  /**
   * Tudo o que poderia quebrar uma linha de log, um rótulo de métrica ou o switch de um cliente é
   * recusado: um segmento só, maiúsculas, separadores que não sejam ponto e sublinhado, espaço em
   * branco.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "quota_exceeded",
        "Projects.quota_exceeded",
        "projects.QuotaExceeded",
        "projects..quota",
        ".projects.quota",
        "projects.quota.",
        "projects.quota-exceeded",
        "projects.quota exceeded",
        "projects._quota",
        "projects.quota_",
        "1projects.quota",
        "projects.quota\n"
      })
  void rejectsAnythingElse(String value) {
    assertThatIllegalArgumentException().isThrownBy(() -> ErrorCode.of(value));
  }

  @Test
  void rejectsCodeLongerThanTheLimit() {
    String tooLong = "context." + "a".repeat(80);

    assertThatIllegalArgumentException().isThrownBy(() -> ErrorCode.of(tooLong));
  }

  @Test
  void rejectsNull() {
    assertThatNullPointerException().isThrownBy(() -> ErrorCode.of(null));
  }
}
