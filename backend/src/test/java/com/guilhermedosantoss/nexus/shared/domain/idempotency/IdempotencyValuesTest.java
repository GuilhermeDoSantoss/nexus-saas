package com.guilhermedosantoss.nexus.shared.domain.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A chave identifica uma tentativa sem levar texto; a impressão digital identifica o conteúdo dela.
 */
class IdempotencyValuesTest {

  @Test
  void aUuidIsAnAcceptableKeyAndItsTextNeverLeaksThroughToString() {
    String uuid = UUID.randomUUID().toString();
    IdempotencyKey key = IdempotencyKey.of(uuid);

    assertThat(key.value()).isEqualTo(uuid);
    assertThat(key.toString()).doesNotContain(uuid);
    assertThat(key).isEqualTo(IdempotencyKey.of(uuid));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "short-key-123",
        "alice@example.com-1234567890",
        "key with spaces 1234567890",
        "chave-com-acentuação-123456"
      })
  void anythingElseIsRefusedAsInvalidInput(String text) {
    assertThatThrownBy(() -> IdempotencyKey.of(text))
        .isInstanceOf(InvalidIdempotencyKeyException.class)
        .hasMessageNotContaining(text.isEmpty() ? "\u0000" : text);
    assertThatThrownBy(() -> IdempotencyKey.of("k".repeat(129)))
        .isInstanceOf(InvalidIdempotencyKeyException.class);
    assertThatThrownBy(() -> IdempotencyKey.of(null))
        .isInstanceOf(InvalidIdempotencyKeyException.class);
  }

  /** O tipo do pedido, cada campo e a ordem deles fazem parte do que é comparado. */
  @Test
  void aFingerprintChangesWithTheFormEachFieldAndTheirOrder() {
    RequestFingerprint original = RequestFingerprint.of("thing.create:v1", "a", "b");

    assertThat(original.value()).matches("[0-9a-f]{64}");
    assertThat(RequestFingerprint.of("thing.create:v1", "a", "b")).isEqualTo(original);
    assertThat(RequestFingerprint.of("thing.create:v2", "a", "b")).isNotEqualTo(original);
    assertThat(RequestFingerprint.of("thing.create:v1", "b", "a")).isNotEqualTo(original);
    assertThat(RequestFingerprint.of("thing.create:v1", "ab")).isNotEqualTo(original);
    assertThat(RequestFingerprint.of("thing.create:v1", "a")).isNotEqualTo(original);
  }

  /** Um campo com o separador poderia ser lido como dois, e dois pedidos dividiriam um hash. */
  @Test
  void aFieldThatContainsTheSeparatorIsRefused() {
    assertThatThrownBy(() -> RequestFingerprint.of("thing.create:v1", "a\nb"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> RequestFingerprint.of("thing.create:v1\na", "b"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "abc", "F5857F986AAD7072E40C91333EC422B9AB9DCCB2887005633A5891DD0BF5FE49"})
  void aStoredFingerprintIsALowerCaseSha256(String other) {
    assertThatThrownBy(() -> new RequestFingerprint(other))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
