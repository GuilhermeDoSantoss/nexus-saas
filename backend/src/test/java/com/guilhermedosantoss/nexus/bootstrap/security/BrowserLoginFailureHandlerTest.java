package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.RemoteKeySourceException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.web.client.ResourceAccessException;

/**
 * Um login que falhou é uma recusa (401), a menos que o provedor de identidade não tenha podido ser
 * alcançado (503): a pessoa não fez nada de errado e pode repetir ({@code IAM-02}).
 */
class BrowserLoginFailureHandlerTest {

  @Test
  void aTokenExchangeThatTimedOutIsAnOutage() {
    OAuth2AuthenticationException failure =
        failure(new ResourceAccessException("I/O error", new SocketTimeoutException("read")));

    assertThat(BrowserLoginFailureHandler.providerUnreachable(failure)).isTrue();
  }

  @Test
  void signingKeysThatCouldNotBeFetchedAreAnOutage() {
    assertThat(
            BrowserLoginFailureHandler.providerUnreachable(
                failure(new RemoteKeySourceException("unavailable", null))))
        .isTrue();
  }

  @Test
  void aProviderThatAnsweredAndRefusedIsARefusal() {
    OAuth2AuthenticationException refused =
        new OAuth2AuthenticationException(new OAuth2Error("invalid_grant"));

    assertThat(BrowserLoginFailureHandler.providerUnreachable(refused)).isFalse();
    assertThat(
            BrowserLoginFailureHandler.providerUnreachable(
                failure(new IllegalArgumentException("invalid nonce"))))
        .isFalse();
  }

  private static OAuth2AuthenticationException failure(Throwable cause) {
    return new OAuth2AuthenticationException(new OAuth2Error("invalid_token_response"), cause);
  }
}
