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
 * Key retrieval once the application already holds the provider's keys ({@code SEC-06}).
 *
 * <p>The key id in a token header is chosen by whoever sends the token, before any signature is
 * checked. If every unknown key id made the application ask the provider for its key set, any
 * anonymous client could turn the API into a request amplifier against the identity provider and,
 * with a slow provider, hold one request thread per forged token until the HTTP timeout. These
 * tests fail if that happens again: they count the key-set requests the provider receives and
 * measure how long the application takes to refuse.
 *
 * <p>The route used does not exist: an authenticated request ends in 404, an unauthenticated one in
 * 401, so the status alone tells whether the token was accepted.
 */
@IntegrationTest
class IdentityProviderKeyRefreshIntegrationTest {

  private static final String ROUTE = "/api/v1/key-refresh-probe";

  /** Far below the 30 s that a request used to wait for an unresponsive provider. */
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
   * Ten forged key ids in a row cost the provider at most one request. Without the bound each of
   * them produced a fetch (observed: 10 requests, 10 fetches).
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
   * A stuck provider must not hold request threads. Forged tokens are refused promptly and a
   * correctly signed token keeps working with the keys already held. Without the bound, every
   * forged token waited for the provider's 30 s read timeout and then answered 503.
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
   * The token was accepted: the request reached authorization, which denies it because the
   * production catalog opens no operation ({@code IAM-03}). A refused token would be 401.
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
