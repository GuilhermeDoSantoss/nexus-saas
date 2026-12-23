package com.guilhermedosantoss.nexus.testsupport;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Minimal stand-in for the identity provider: an RSA key pair, an HTTP endpoint publishing its
 * public half as a JWKS document and a token endpoint for the authorization code flow of the
 * browser login ({@code IAM-02}).
 *
 * <p>The application under test fetches the keys from this endpoint and runs its real validation
 * (signature, expiry, issuer, audience). Nothing in Spring Security is mocked, so a token rejected
 * here would be rejected in production for the same reason. The end-to-end flow against a real
 * Keycloak is validated separately by the runtime smoke test of the local environment.
 *
 * <p>The authorization endpoint is played by the test itself: it reads the redirect the application
 * sent the browser to and calls {@link #issueAuthorizationCode}. The token endpoint then enforces
 * what a real provider enforces, so the application's side of each check is exercised: client
 * authentication, single-use code, the same redirect URI, and the PKCE verifier matching the S256
 * challenge. The ID token carries the nonce of the authorization request unless a test alters it.
 */
public final class TestIdentityProvider {

  public static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  public static final String AUDIENCE = "nexus-api";

  private static final String JWKS_PATH = "/protocol/openid-connect/certs";
  private static final String TOKEN_PATH = "/protocol/openid-connect/token";

  /** Client of the browser login; the secret is generated per JVM and never written anywhere. */
  public static final String BFF_CLIENT_ID = "nexus-bff";

  public static final String BFF_CLIENT_SECRET = HexFormat.of().formatHex(randomBytes(24));

  /** What the token endpoint needs to know about a code it issued. */
  private record IssuedCode(
      String clientId, String redirectUri, String codeChallenge, JWTClaimsSet idTokenClaims) {}

  private final Map<String, IssuedCode> issuedCodes = new ConcurrentHashMap<>();

  private final RSAKey trustedKey;
  private final RSAKey untrustedKey;
  private final String baseUri;

  private TestIdentityProvider(RSAKey trustedKey, RSAKey untrustedKey, String baseUri) {
    this.trustedKey = trustedKey;
    this.untrustedKey = untrustedKey;
    this.baseUri = baseUri;
  }

  /** Starts the JWKS endpoint on first use; it lives for the whole test JVM. */
  public static TestIdentityProvider shared() {
    return Holder.INSTANCE;
  }

  public String jwkSetUri() {
    return baseUri + JWKS_PATH;
  }

  public String tokenUri() {
    return baseUri + TOKEN_PATH;
  }

  /**
   * Plays the provider's authorization endpoint after the person signed in: issues a single-use
   * code bound to the parameters of the authorization request the application sent the browser to.
   *
   * @param authorizationRequest the query parameters of that request ({@code client_id}, {@code
   *     redirect_uri}, {@code nonce}, {@code code_challenge})
   * @param subject the {@code sub} the ID token will carry
   * @param alteration changes applied to the ID token's claims, to forge a wrong nonce, issuer or
   *     audience; {@link UnaryOperator#identity()} for a compliant token
   */
  public String issueAuthorizationCode(
      Map<String, String> authorizationRequest,
      String subject,
      UnaryOperator<JWTClaimsSet.Builder> alteration) {
    String clientId = authorizationRequest.get("client_id");
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .subject(subject)
            .audience(List.of(clientId))
            .claim("azp", clientId)
            .claim("nonce", authorizationRequest.get("nonce"))
            .issueTime(Date.from(now))
            .claim("auth_time", now.getEpochSecond())
            .expirationTime(Date.from(now.plusSeconds(300)))
            .jwtID(UUID.randomUUID().toString());
    String code = HexFormat.of().formatHex(randomBytes(16));
    issuedCodes.put(
        code,
        new IssuedCode(
            clientId,
            authorizationRequest.get("redirect_uri"),
            authorizationRequest.get("code_challenge"),
            alteration.apply(claims).build()));
    return code;
  }

  /** {@link #issueAuthorizationCode(Map, String, UnaryOperator)} with a compliant ID token. */
  public String issueAuthorizationCode(Map<String, String> authorizationRequest, String subject) {
    return issueAuthorizationCode(authorizationRequest, subject, UnaryOperator.identity());
  }

  /** Token a correctly configured service principal would present. */
  public String validToken() {
    return sign(trustedKey, claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
  }

  /**
   * Token of a correctly configured service principal whose {@code scope} claim is exactly {@code
   * scopeClaim} (space-separated, as Keycloak issues it).
   */
  public String tokenWithScope(String scopeClaim) {
    return sign(
        trustedKey,
        new JWTClaimsSet.Builder(claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)))
            .claim("scope", scopeClaim)
            .build());
  }

  /**
   * Token of the service principal {@code subject}, with the scope claim {@code scopeClaim} and any
   * {@code extraClaims}, such as a tenant claim that must carry no weight ({@code IAM-05}).
   */
  public String tokenForServicePrincipal(
      String subject, String scopeClaim, Map<String, Object> extraClaims) {
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder(claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)))
            .subject(subject)
            .claim("scope", scopeClaim);
    extraClaims.forEach(claims::claim);
    return sign(trustedKey, claims.build());
  }

  /** Like {@link #tokenWithScope(String)}, but already expired. */
  public String expiredTokenWithScope(String scopeClaim) {
    return sign(
        trustedKey,
        new JWTClaimsSet.Builder(claims(ISSUER, AUDIENCE, Instant.now().minusSeconds(300)))
            .claim("scope", scopeClaim)
            .build());
  }

  /** Token carrying the scope but issued for another audience, such as a user-facing client. */
  public String tokenWithScopeForAudience(String scopeClaim, String audience) {
    return sign(
        trustedKey,
        new JWTClaimsSet.Builder(claims(ISSUER, audience, Instant.now().plusSeconds(300)))
            .claim("scope", scopeClaim)
            .build());
  }

  public String expiredToken() {
    return sign(trustedKey, claims(ISSUER, AUDIENCE, Instant.now().minusSeconds(300)));
  }

  public String tokenFromIssuer(String issuer) {
    return sign(trustedKey, claims(issuer, AUDIENCE, Instant.now().plusSeconds(300)));
  }

  public String tokenForAudience(String audience) {
    return sign(trustedKey, claims(ISSUER, audience, Instant.now().plusSeconds(300)));
  }

  /** Well-formed token signed by a key the application has never been told to trust. */
  public String tokenSignedByUntrustedKey() {
    return sign(untrustedKey, claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
  }

  /** Unsigned token ({@code alg=none}) carrying otherwise valid claims. */
  public String unsignedToken() {
    return new PlainJWT(claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300))).serialize();
  }

  private static JWTClaimsSet claims(String issuer, String audience, Instant expiresAt) {
    return new JWTClaimsSet.Builder()
        .issuer(issuer)
        .subject("service-account-integration-test")
        .audience(List.of(audience))
        .issueTime(Date.from(expiresAt.minusSeconds(600)))
        .expirationTime(Date.from(expiresAt))
        .jwtID(UUID.randomUUID().toString())
        .build();
  }

  private static String sign(RSAKey key, JWTClaimsSet claims) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not sign the test token", e);
    }
  }

  /**
   * Token endpoint: exchanges a code issued by {@link #issueAuthorizationCode} once, and only for
   * the client it was issued to, with the same redirect URI and the PKCE verifier of its challenge.
   * Anything else is {@code 400 invalid_grant} or {@code 401 invalid_client}, as RFC 6749 says.
   */
  private void exchangeCode(HttpExchange exchange) throws IOException {
    Map<String, String> form =
        formParameters(
            new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    String expectedAuthorization =
        "Basic "
            + Base64.getEncoder()
                .encodeToString(
                    (BFF_CLIENT_ID + ":" + BFF_CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
    if (!expectedAuthorization.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
      respond(exchange, 401, "{\"error\":\"invalid_client\"}");
      return;
    }
    IssuedCode issued = form.get("code") == null ? null : issuedCodes.remove(form.get("code"));
    boolean valid =
        issued != null
            && "authorization_code".equals(form.get("grant_type"))
            && BFF_CLIENT_ID.equals(issued.clientId())
            && Objects.equals(issued.redirectUri(), form.get("redirect_uri"))
            && issued.codeChallenge() != null
            && issued.codeChallenge().equals(s256(form.get("code_verifier")));
    if (!valid) {
      respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
      return;
    }
    String idToken = sign(trustedKey, issued.idTokenClaims());
    respond(
        exchange,
        200,
        "{\"access_token\":\"%s\",\"token_type\":\"Bearer\",\"expires_in\":300,\"id_token\":\"%s\"}"
            .formatted(HexFormat.of().formatHex(randomBytes(16)), idToken));
  }

  private static String s256(String verifier) {
    if (verifier == null) {
      return null;
    }
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Query or form parameters, decoded; a repeated name keeps its last value. */
  public static Map<String, String> formParameters(String encoded) {
    Map<String, String> parameters = new HashMap<>();
    if (encoded == null || encoded.isEmpty()) {
      return parameters;
    }
    for (String pair : encoded.split("&")) {
      int separator = pair.indexOf('=');
      String name = separator < 0 ? pair : pair.substring(0, separator);
      String value = separator < 0 ? "" : pair.substring(separator + 1);
      parameters.put(
          URLDecoder.decode(name, StandardCharsets.UTF_8),
          URLDecoder.decode(value, StandardCharsets.UTF_8));
    }
    return parameters;
  }

  /** The query parameters of a URI, decoded. */
  public static Map<String, String> queryParameters(URI uri) {
    return formParameters(uri.getRawQuery());
  }

  private static void respond(HttpExchange exchange, int status, String json) throws IOException {
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.getResponseHeaders().add("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, body.length);
    try (var out = exchange.getResponseBody()) {
      out.write(body);
    }
  }

  private static byte[] randomBytes(int length) {
    byte[] bytes = new byte[length];
    new SecureRandom().nextBytes(bytes);
    return bytes;
  }

  private static TestIdentityProvider start() {
    try {
      RSAKey trustedKey = new RSAKeyGenerator(2048).keyID("trusted-test-key").generate();
      // Same key id on purpose: the application must reject the token because the SIGNATURE does
      // not verify, not merely because the key id is unknown.
      RSAKey untrustedKey = new RSAKeyGenerator(2048).keyID("trusted-test-key").generate();
      byte[] jwks =
          new JWKSet(trustedKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);

      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          JWKS_PATH,
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            try (var body = exchange.getResponseBody()) {
              body.write(jwks);
            }
          });
      String baseUri = "http://127.0.0.1:" + server.getAddress().getPort();
      TestIdentityProvider provider = new TestIdentityProvider(trustedKey, untrustedKey, baseUri);
      server.createContext(TOKEN_PATH, provider::exchangeCode);
      server.start();
      return provider;
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not generate the test signing keys", e);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not start the test JWKS endpoint", e);
    }
  }

  /** Initialization-on-demand holder: thread-safe lazy start without explicit locking. */
  private static final class Holder {
    private static final TestIdentityProvider INSTANCE = start();
  }
}
