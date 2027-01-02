package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A forma de transporte de todo cursor de paginação ({@code API-02}): estrita, limitada e amarrada.
 */
class OpaqueCursorTest {

  @Test
  void aCursorReturnsTheFieldsItWasIssuedWith() {
    String cursor = OpaqueCursor.encode("invitation", List.of("1700000000000000", "a-b_c.d"));

    assertThat(cursor).matches("[A-Za-z0-9_-]+").doesNotContain("=");
    assertThat(OpaqueCursor.decode(cursor, "invitation", 2))
        .contains(List.of("1700000000000000", "a-b_c.d"));
  }

  /** Outro tipo, ou outra quantidade de campos, não é o cursor desta lista. */
  @Test
  void aCursorIsBoundToItsKindAndShape() {
    String cursor = OpaqueCursor.encode("member-active", List.of("x"));

    assertThat(OpaqueCursor.decode(cursor, "member-revoked", 1)).isEmpty();
    assertThat(OpaqueCursor.decode(cursor, "member", 1)).isEmpty();
    assertThat(OpaqueCursor.decode(cursor, "member-active", 2)).isEmpty();
  }

  /**
   * Entrada não confiável: tudo o que não for o que encode produz é recusado, nunca interpretado.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not base64!",
        "%%%",
        "aW52aXRhdGlvbg",
        "aW52aXRhdGlvbjo",
        "aW52aXRhdGlvbjo6eA",
        "aW52aXRhdGlvbjphOmI6Yw",
        "aW52aXRhdGlvbjphIGI6Yw"
      })
  void anythingElseIsRefused(String cursor) {
    assertThat(OpaqueCursor.decode(cursor, "invitation", 2)).isEmpty();
  }

  @Test
  void anOversizedCursorIsRefusedBeforeDecoding() {
    String field = "a".repeat(64);
    String text = "invitation:" + field + ":" + field + ":" + field;
    String oversized =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(text.getBytes(StandardCharsets.US_ASCII));

    assertThat(oversized.length()).isGreaterThan(OpaqueCursor.MAX_LENGTH);
    assertThat(OpaqueCursor.decode(oversized, "invitation", 3)).isEmpty();
    assertThat(OpaqueCursor.decode(null, "invitation", 2)).isEmpty();
  }

  /** Um campo não pode levar o separador nem nada fora do alfabeto seguro. */
  @Test
  void encodingRefusesFieldsTheFormatReserves() {
    for (List<String> fields :
        List.of(List.of("a:b"), List.of(""), List.of("a b"), List.<String>of())) {
      assertThatThrownBy(() -> OpaqueCursor.encode("invitation", fields))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> OpaqueCursor.encode("Invitation", List.of("a")))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
