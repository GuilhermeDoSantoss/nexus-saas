package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import java.net.URI;
import java.util.Objects;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * The identity provider's logout address offered to the browser after a local logout ({@code
 * IAM-02}).
 *
 * <p>Logging out of the application ends the local session only. The provider keeps its own session
 * (single sign-on), and ending it is a browser navigation to this address, which the provider may
 * confirm with the user. The application never claims to have done it.
 *
 * <p>The address carries {@code client_id} and {@code post_logout_redirect_uri} and deliberately no
 * {@code id_token_hint}: a token in a URL ends up in the browser history, in proxy logs and in the
 * {@code Referer} header. The provider validates the return address against the client's registered
 * list using {@code client_id} alone.
 *
 * @param url the complete logout address, with its query parameters already encoded
 */
public record IdentityProviderLogout(URI url) {

  public IdentityProviderLogout {
    Objects.requireNonNull(url, "url");
  }

  /** Builds the address from the provider's end-session endpoint and the client's settings. */
  public static IdentityProviderLogout of(
      URI endSessionUri, String clientId, String postLogoutRedirectUri) {
    URI url =
        UriComponentsBuilder.fromUri(endSessionUri)
            .queryParam("client_id", clientId)
            .queryParam("post_logout_redirect_uri", postLogoutRedirectUri)
            .encode()
            .build()
            .toUri();
    return new IdentityProviderLogout(url);
  }
}
