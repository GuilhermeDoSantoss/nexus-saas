package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.usecase.StaleOrganizationVersionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The organization version as an entity tag ({@code ORG-03}): a strong quoted number round-trips;
 * anything else cannot match under the strong comparison of {@code If-Match} and is a failed
 * precondition, never "any version".
 */
class OrganizationVersionTagTest {

  @Test
  void aVersionRoundTripsAsAStrongTag() {
    assertThat(OrganizationVersionTag.of(0)).isEqualTo("\"0\"");
    assertThat(OrganizationVersionTag.expectedVersion(OrganizationVersionTag.of(42))).isEqualTo(42);
    assertThat(OrganizationVersionTag.expectedVersion(" \"7\" ")).isEqualTo(7);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "*",
        "W/\"3\"",
        "3",
        "\"3\", \"4\"",
        "\"-1\"",
        "\"abc\"",
        "\"\"",
        "",
        "\"1234567890123456789\""
      })
  void anythingElseIsAFailedPrecondition(String ifMatch) {
    assertThatThrownBy(() -> OrganizationVersionTag.expectedVersion(ifMatch))
        .isInstanceOf(StaleOrganizationVersionException.class)
        .hasFieldOrPropertyWithValue("code", StaleOrganizationVersionException.CODE);
  }
}
