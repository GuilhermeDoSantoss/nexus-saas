package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The key identifies an attempt without carrying text; the fingerprint identifies the command. */
class ProvisioningValuesTest {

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

  /** Two requests that create the same organization share a fingerprint; any change breaks it. */
  @Test
  void theFingerprintIsTheNormalizedCommand() {
    ProvisioningFingerprint original =
        ProvisioningFingerprint.of(OrganizationName.of("Acme  Ltda"), OrganizationSlug.of("acme"));

    assertThat(original.value()).matches("[0-9a-f]{64}");
    assertThat(
            ProvisioningFingerprint.of(
                OrganizationName.of(" Acme Ltda "), OrganizationSlug.of("ACME")))
        .isEqualTo(original);
    assertThat(
            ProvisioningFingerprint.of(
                OrganizationName.of("Acme S.A."), OrganizationSlug.of("acme")))
        .isNotEqualTo(original);
    assertThat(
            ProvisioningFingerprint.of(
                OrganizationName.of("Acme Ltda"), OrganizationSlug.of("acme-br")))
        .isNotEqualTo(original);
  }

  /** The line separator keeps name and slug apart: shifting text between them changes the hash. */
  @Test
  void movingTextBetweenSlugAndNameChangesTheFingerprint() {
    assertThat(ProvisioningFingerprint.of(OrganizationName.of("b c"), OrganizationSlug.of("aaa")))
        .isNotEqualTo(
            ProvisioningFingerprint.of(OrganizationName.of("c"), OrganizationSlug.of("aaa-b")));
  }
}
