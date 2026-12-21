package com.guilhermedosantoss.nexus.organizations.adapter.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A deployment without a trusted issuer fails at startup, not at the first login. */
class TrustedIdentityIssuerSettingsTest {

  @Test
  void trustsOnlyTheConfiguredIssuersComparedExactly() {
    TrustedIdentityIssuerSettings settings =
        new TrustedIdentityIssuerSettings(List.of("https://identity.example/realms/nexus"));

    assertThat(settings.trusts("https://identity.example/realms/nexus")).isTrue();
    assertThat(settings.trusts("https://identity.example/realms/nexus/")).isFalse();
    assertThat(settings.trusts("https://IDENTITY.example/realms/nexus")).isFalse();
    assertThat(settings.trusts("https://identity.example/realms/other")).isFalse();
  }

  @Test
  void refusesAnEmptyConfiguration() {
    assertThatThrownBy(() -> new TrustedIdentityIssuerSettings(List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TrustedIdentityIssuerSettings(List.of(" ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TrustedIdentityIssuerSettings(null))
        .isInstanceOf(NullPointerException.class);
  }
}
