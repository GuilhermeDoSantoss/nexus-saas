package com.guilhermedosantoss.nexus.access.adapter.config;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração da entrada pelo navegador, pelo backend-for-frontend ({@code IAM-02}, {@code
 * nexus.security.browser-login}).
 *
 * <p>Todo endpoint é explícito, em vez de descoberto nos metadados do provedor durante a subida,
 * por duas razões. O navegador e o backend alcançam o provedor de identidade em endereços
 * diferentes (a URL pública nos redirecionamentos, a rede interna na troca do token), o que a
 * descoberta não sabe expressar. E a subida não pode depender de o provedor estar no ar: a queda
 * dele degrada a entrada, não para a aplicação.
 *
 * <p>Invariantes, conferidas na subida para uma implantação errada falhar ali, e não numa entrada:
 * toda URI é http(s) absoluta e não leva query nem fragmento (o framework acrescenta os próprios
 * parâmetros); os limites de tempo são positivos e limitados, porque uma troca de token prende uma
 * thread de requisição enquanto espera.
 *
 * @param clientId o cliente confidencial registrado para o BFF
 * @param clientSecret o segredo dele; nunca é registrado nem devolvido (ver {@link #toString()})
 * @param issuerUri o {@code iss} que todo ID token tem de levar; é também o emissor da identidade
 * @param authorizationUri para onde o navegador é enviado para entrar (endereço público)
 * @param tokenUri onde o backend troca o código (endereço interno)
 * @param endSessionUri o endpoint de saída do provedor, oferecido ao navegador depois da saída
 *     local
 * @param applicationBaseUrl URL pública desta aplicação, usada nos redirect URIs para eles nunca
 *     dependerem do cabeçalho {@code Host} de uma requisição
 * @param connectTimeout limite para conectar ao endpoint de token
 * @param readTimeout limite de espera pela resposta do token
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

  /** O redirect URI registrado no provedor para o registro dado. */
  String redirectUri(String registrationId) {
    return withoutTrailingSlash(applicationBaseUrl) + "/login/oauth2/code/" + registrationId;
  }

  /** Para onde o provedor devolve o navegador depois da própria saída: a raiz da aplicação. */
  String postLogoutRedirectUri() {
    return withoutTrailingSlash(applicationBaseUrl) + "/";
  }

  /**
   * O segredo do cliente nunca pode chegar a uma linha de log, a uma página do actuator ou a uma
   * mensagem de erro.
   */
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
