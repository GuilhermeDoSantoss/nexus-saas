package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.JWKSetCacheRefreshEvaluator;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * Rules of {@link BoundedKeySetSource}: when the provider may be asked for its keys, what is
 * answered in between, and who waits for whom ({@code SEC-06}).
 *
 * <p>Times are passed explicitly (milliseconds since an arbitrary origin), so no test sleeps. A key
 * id the held set lacks is modelled exactly as the decoder does it: a second call with {@link
 * JWKSetCacheRefreshEvaluator#referenceComparison(JWKSet)} on the set it was just given.
 */
class BoundedKeySetSourceTest {

  private static final long TTL = Duration.ofMinutes(5).toMillis();
  private static final long INTERVAL = Duration.ofSeconds(30).toMillis();
  private static final long STALENESS = Duration.ofHours(1).toMillis();

  private static final IdentityProviderKeySettings SETTINGS =
      new IdentityProviderKeySettings(
          Duration.ofSeconds(2),
          Duration.ofSeconds(3),
          DataSize.ofKilobytes(50),
          Duration.ofMillis(TTL),
          Duration.ofMillis(INTERVAL),
          Duration.ofMillis(STALENESS));

  private final JWKSet published = keySet();
  private final ScriptedFetcher provider = new ScriptedFetcher();
  private final BoundedKeySetSource source = new BoundedKeySetSource(provider, SETTINGS);

  @Test
  void theFirstCallFetchesAndFreshKeysAreServedWithoutAskingAgain() throws KeySourceException {
    provider.willAnswer(published);

    assertThat(keysAt(0)).isSameAs(published);
    assertThat(keysAt(TTL - 1)).isSameAs(published);
    assertThat(provider.calls()).isEqualTo(1);
  }

  /** The attack: forged key ids in a burst. Only the interval, not the caller, decides. */
  @Test
  void unknownKeyIdsInsideTheIntervalAreAnsweredWithTheHeldKeysAndNoFetch()
      throws KeySourceException {
    provider.willAnswer(published);
    keysAt(0);

    for (long time = 1; time < INTERVAL; time += 1_000) {
      assertThat(unknownKeyIdAt(time)).isSameAs(published);
    }
    assertThat(provider.calls()).isEqualTo(1);
  }

  @Test
  void anUnknownKeyIdAfterTheIntervalFetchesOnceSoRotatedKeysAreFound() throws KeySourceException {
    JWKSet rotated = keySet();
    provider.willAnswer(published).willAnswer(rotated);
    keysAt(0);

    assertThat(unknownKeyIdAt(INTERVAL)).isSameAs(rotated);
    assertThat(unknownKeyIdAt(INTERVAL + 1)).isSameAs(rotated);
    assertThat(provider.calls()).isEqualTo(2);
  }

  @Test
  void expiredKeysAreRefreshedBeforeUse() throws KeySourceException {
    JWKSet refreshed = keySet();
    provider.willAnswer(published).willAnswer(refreshed);
    keysAt(0);

    assertThat(keysAt(TTL)).isSameAs(refreshed);
    assertThat(provider.calls()).isEqualTo(2);
  }

  /** An outage must not lock out valid tokens at once, nor forever. */
  @Test
  void whenRefreshFailsHeldKeysStayUsableUntilTheMaximumStaleness() throws KeySourceException {
    provider.willAnswer(published).willFail().willFail();
    keysAt(0);

    assertThat(keysAt(TTL)).as("first failed refresh").isSameAs(published);
    assertThat(keysAt(TTL + 1)).as("inside the interval: no new attempt").isSameAs(published);
    assertThat(provider.calls()).isEqualTo(2);

    assertThatExceptionOfType(RemoteKeySourceException.class)
        .as("keys older than the maximum staleness")
        .isThrownBy(() -> keysAt(STALENESS));
    assertThat(provider.calls()).isEqualTo(3);
  }

  @Test
  void withoutKeysAFailureIsReportedAndNotRetriedInsideTheInterval() throws KeySourceException {
    provider.willFail().willAnswer(published);

    assertThatExceptionOfType(RemoteKeySourceException.class).isThrownBy(() -> keysAt(0));
    assertThatExceptionOfType(RemoteKeySourceException.class)
        .isThrownBy(() -> keysAt(INTERVAL - 1))
        .withMessageContaining("minimum refresh interval");
    assertThat(provider.calls()).isEqualTo(1);

    assertThat(keysAt(INTERVAL)).isSameAs(published);
    assertThat(provider.calls()).isEqualTo(2);
  }

  /**
   * A caller holding usable keys never queues behind an attempt in progress: with a stuck provider,
   * queueing is what turned forged tokens into held request threads.
   */
  @Test
  void aCallerWithUsableKeysDoesNotWaitForAnAttemptInProgress() throws Exception {
    provider.willAnswer(published);
    keysAt(0);
    CountDownLatch releaseProvider = new CountDownLatch(1);
    provider.willBlockUntil(releaseProvider, keySet());

    CompletableFuture<JWKSet> stuck = CompletableFuture.supplyAsync(() -> quietly(TTL));
    provider.awaitCallsStarted(2);

    assertThat(unknownKeyIdAt(TTL + 1)).isSameAs(published);
    assertThat(stuck).isNotDone();

    releaseProvider.countDown();
    stuck.get(5, TimeUnit.SECONDS);
    assertThat(provider.calls()).isEqualTo(2);
  }

  /** Without keys there is nothing to answer, so the caller waits for the attempt in progress. */
  @Test
  void aCallerWithoutKeysWaitsForTheAttemptInProgressInsteadOfStartingAnother() throws Exception {
    CountDownLatch releaseProvider = new CountDownLatch(1);
    provider.willBlockUntil(releaseProvider, published);

    CompletableFuture<JWKSet> first = CompletableFuture.supplyAsync(() -> quietly(0));
    provider.awaitCallsStarted(1);
    CompletableFuture<JWKSet> second = CompletableFuture.supplyAsync(() -> quietly(1));
    releaseProvider.countDown();

    assertThat(first.get(5, TimeUnit.SECONDS)).isSameAs(published);
    assertThat(second.get(5, TimeUnit.SECONDS)).isSameAs(published);
    assertThat(provider.calls()).isEqualTo(1);
  }

  private JWKSet keysAt(long time) throws KeySourceException {
    return source.getJWKSet(JWKSetCacheRefreshEvaluator.noRefresh(), time, null);
  }

  private JWKSet unknownKeyIdAt(long time) throws KeySourceException {
    JWKSet current = keysAt(time);
    return source.getJWKSet(JWKSetCacheRefreshEvaluator.referenceComparison(current), time, null);
  }

  private JWKSet quietly(long time) {
    try {
      return keysAt(time);
    } catch (KeySourceException e) {
      throw new IllegalStateException(e);
    }
  }

  private static JWKSet keySet() {
    try {
      return new JWKSet(new RSAKeyGenerator(2048).generate().toPublicJWK());
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Answers queued in advance, one per call; counts calls, including those still running. */
  private static final class ScriptedFetcher implements BoundedKeySetSource.KeySetFetcher {

    private final Deque<Answer> answers = new ArrayDeque<>();
    private final AtomicInteger calls = new AtomicInteger();

    private record Answer(JWKSet keys, CountDownLatch release) {}

    ScriptedFetcher willAnswer(JWKSet keys) {
      answers.add(new Answer(keys, null));
      return this;
    }

    ScriptedFetcher willFail() {
      answers.add(new Answer(null, null));
      return this;
    }

    ScriptedFetcher willBlockUntil(CountDownLatch release, JWKSet keys) {
      answers.add(new Answer(keys, release));
      return this;
    }

    int calls() {
      return calls.get();
    }

    void awaitCallsStarted(int expected) throws InterruptedException {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (calls.get() < expected && System.nanoTime() < deadline) {
        Thread.onSpinWait();
      }
      assertThat(calls.get()).as("fetches started").isGreaterThanOrEqualTo(expected);
    }

    @Override
    public JWKSet fetch() throws RemoteKeySourceException {
      Answer answer;
      synchronized (answers) {
        answer = answers.poll();
      }
      calls.incrementAndGet();
      if (answer == null) {
        throw new AssertionError(
            "Unexpected fetch: the provider was asked more often than allowed");
      }
      if (answer.release() != null) {
        try {
          answer.release().await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      if (answer.keys() == null) {
        throw new RemoteKeySourceException("Identity provider key set unavailable: test", null);
      }
      return answer.keys();
    }
  }
}
