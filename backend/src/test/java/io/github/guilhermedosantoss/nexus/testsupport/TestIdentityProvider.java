package io.github.guilhermedosantoss.nexus.testsupport;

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
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Minimal stand-in for the identity provider: an RSA key pair and an HTTP endpoint publishing its
 * public half as a JWKS document.
 *
 * <p>The application under test fetches the keys from this endpoint and runs its real validation
 * (signature, expiry, issuer, audience). Nothing in Spring Security is mocked, so a token rejected
 * here would be rejected in production for the same reason. The end-to-end flow against a real
 * Keycloak is validated separately by the runtime smoke test of the local environment.
 */
public final class TestIdentityProvider {

  public static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  public static final String AUDIENCE = "nexus-api";

  private static final String JWKS_PATH = "/protocol/openid-connect/certs";

  private final RSAKey trustedKey;
  private final RSAKey untrustedKey;
  private final String jwkSetUri;

  private TestIdentityProvider(RSAKey trustedKey, RSAKey untrustedKey, String jwkSetUri) {
    this.trustedKey = trustedKey;
    this.untrustedKey = untrustedKey;
    this.jwkSetUri = jwkSetUri;
  }

  /** Starts the JWKS endpoint on first use; it lives for the whole test JVM. */
  public static TestIdentityProvider shared() {
    return Holder.INSTANCE;
  }

  public String jwkSetUri() {
    return jwkSetUri;
  }

  /** Token a correctly configured service principal would present. */
  public String validToken() {
    return sign(trustedKey, claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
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
      server.start();
      String jwkSetUri = "http://127.0.0.1:" + server.getAddress().getPort() + JWKS_PATH;
      return new TestIdentityProvider(trustedKey, untrustedKey, jwkSetUri);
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
