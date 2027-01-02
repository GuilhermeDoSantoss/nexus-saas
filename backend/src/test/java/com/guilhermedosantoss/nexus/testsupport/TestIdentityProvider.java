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
 * Substituto mínimo do provedor de identidade: um par de chaves RSA, um endpoint HTTP que publica a
 * metade pública como documento JWKS e um endpoint de token para o fluxo de código de autorização
 * do login pelo navegador ({@code IAM-02}).
 *
 * <p>A aplicação testada busca as chaves neste endpoint e roda a validação real dela (assinatura,
 * validade, issuer, audience). Nada do Spring Security é simulado, então um token recusado aqui
 * seria recusado em produção pelo mesmo motivo. O fluxo de ponta a ponta com um Keycloak real é
 * validado à parte, no ambiente em execução.
 *
 * <p>O endpoint de autorização é feito pelo próprio teste: ele lê o redirecionamento para onde a
 * aplicação mandou o navegador e chama {@link #issueAuthorizationCode}. O endpoint de token então
 * cobra o que um provedor real cobra, para o lado da aplicação em cada conferência ser exercitado:
 * autenticação do cliente, código de uso único, a mesma URI de redirecionamento e o verificador do
 * PKCE que corresponde ao desafio S256. O ID token leva o nonce da requisição de autorização, a não
 * ser que um teste o altere.
 */
public final class TestIdentityProvider {

  public static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  public static final String AUDIENCE = "nexus-api";

  private static final String JWKS_PATH = "/protocol/openid-connect/certs";
  private static final String TOKEN_PATH = "/protocol/openid-connect/token";

  /**
   * O cliente do login pelo navegador; o segredo é gerado por JVM e nunca gravado em lugar nenhum.
   */
  public static final String BFF_CLIENT_ID = "nexus-bff";

  public static final String BFF_CLIENT_SECRET = HexFormat.of().formatHex(randomBytes(24));

  /** O que o endpoint de token precisa saber sobre um código que emitiu. */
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

  /** Inicia o endpoint de JWKS no primeiro uso; ele vive durante a JVM de teste inteira. */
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
   * Faz o papel do endpoint de autorização do provedor depois de a pessoa entrar: emite um código
   * de uso único amarrado aos parâmetros da requisição de autorização para onde a aplicação mandou
   * o navegador.
   *
   * @param authorizationRequest os parâmetros dessa requisição ({@code client_id}, {@code
   *     redirect_uri}, {@code nonce}, {@code code_challenge})
   * @param subject o {@code sub} que o ID token vai levar
   * @param alteration mudanças aplicadas às claims do ID token, para forjar um nonce, issuer ou
   *     audience errados; {@link UnaryOperator#identity()} para um token correto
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

  /** {@link #issueAuthorizationCode(Map, String, UnaryOperator)} com um ID token correto. */
  public String issueAuthorizationCode(Map<String, String> authorizationRequest, String subject) {
    return issueAuthorizationCode(authorizationRequest, subject, UnaryOperator.identity());
  }

  /** O token que um service principal bem configurado apresentaria. */
  public String validToken() {
    return sign(trustedKey, claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
  }

  /**
   * Token de um service principal bem configurado cuja claim {@code scope} é exatamente {@code
   * scopeClaim} (separada por espaços, como o Keycloak a emite).
   */
  public String tokenWithScope(String scopeClaim) {
    return sign(
        trustedKey,
        new JWTClaimsSet.Builder(claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)))
            .claim("scope", scopeClaim)
            .build());
  }

  /**
   * Token do service principal {@code subject}, com a claim de scope {@code scopeClaim} e as {@code
   * extraClaims} informadas, como uma claim de organização que não pode ter peso nenhum ({@code
   * IAM-05}).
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

  /** Como {@link #tokenWithScope(String)}, mas já vencido. */
  public String expiredTokenWithScope(String scopeClaim) {
    return sign(
        trustedKey,
        new JWTClaimsSet.Builder(claims(ISSUER, AUDIENCE, Instant.now().minusSeconds(300)))
            .claim("scope", scopeClaim)
            .build());
  }

  /** Token com o scope, mas emitido para outra audience, como um cliente voltado a pessoas. */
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

  /** Token bem formado, assinado por uma chave em que nunca se disse à aplicação para confiar. */
  public String tokenSignedByUntrustedKey() {
    return sign(untrustedKey, claims(ISSUER, AUDIENCE, Instant.now().plusSeconds(300)));
  }

  /** Token sem assinatura ({@code alg=none}) com claims que, fora isso, são válidas. */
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
   * Endpoint de token: troca uma vez um código emitido por {@link #issueAuthorizationCode}, e só
   * para o cliente a que foi emitido, com a mesma URI de redirecionamento e o verificador do PKCE
   * do desafio dele. Qualquer outra coisa é {@code 400 invalid_grant} ou {@code 401
   * invalid_client}, como diz a RFC 6749.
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

  /**
   * Parâmetros da query ou do formulário, decodificados; um nome repetido mantém o último valor.
   */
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

  /** Os parâmetros da query de uma URI, decodificados. */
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
      // O mesmo identificador de chave de propósito: a aplicação tem de recusar o token porque a
      // ASSINATURA não confere, e não só porque o identificador da chave é desconhecido.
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

  /**
   * Classe que guarda a instância e só é carregada no primeiro uso: início tardio e seguro entre
   * threads, sem lock explícito.
   */
  private static final class Holder {
    private static final TestIdentityProvider INSTANCE = start();
  }
}
