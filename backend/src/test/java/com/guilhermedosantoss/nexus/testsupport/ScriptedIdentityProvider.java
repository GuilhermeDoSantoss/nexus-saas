package com.guilhermedosantoss.nexus.testsupport;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Identity provider stand-in whose key-set endpoint can be told how to behave: serve the keys, hang
 * without answering, or fail with an error body. It counts every key-set request it receives.
 *
 * <p>Exists for the tests of bounded key retrieval ({@code SEC-06}): what matters there is how
 * often and how long the application talks to the provider, which the shared {@link
 * TestIdentityProvider} cannot observe. Each test class starts its own instance, so counts never
 * mix between contexts.
 *
 * <p>Tokens carry the issuer and audience the application expects ({@link TestIdentityProvider}
 * constants), so a refusal can only come from key handling, not from claim validation.
 */
public final class ScriptedIdentityProvider implements AutoCloseable {

  /** Marker written in error bodies: it must never reach the application's logs or responses. */
  public static final String ERROR_BODY_MARKER = "provider-error-body-7f3c9a";

  private static final String JWKS_PATH = "/protocol/openid-connect/certs";

  /** How the key-set endpoint answers the next requests. */
  public enum Behaviour {
    SERVE_KEYS,
    /** Accepts the request and never answers until {@link #close()}: a stuck provider. */
    HANG,
    /** Answers 500 with a body containing {@link #ERROR_BODY_MARKER}. */
    FAIL_WITH_BODY
  }

  private final RSAKey signingKey;
  private final HttpServer server;
  private final AtomicInteger keySetRequests = new AtomicInteger();
  private final AtomicReference<Behaviour> behaviour = new AtomicReference<>(Behaviour.SERVE_KEYS);
  private final CountDownLatch released = new CountDownLatch(1);

  private ScriptedIdentityProvider(RSAKey signingKey, HttpServer server) {
    this.signingKey = signingKey;
    this.server = server;
  }

  /** Starts the endpoint on a free loopback port. */
  public static ScriptedIdentityProvider start() {
    try {
      RSAKey key = new RSAKeyGenerator(2048).keyID("scripted-provider-key").generate();
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      // One thread per request: a hanging request must not delay the count of the next one.
      server.setExecutor(Executors.newCachedThreadPool());
      ScriptedIdentityProvider provider = new ScriptedIdentityProvider(key, server);
      server.createContext(JWKS_PATH, provider::answer);
      server.start();
      return provider;
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not generate the scripted signing key", e);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not start the scripted JWKS endpoint", e);
    }
  }

  public String jwkSetUri() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + JWKS_PATH;
  }

  public void behave(Behaviour next) {
    behaviour.set(next);
  }

  /** Key-set requests received since start, whatever the answer. */
  public int keySetRequests() {
    return keySetRequests.get();
  }

  /** Token signed with the published key. */
  public String validToken() {
    return sign(signingKey);
  }

  /**
   * Token whose header names a key id the provider never published, signed by a key nobody trusts.
   * This is what an anonymous attacker can produce at no cost, as many times as wanted.
   */
  public String tokenWithUnknownKeyId() {
    try {
      RSAKey stranger = new RSAKeyGenerator(2048).keyID("unknown-" + UUID.randomUUID()).generate();
      return sign(stranger);
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not generate a key for the unknown-key token", e);
    }
  }

  /** Releases hanging requests and stops the endpoint. */
  @Override
  public void close() {
    released.countDown();
    server.stop(0);
  }

  private void answer(HttpExchange exchange) throws IOException {
    keySetRequests.incrementAndGet();
    try (exchange) {
      switch (behaviour.get()) {
        case SERVE_KEYS -> respond(exchange, 200, new JWKSet(signingKey.toPublicJWK()).toString());
        case FAIL_WITH_BODY -> respond(exchange, 500, "{\"error\":\"" + ERROR_BODY_MARKER + "\"}");
        case HANG -> hang();
      }
    }
  }

  private void hang() {
    try {
      // Bounded only so a forgotten provider cannot keep the test JVM alive forever.
      released.await(5, TimeUnit.MINUTES);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  private static String sign(RSAKey key) {
    Instant now = Instant.now();
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(TestIdentityProvider.ISSUER)
            .subject("service-account-scripted-provider")
            .audience(List.of(TestIdentityProvider.AUDIENCE))
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .jwtID(UUID.randomUUID().toString())
            .build();
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not sign the scripted token", e);
    }
  }
}
