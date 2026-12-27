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
 * A browser, as far as the backend-for-frontend can tell: it keeps the cookies the application
 * sets, sends them back, never follows a redirect on its own and plays the identity provider's
 * sign-in page through {@link TestIdentityProvider} ({@code IAM-02} tests).
 *
 * <p>Cookies are handled by hand instead of with a {@code CookieManager} so that tests can assert
 * every attribute of every {@code Set-Cookie} header ({@code HttpOnly}, {@code Secure}, {@code
 * SameSite}) and can replay a stale cookie on purpose. The jar ignores {@code Secure} and {@code
 * Path}, like a browser talking to {@code http://localhost} for the whole application.
 */
public final class BrowserSession {

  /** Public base URL the application is configured with in integration tests; never resolved. */
  public static final String PUBLIC_BASE_URL = "http://app.test.invalid";

  public static final String SESSION_COOKIE = "NEXUS_SESSION";
  public static final String CSRF_COOKIE = "XSRF-TOKEN";
  public static final String CSRF_HEADER = "X-XSRF-TOKEN";
  public static final String LOGIN_PATH = "/oauth2/authorization/keycloak";
  public static final String CALLBACK_PATH = "/login/oauth2/code/keycloak";
  public static final String SESSION_PATH = "/app/api/v1/session";
  public static final String LOGOUT_PATH = "/app/logout";

  /** Where a successful sign-in lands: the start page of the interface. */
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

  /** Starts a login and returns the query parameters of the redirect to the identity provider. */
  public Map<String, String> startLogin() {
    HttpResponse<String> redirect = get(LOGIN_PATH);
    if (redirect.statusCode() != 302) {
      throw new IllegalStateException("Login did not redirect: " + redirect.statusCode());
    }
    return TestIdentityProvider.queryParameters(location(redirect));
  }

  /** Returns from the identity provider with the given code and state, as the browser would. */
  public HttpResponse<String> returnFromIdentityProvider(String code, String state) {
    return get(CALLBACK_PATH + "?code=" + code + "&state=" + state);
  }

  /** A complete, successful login of {@code subject}; returns the callback's response. */
  public HttpResponse<String> signIn(TestIdentityProvider identityProvider, String subject) {
    Map<String, String> authorization = startLogin();
    String code = identityProvider.issueAuthorizationCode(authorization, subject);
    return returnFromIdentityProvider(code, authorization.get("state"));
  }

  /**
   * A complete, successful login of {@code subject} whose ID token carries {@code name}, as the
   * display name scope of the realm issues it ({@code GOV-27}).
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
   * A complete, successful login of {@code subject} whose ID token carries {@code email} and {@code
   * email_verified}, as the verified e-mail scope of the realm issues them ({@code ACC-04}). A null
   * {@code email} leaves both claims out, like a session opened before the scope existed.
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

  /** A state-changing request carrying the CSRF token the application gave this browser. */
  public HttpResponse<String> postWithCsrfToken(String path) {
    String token =
        cookie(CSRF_COOKIE).orElseThrow(() -> new IllegalStateException("No CSRF cookie"));
    return send("POST", path, Map.of(CSRF_HEADER, token));
  }

  public HttpResponse<String> send(String method, String path, Map<String, String> headers) {
    return send(method, path, headers, null);
  }

  /**
   * Like {@link #send(String, String, Map)}, with a JSON body when {@code jsonBody} is not null.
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

  /** Replaces a cookie, to replay an old session id or forge one. */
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

  /** The {@code Set-Cookie} header of {@code name} in the response, attributes included. */
  public static Optional<String> setCookieHeader(HttpResponse<String> response, String name) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith(name + "="))
        .findFirst();
  }

  /** Attributes of a {@code Set-Cookie} header, names in lower case, flags mapped to "". */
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

  /** The last {@code Set-Cookie} header this browser received for {@code name}, if any. */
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
