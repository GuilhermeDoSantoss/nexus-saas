package com.guilhermedosantoss.nexus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Um navegador, até onde o backend-for-frontend consegue perceber: guarda os cookies que a
 * aplicação define, os envia de volta, nunca segue um redirecionamento sozinho e faz o papel da
 * página de entrada do provedor de identidade por {@link TestIdentityProvider} (testes da {@code
 * IAM-02}).
 *
 * <p>Os cookies são tratados à mão, e não com um {@code CookieManager}, para os testes poderem
 * conferir todo atributo de todo cabeçalho {@code Set-Cookie} ({@code HttpOnly}, {@code Secure},
 * {@code SameSite}) e reapresentar um cookie velho de propósito. O pote de cookies ignora {@code
 * Secure} e {@code Path}, como um navegador que fala com {@code http://localhost} na aplicação
 * inteira.
 */
public final class BrowserSession {

  /** URL pública com que a aplicação é configurada nos testes de integração; nunca é resolvida. */
  public static final String PUBLIC_BASE_URL = "http://app.test.invalid";

  public static final String SESSION_COOKIE = "NEXUS_SESSION";
  public static final String CSRF_COOKIE = "XSRF-TOKEN";
  public static final String CSRF_HEADER = "X-XSRF-TOKEN";
  public static final String LOGIN_PATH = "/oauth2/authorization/keycloak";
  public static final String CALLBACK_PATH = "/login/oauth2/code/keycloak";
  public static final String SESSION_PATH = "/app/api/v1/session";
  public static final String LOGOUT_PATH = "/app/logout";

  /** Onde termina uma entrada que deu certo: a página inicial da interface. */
  public static final String HOME_PATH = "/home";

  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final HttpClient client =
      HttpClient.newBuilder()
          .connectTimeout(TIMEOUT)
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
  private final int port;
  private final String baseUri;
  private final Map<String, String> cookies = new LinkedHashMap<>();
  private final Map<String, String> lastSetCookieHeaders = new HashMap<>();

  public BrowserSession(int port) {
    this.port = port;
    this.baseUri = "http://127.0.0.1:" + port;
  }

  public int port() {
    return port;
  }

  /** Inicia um login e devolve os parâmetros do redirecionamento ao provedor de identidade. */
  public Map<String, String> startLogin() {
    HttpResponse<String> redirect = get(LOGIN_PATH);
    if (redirect.statusCode() != 302) {
      throw new IllegalStateException("Login did not redirect: " + redirect.statusCode());
    }
    return TestIdentityProvider.queryParameters(location(redirect));
  }

  /** Volta do provedor de identidade com o código e o state informados, como faria o navegador. */
  public HttpResponse<String> returnFromIdentityProvider(String code, String state) {
    return get(CALLBACK_PATH + "?code=" + code + "&state=" + state);
  }

  /** Um login completo e bem-sucedido de {@code subject}; devolve a resposta do callback. */
  public HttpResponse<String> signIn(TestIdentityProvider identityProvider, String subject) {
    Map<String, String> authorization = startLogin();
    String code = identityProvider.issueAuthorizationCode(authorization, subject);
    return returnFromIdentityProvider(code, authorization.get("state"));
  }

  /**
   * Um login completo e bem-sucedido de {@code subject} cujo ID token leva {@code name}, como o
   * scope do nome de exibição do realm o emite ({@code GOV-27}).
   */
  public HttpResponse<String> signIn(
      TestIdentityProvider identityProvider, String subject, String name) {
    Map<String, String> authorization = startLogin();
    String code =
        identityProvider.issueAuthorizationCode(
            authorization, subject, claims -> claims.claim("name", name));
    return returnFromIdentityProvider(code, authorization.get("state"));
  }

  /**
   * Um login completo e bem-sucedido de {@code subject} cujo ID token leva {@code email} e {@code
   * email_verified}, como o scope de e-mail verificado do realm os emite ({@code ACC-04}). Um
   * {@code email} nulo deixa as duas claims de fora, como numa sessão aberta antes de o scope
   * existir.
   */
  public HttpResponse<String> signInWithEmail(
      TestIdentityProvider identityProvider, String subject, String email, boolean verified) {
    Map<String, String> authorization = startLogin();
    String code =
        identityProvider.issueAuthorizationCode(
            authorization,
            subject,
            claims ->
                email == null
                    ? claims
                    : claims.claim("email", email).claim("email_verified", verified));
    return returnFromIdentityProvider(code, authorization.get("state"));
  }

  public HttpResponse<String> get(String path) {
    return send("GET", path, Map.of());
  }

  /** Uma requisição que muda estado, com o token de CSRF que a aplicação deu a este navegador. */
  public HttpResponse<String> postWithCsrfToken(String path) {
    String token =
        cookie(CSRF_COOKIE).orElseThrow(() -> new IllegalStateException("No CSRF cookie"));
    return send("POST", path, Map.of(CSRF_HEADER, token));
  }

  public HttpResponse<String> send(String method, String path, Map<String, String> headers) {
    return send(method, path, headers, null);
  }

  /**
   * Como {@link #send(String, String, Map)}, com um corpo JSON quando {@code jsonBody} não é nulo.
   */
  public HttpResponse<String> send(
      String method, String path, Map<String, String> headers, String jsonBody) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(baseUri + path))
            .timeout(TIMEOUT)
            .method(
                method,
                jsonBody == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(jsonBody));
    if (jsonBody != null) {
      request.header("Content-Type", "application/json");
    }
    headers.forEach(request::header);
    if (!cookies.isEmpty()) {
      request.header("Cookie", cookieHeader());
    }
    try {
      HttpResponse<String> response =
          client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      response.headers().allValues("Set-Cookie").forEach(this::store);
      return response;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  public Optional<String> cookie(String name) {
    return Optional.ofNullable(cookies.get(name));
  }

  /** Substitui um cookie, para reapresentar um identificador de sessão antigo ou forjar um. */
  public void setCookie(String name, String value) {
    cookies.put(name, value);
  }

  public static URI location(HttpResponse<String> response) {
    return URI.create(
        response
            .headers()
            .firstValue("Location")
            .orElseThrow(() -> new IllegalStateException("No Location header")));
  }

  /** O cabeçalho {@code Set-Cookie} de {@code name} na resposta, com os atributos. */
  public static Optional<String> setCookieHeader(HttpResponse<String> response, String name) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith(name + "="))
        .findFirst();
  }

  /**
   * Atributos de um cabeçalho {@code Set-Cookie}, com nomes em minúsculas e marcas sem valor como
   * "".
   */
  public static Map<String, String> attributes(String setCookieHeader) {
    Map<String, String> attributes = new HashMap<>();
    List<String> parts = List.of(setCookieHeader.split(";"));
    for (String part : parts.subList(1, parts.size())) {
      String trimmed = part.trim();
      int separator = trimmed.indexOf('=');
      String name = (separator < 0 ? trimmed : trimmed.substring(0, separator)).toLowerCase();
      attributes.put(name, separator < 0 ? "" : trimmed.substring(separator + 1));
    }
    return attributes;
  }

  /**
   * O último cabeçalho {@code Set-Cookie} que este navegador recebeu para {@code name}, se houve
   * algum.
   */
  public Optional<String> lastSetCookieHeader(String name) {
    return Optional.ofNullable(lastSetCookieHeaders.get(name));
  }

  private void store(String setCookie) {
    String pair = setCookie.split(";", 2)[0];
    int separator = pair.indexOf('=');
    String name = pair.substring(0, separator).trim();
    lastSetCookieHeaders.put(name, setCookie);
    String value = pair.substring(separator + 1).trim();
    Map<String, String> attributes = attributes(setCookie);
    boolean expired =
        value.isEmpty()
            || "0".equals(attributes.get("max-age"))
            || attributes.getOrDefault("expires", "").contains("1970");
    if (expired) {
      cookies.remove(name);
    } else {
      cookies.put(name, value);
    }
  }

  private String cookieHeader() {
    StringBuilder header = new StringBuilder();
    cookies.forEach((name, value) -> {
      if (!header.isEmpty()) {
        header.append("; ");
      }
      header.append(name).append('=').append(value);
    });
    return header.toString();
  }
}
