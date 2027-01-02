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
 * Substituto do provedor de identidade a cujo endpoint de chaves se pode dizer como agir: entregar
 * as chaves, ficar pendurado sem responder ou falhar com um corpo de erro. Ele conta toda
 * requisição de chaves que recebe.
 *
 * <p>Existe para os testes da busca limitada de chaves ({@code SEC-06}): o que importa ali é com
 * que frequência e por quanto tempo a aplicação fala com o provedor, o que o {@link
 * TestIdentityProvider} compartilhado não consegue observar. Cada classe de teste inicia a própria
 * instância, então as contagens nunca se misturam entre contextos.
 *
 * <p>Os tokens levam o issuer e a audience que a aplicação espera (constantes de {@link
 * TestIdentityProvider}), então uma recusa só pode vir do tratamento das chaves, e não da validação
 * das claims.
 */
public final class ScriptedIdentityProvider implements AutoCloseable {

  /** Marca escrita nos corpos de erro: nunca pode chegar aos logs nem às respostas da aplicação. */
  public static final String ERROR_BODY_MARKER = "provider-error-body-7f3c9a";

  private static final String JWKS_PATH = "/protocol/openid-connect/certs";

  /** Como o endpoint de chaves responde às próximas requisições. */
  public enum Behaviour {
    SERVE_KEYS,
    /** Aceita a requisição e nunca responde até {@link #close()}: um provedor travado. */
    HANG,
    /** Responde 500 com um corpo que contém {@link #ERROR_BODY_MARKER}. */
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

  /** Inicia o endpoint numa porta livre da interface local. */
  public static ScriptedIdentityProvider start() {
    try {
      RSAKey key = new RSAKeyGenerator(2048).keyID("scripted-provider-key").generate();
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      // Uma thread por requisição: uma pendurada não pode atrasar a contagem da próxima.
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

  /** As requisições de chaves recebidas desde o início, seja qual for a resposta. */
  public int keySetRequests() {
    return keySetRequests.get();
  }

  /** Token assinado com a chave publicada. */
  public String validToken() {
    return sign(signingKey);
  }

  /**
   * Token cujo cabeçalho cita um identificador de chave que o provedor nunca publicou, assinado por
   * uma chave em que ninguém confia. É o que um atacante anônimo consegue produzir sem custo,
   * quantas vezes quiser.
   */
  public String tokenWithUnknownKeyId() {
    try {
      RSAKey stranger = new RSAKeyGenerator(2048).keyID("unknown-" + UUID.randomUUID()).generate();
      return sign(stranger);
    } catch (JOSEException e) {
      throw new IllegalStateException("Could not generate a key for the unknown-key token", e);
    }
  }

  /** Solta as requisições penduradas e para o endpoint. */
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
      // Limitado só para um provedor esquecido não manter a JVM de teste viva para sempre.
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
