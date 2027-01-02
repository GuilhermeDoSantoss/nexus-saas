package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;

/** O endereço de saída do provedor nomeia o cliente e o endereço de retorno, nunca um token. */
class IdentityProviderLogoutTest {

  @Test
  void theAddressCarriesTheClientAndTheReturnAddressOnly() {
    IdentityProviderLogout logout =
        IdentityProviderLogout.of(
            URI.create("http://localhost:8081/realms/nexus/protocol/openid-connect/logout"),
            "nexus-bff",
            "http://localhost:8080/");

    assertThat(logout.url().toString())
        .isEqualTo(
            "http://localhost:8081/realms/nexus/protocol/openid-connect/logout"
                + "?client_id=nexus-bff&post_logout_redirect_uri=http://localhost:8080/")
        .doesNotContain("id_token_hint");
  }

  @Test
  void valuesAreEncoded() {
    IdentityProviderLogout logout =
        IdentityProviderLogout.of(
            URI.create("https://idp.example/logout"), "client one", "https://app.example/a b");

    assertThat(logout.url().getRawQuery())
        .isEqualTo("client_id=client%20one&post_logout_redirect_uri=https://app.example/a%20b");
  }
}
