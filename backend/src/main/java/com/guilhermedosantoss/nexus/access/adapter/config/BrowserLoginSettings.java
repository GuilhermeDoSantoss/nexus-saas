package com.guilhermedosantoss.nexus.access.adapter.config;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the browser login through the backend-for-frontend ({@code IAM-02}, {@code
 * nexus.security.browser-login}).
 *
 * <p>Every endpoint is explicit instead of discovered from the provider's metadata at startup, for
 * two reasons. The browser and the backend reach the identity provider at different addresses (the
 * public URL for redirects, the internal network for the token exchange), which discovery cannot
 * express. And startup must not depend on the provider being up: its outage degrades login, it does
 * not stop the application.
 *
 * <p>Invariants, checked at startup so a wrong deployment fails instead of a login: every URI is
 * absolute http(s) and carries no query or fragment (the framework appends its own parameters); the
 * timeouts are positive and bounded, because a token exchange holds a request thread while it
 * waits.
 *
 * @param clientId the confidential client registered for the BFF
 * @param clientSecret its secret; never logged, never returned (see {@link #toString()})
 * @param issuerUri the {@code iss} every ID token must carry, also the identity's issuer
 * @param authorizationUri where the browser is sent to sign in (public address)
 * @param tokenUri where the backend exchanges the code (internal address)
 * @param endSessionUri the provider's logout endpoint, offered to the browser after a local logout
 * @param applicationBaseUrl public base URL of this application, used for the redirect URIs so they
 *     never depend on the {@code Host} header of a request
 * @param connectTimeout bound on connecting to the token endpoint
 * @param readTimeout bound on waiting for the token response
 */
@ConfigurationProperties("nexus.security.browser-login")
record BrowserLoginSettings(
    String clientId,
    String clientSecret,
    URI issuerUri,
    URI authorizationUri,
    URI tokenUri,
    URI endSessionUri,
    URI applicationBaseUrl,
    Duration connectTimeout,
    Duration readTimeout) {

  private static final Duration MAXIMUM_TIMEOUT = Duration.ofSeconds(30);

  BrowserLoginSettings {
    requireText(clientId, "client-id");
    requireText(clientSecret, "client-secret");
    requireEndpoint(issuerUri, "issuer-uri");
    requireEndpoint(authorizationUri, "authorization-uri");
    requireEndpoint(tokenUri, "token-uri");
    requireEndpoint(endSessionUri, "end-session-uri");
    requireEndpoint(applicationBaseUrl, "application-base-url");
    requireTimeout(connectTimeout, "connect-timeout");
    requireTimeout(readTimeout, "read-timeout");
  }

  /** The redirect URI registered at the provider for the given registration. */
  String redirectUri(String registrationId) {
    return withoutTrailingSlash(applicationBaseUrl) + "/login/oauth2/code/" + registrationId;
  }

  /** Where the provider sends the browser back after its own logout: the application's root. */
  String postLogoutRedirectUri() {
    return withoutTrailingSlash(applicationBaseUrl) + "/";
  }

  /** The client secret must never reach a log line, an actuator page or an error message. */
  @Override
  public String toString() {
    return "BrowserLoginSettings[clientId=%s, clientSecret=<redacted>, issuerUri=%s]"
        .formatted(clientId, issuerUri);
  }

  private static String withoutTrailingSlash(URI uri) {
    String value = uri.toString();
    return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
  }

  private static void requireText(String value, String property) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(property(property) + " must be set");
    }
  }

  private static void requireEndpoint(URI uri, String property) {
    Objects.requireNonNull(uri, property(property));
    boolean http = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
    if (!http || uri.getHost() == null || uri.getRawQuery() != null || uri.getFragment() != null) {
      throw new IllegalArgumentException(
          property(property) + " must be an absolute http(s) URL without query or fragment");
    }
  }

  private static void requireTimeout(Duration timeout, String property) {
    Objects.requireNonNull(timeout, property(property));
    if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAXIMUM_TIMEOUT) > 0) {
      throw new IllegalArgumentException(property(property) + " must be between 0 and 30s");
    }
  }

  private static String property(String name) {
    return "nexus.security.browser-login." + name;
  }
}
