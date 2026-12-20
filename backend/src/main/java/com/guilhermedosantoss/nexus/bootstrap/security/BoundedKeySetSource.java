package com.guilhermedosantoss.nexus.bootstrap.security;

import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.JWKSetCacheRefreshEvaluator;
import com.nimbusds.jose.jwk.source.JWKSetSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the identity provider's signing keys and decides when the provider may be asked again.
 *
 * <p>Why it exists ({@code SEC-06}): the key id that selects the verification key comes from the
 * token header, which anyone can write. The framework's default source fetched the key set again
 * for every key id it did not know, with a 30-second HTTP timeout, so an anonymous client could
 * make the application call the provider once per request and, with a slow provider, hold a request
 * thread per forged token. This source keeps the following invariants:
 *
 * <ul>
 *   <li><b>At most one attempt per {@code minimumRefreshInterval}</b>, whatever triggers it: keys
 *       too old, an unknown key id, or a previous failure. Between attempts the keys already held
 *       are answered; a token whose key is not among them is refused as invalid (401).
 *   <li><b>At most one attempt at a time.</b> A caller that holds usable keys never waits for
 *       another caller's attempt. A caller with nothing usable waits at most one attempt budget.
 *   <li><b>Bounded trust in old keys.</b> Keys older than {@code timeToLive} are refreshed before
 *       use; if the refresh fails they remain usable until {@code maximumStaleness}, so a provider
 *       outage does not lock out valid tokens immediately. Past that age the source reports the
 *       provider as unavailable (503) rather than accepting keys the provider may have withdrawn.
 * </ul>
 *
 * <p>Order of the checks matters: the cheap path (fresh keys that satisfy the caller) runs without
 * the lock; the lock is only taken to decide on, and perform, an attempt. The decision is repeated
 * under the lock because another caller may have refreshed in the meantime.
 *
 * <p>Error behaviour: a failed attempt is reported with a {@link RemoteKeySourceException}, which
 * the decoder turns into "provider unavailable". Messages describe the kind of failure only; text
 * written by the provider never reaches them (see {@link HttpKeySetFetcher}).
 *
 * <p>Times come from the caller ({@code currentTime}, in epoch milliseconds), which makes every
 * rule testable without sleeping.
 */
final class BoundedKeySetSource implements JWKSetSource<SecurityContext> {

  private static final Logger LOGGER = LoggerFactory.getLogger(BoundedKeySetSource.class);

  /** One attempt to obtain the key set from the provider. */
  @FunctionalInterface
  interface KeySetFetcher {
    /**
     * Fetches and parses the key set.
     *
     * @throws RemoteKeySourceException if the provider could not be reached, did not answer in
     *     time, answered an error or returned something that is not a key set. The message must not
     *     contain text received from the provider
     */
    JWKSet fetch() throws RemoteKeySourceException;
  }

  private record Snapshot(JWKSet keys, long fetchedAt) {}

  private final KeySetFetcher fetcher;
  private final long timeToLive;
  private final long minimumRefreshInterval;
  private final long maximumStaleness;
  private final long attemptBudget;
  private final ReentrantLock attempt = new ReentrantLock();

  /** Last key set obtained; {@code null} until the first successful attempt. */
  private volatile Snapshot held;

  /** Earliest time of the next attempt. Read and written only while holding {@link #attempt}. */
  private long nextAttemptAllowedAt = Long.MIN_VALUE;

  BoundedKeySetSource(KeySetFetcher fetcher, IdentityProviderKeySettings settings) {
    this.fetcher = Objects.requireNonNull(fetcher, "fetcher");
    this.timeToLive = settings.timeToLive().toMillis();
    this.minimumRefreshInterval = settings.minimumRefreshInterval().toMillis();
    this.maximumStaleness = settings.maximumStaleness().toMillis();
    this.attemptBudget = settings.attemptBudget().plus(Duration.ofSeconds(1)).toMillis();
  }

  @Override
  public JWKSet getJWKSet(
      JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime, SecurityContext context)
      throws KeySourceException {
    Snapshot seen = held;
    if (satisfies(seen, refreshEvaluator, currentTime)) {
      return seen.keys();
    }
    // A refresh is wanted: no keys yet, keys past their time to live, or a key id they lack.
    if (usable(seen, currentTime)) {
      if (!attempt.tryLock()) {
        // Someone else is talking to the provider; answer with what is held instead of queueing.
        return seen.keys();
      }
    } else if (!lockWithinBudget()) {
      throw unavailable("timed out waiting for another key set attempt to finish");
    }
    try {
      return decideUnderLock(refreshEvaluator, currentTime);
    } finally {
      attempt.unlock();
    }
  }

  private JWKSet decideUnderLock(JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime)
      throws KeySourceException {
    Snapshot latest = held;
    if (satisfies(latest, refreshEvaluator, currentTime)) {
      // Refreshed by another caller while this one waited for the lock.
      return latest.keys();
    }
    if (currentTime < nextAttemptAllowedAt) {
      // Inside the minimum interval: never contact the provider, whatever the caller asked for.
      if (usable(latest, currentTime)) {
        return latest.keys();
      }
      throw unavailable("the previous attempt failed less than the minimum refresh interval ago");
    }
    // Set before the attempt so that a failure also counts against the interval.
    nextAttemptAllowedAt = currentTime + minimumRefreshInterval;
    try {
      JWKSet fetched = fetcher.fetch();
      held = new Snapshot(fetched, currentTime);
      return fetched;
    } catch (RemoteKeySourceException failure) {
      if (usable(latest, currentTime)) {
        LOGGER.warn(
            "Identity provider key set refresh failed; keeping keys fetched {} s ago: {}",
            TimeUnit.MILLISECONDS.toSeconds(currentTime - latest.fetchedAt()),
            failure.getMessage());
        return latest.keys();
      }
      throw failure;
    }
  }

  private boolean satisfies(
      Snapshot snapshot, JWKSetCacheRefreshEvaluator refreshEvaluator, long currentTime) {
    return snapshot != null
        && currentTime - snapshot.fetchedAt() < timeToLive
        && !refreshEvaluator.requiresRefresh(snapshot.keys());
  }

  private boolean usable(Snapshot snapshot, long currentTime) {
    return snapshot != null && currentTime - snapshot.fetchedAt() < maximumStaleness;
  }

  private boolean lockWithinBudget() {
    try {
      return attempt.tryLock(attemptBudget, TimeUnit.MILLISECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static RemoteKeySourceException unavailable(String reason) {
    return new RemoteKeySourceException("Identity provider key set unavailable: " + reason, null);
  }

  /** Nothing to release: the fetcher opens and closes one connection per attempt. */
  @Override
  public void close() {}
}
