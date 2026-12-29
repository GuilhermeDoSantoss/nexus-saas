package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import org.junit.jupiter.api.Test;

/** The fingerprint identifies the organization a request would create, whatever its spelling. */
class ProvisioningFingerprintTest {

  /** Two requests that create the same organization share a fingerprint; any change breaks it. */
  @Test
  void theFingerprintIsTheNormalizedCommand() {
    RequestFingerprint original = fingerprint("Acme  Ltda", "acme");

    assertThat(fingerprint(" Acme Ltda ", "ACME")).isEqualTo(original);
    assertThat(fingerprint("Acme S.A.", "acme")).isNotEqualTo(original);
    assertThat(fingerprint("Acme Ltda", "acme-br")).isNotEqualTo(original);
  }

  /** The line separator keeps name and slug apart: shifting text between them changes the hash. */
  @Test
  void movingTextBetweenSlugAndNameChangesTheFingerprint() {
    assertThat(fingerprint("b c", "aaa")).isNotEqualTo(fingerprint("c", "aaa-b"));
  }

  /**
   * The hash of the requests already stored, computed outside this code ({@code sha256sum} of
   * {@code organization.create:v1}, the slug and the name, one per line). A change here means that
   * a client repeating an old request would be told that it reused its key.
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
