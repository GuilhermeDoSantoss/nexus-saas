package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import org.junit.jupiter.api.Test;

/**
 * A impressão digital identifica a organização que um pedido criaria, seja qual for a grafia dele.
 */
class ProvisioningFingerprintTest {

  /**
   * Dois pedidos que criam a mesma organização têm a mesma impressão digital; qualquer mudança a
   * quebra.
   */
  @Test
  void theFingerprintIsTheNormalizedCommand() {
    RequestFingerprint original = fingerprint("Acme  Ltda", "acme");

    assertThat(fingerprint(" Acme Ltda ", "ACME")).isEqualTo(original);
    assertThat(fingerprint("Acme S.A.", "acme")).isNotEqualTo(original);
    assertThat(fingerprint("Acme Ltda", "acme-br")).isNotEqualTo(original);
  }

  /**
   * O separador de linha mantém nome e slug apartados: passar texto de um para o outro muda o hash.
   */
  @Test
  void movingTextBetweenSlugAndNameChangesTheFingerprint() {
    assertThat(fingerprint("b c", "aaa")).isNotEqualTo(fingerprint("c", "aaa-b"));
  }

  /**
   * O hash dos pedidos já gravados, calculado fora deste código ({@code sha256sum} de {@code
   * organization.create:v1}, do slug e do nome, um por linha). Uma mudança aqui significa que se
   * diria a um cliente que repete um pedido antigo que ele reutilizou a chave dele.
   */
  @Test
  void theCanonicalFormOfTheStoredRequestsDoesNotChange() {
    assertThat(fingerprint("Acme Ltda", "acme").value())
        .isEqualTo("f5857f986aad7072e40c91333ec422b9ab9dccb2887005633a5891dd0bf5fe49");
  }

  private static RequestFingerprint fingerprint(String name, String slug) {
    return ProvisioningFingerprint.of(OrganizationName.of(name), OrganizationSlug.of(slug));
  }
}
