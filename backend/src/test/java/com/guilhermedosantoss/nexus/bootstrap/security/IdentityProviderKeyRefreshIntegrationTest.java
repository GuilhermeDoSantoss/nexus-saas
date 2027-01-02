package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ScriptedIdentityProvider;
import com.guilhermedosantoss.nexus.testsupport.ScriptedIdentityProvider.Behaviour;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A busca de chaves quando a aplicação já tem as chaves do provedor ({@code SEC-06}).
 *
 * <p>O identificador de chave no cabeçalho de um token é escolhido por quem o envia, antes de
 * qualquer assinatura ser conferida. Se todo identificador desconhecido fizesse a aplicação pedir o
 * conjunto de chaves ao provedor, qualquer cliente anônimo poderia transformar a API num
 * amplificador de requisições contra o provedor de identidade e, com um provedor lento, prender uma
 * thread de requisição por token forjado até o tempo HTTP se esgotar. Estes testes falham se isso
 * voltar a acontecer: contam os pedidos do conjunto de chaves que o provedor recebe e medem quanto
 * a aplicação leva para recusar.
 *
 * <p>A rota usada não está declarada no catálogo de integração: uma requisição autenticada termina
 * em 403, e uma não autenticada, em 401, então só o status já diz se o token foi aceito.
 */
@IntegrationTest
class IdentityProviderKeyRefreshIntegrationTest {

  private static final String ROUTE = "/api/v1/key-refresh-probe";

  /** Muito abaixo dos 30 s que uma requisição esperava por um provedor que não responde. */
  private static final Duration PROMPT = Duration.ofSeconds(5);

  private static final ScriptedIdentityProvider PROVIDER = ScriptedIdentityProvider.start();

  private final HttpProbe http;

  IdentityProviderKeyRefreshIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  @DynamicPropertySource
  static void keySetLocation(DynamicPropertyRegistry registry) {
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", PROVIDER::jwkSetUri);
  }

  @AfterAll
  static void stopProvider() {
    PROVIDER.close();
  }

  /**
   * Dez identificadores de chave forjados em seguida custam ao provedor no máximo uma requisição.
   * Sem o limite, cada um produzia uma busca (observado: 10 requisições, 10 buscas).
   */
  @Test
  void unknownKeyIdsDoNotMakeTheApplicationFetchKeysForEveryRequest() {
    assertAuthenticated(http.getWithBearerToken(ROUTE, PROVIDER.validToken()));
    int before = PROVIDER.keySetRequests();

    for (int attempt = 0; attempt < 10; attempt++) {
      assertRefusedAsInvalidToken(http.getWithBearerToken(ROUTE, PROVIDER.tokenWithUnknownKeyId()));
    }

    assertThat(PROVIDER.keySetRequests() - before)
        .as("key-set requests caused by ten unknown key ids")
        .isLessThanOrEqualTo(1);
  }

  /**
   * Um provedor travado não pode prender threads de requisição. Tokens forjados são recusados
   * prontamente, e um token bem assinado continua funcionando com as chaves já guardadas. Sem o
   * limite, todo token forjado esperava o tempo de leitura de 30 s do provedor e depois respondia
   * 503.
   */
  @Test
  void whileTheProviderHangsKnownKeysKeepWorkingAndUnknownOnesAreRefusedPromptly() {
    assertAuthenticated(http.getWithBearerToken(ROUTE, PROVIDER.validToken()));
    PROVIDER.behave(Behaviour.HANG);
    try {
      List<CompletableFuture<TimedResponse>> forged = new ArrayList<>();
      for (int attempt = 0; attempt < 5; attempt++) {
        String token = PROVIDER.tokenWithUnknownKeyId();
        forged.add(
            CompletableFuture.supplyAsync(
                () -> timed(() -> http.getWithBearerToken(ROUTE, token))));
      }
      for (CompletableFuture<TimedResponse> each : forged) {
        TimedResponse result = each.join();
        assertRefusedAsInvalidToken(result.response());
        assertThat(result.elapsed()).as("time to refuse a forged token").isLessThan(PROMPT);
      }

      TimedResponse genuine = timed(() -> http.getWithBearerToken(ROUTE, PROVIDER.validToken()));
      assertAuthenticated(genuine.response());
      assertThat(genuine.elapsed()).as("time to accept a genuine token").isLessThan(PROMPT);
    } finally {
      PROVIDER.behave(Behaviour.SERVE_KEYS);
    }
  }

  /**
   * O token foi aceito: a requisição chegou à autorização, que a nega porque o catálogo de produção
   * não abre esta operação ({@code IAM-03}). Um token recusado seria 401.
   */
  private static void assertAuthenticated(HttpResponse<String> response) {
    assertThat(response.statusCode()).as("status of an authenticated request").isEqualTo(403);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"insufficient_scope\"");
  }

  private static void assertRefusedAsInvalidToken(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.invalid_token");
  }

  private record TimedResponse(HttpResponse<String> response, Duration elapsed) {}

  private static TimedResponse timed(java.util.function.Supplier<HttpResponse<String>> call) {
    long start = System.nanoTime();
    HttpResponse<String> response = call.get();
    return new TimedResponse(response, Duration.ofNanos(System.nanoTime() - start));
  }
}
