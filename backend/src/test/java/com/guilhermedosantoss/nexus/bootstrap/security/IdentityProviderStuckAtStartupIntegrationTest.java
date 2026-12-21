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
 * Key retrieval when the provider accepts connections but never answers, and the application has
 * not loaded any key yet ({@code SEC-06}).
 *
 * <p>No token can be verified in that state, so every authenticated request is a 503. What this
 * test protects is the cost of saying so: one bounded attempt against the provider, and an answer
 * to every caller within the configured connection and read timeouts. Without the bound, requests
 * queued one behind the other, each waiting 30 s for the provider.
 */
@IntegrationTest
class IdentityProviderStuckAtStartupIntegrationTest {

  private static final String ROUTE = "/api/v1/stuck-provider-probe";

  /** Connection and read timeouts of the application plus generous scheduling slack. */
  private static final Duration BOUND = Duration.ofSeconds(8);

  private static final ScriptedIdentityProvider PROVIDER = startHanging();

  private final HttpProbe http;

  IdentityProviderStuckAtStartupIntegrationTest(@Value("${local.server.port}") int port) {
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

  @Test
  void concurrentRequestsAreAnsweredWithinTheBoundAfterASingleAttempt() {
    List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>();
    long start = System.nanoTime();
    for (int caller = 0; caller < 4; caller++) {
      calls.add(
          CompletableFuture.supplyAsync(
              () -> http.getWithBearerToken(ROUTE, PROVIDER.validToken())));
    }

    for (CompletableFuture<HttpResponse<String>> call : calls) {
      HttpResponse<String> response = call.join();
      assertThat(response.statusCode()).isEqualTo(503);
      assertThat(ProblemDocument.of(response).code()).isEqualTo("platform.dependency_unavailable");
    }
    assertThat(Duration.ofNanos(System.nanoTime() - start))
        .as("time until every caller had an answer")
        .isLessThan(BOUND);
    assertThat(PROVIDER.keySetRequests())
        .as("key-set requests made for four concurrent callers")
        .isEqualTo(1);
  }

  private static ScriptedIdentityProvider startHanging() {
    ScriptedIdentityProvider provider = ScriptedIdentityProvider.start();
    provider.behave(Behaviour.HANG);
    return provider;
  }
}
