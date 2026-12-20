package com.guilhermedosantoss.nexus.shared.domain.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The format of an error code is public contract, so both sides of the rule are pinned here. */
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
   * Everything that could break a log line, a metric label or a client's switch statement is
   * refused: a single segment, uppercase, separators other than dot and underscore, whitespace.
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
