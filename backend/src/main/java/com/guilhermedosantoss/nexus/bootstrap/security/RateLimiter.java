package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * One named rate limit applied separately to each key (a client address, a person, a service
 * principal), with a bounded number of keys in memory (SEC-02, ADR-019).
 *
 * <p>Memory bound: at most {@code maxKeys} buckets are kept. When the map is full, buckets that
 * have refilled completely are dropped (a full bucket is indistinguishable from an absent one, see
 * {@link TokenBucket#isFull}). That sweep runs at most once per second, so a flood of new keys
 * cannot turn it into a CPU cost per request. If the map is still full after the sweep (many
 * distinct callers all drained at the same time, which only a distributed attack produces), a new
 * key is refused instead of evicting a caller that is being limited: evicting it would hand that
 * caller a fresh bucket. Existing keys keep working normally in that state.
 *
 * <p>The counters live in this instance only. That is correct for the single instance of the P0
 * deployment; with several instances each one limits on its own, and a shared store is the
 * documented evolution (ADR-019).
 *
 * <p>Race left on purpose: a request that read a bucket just before the sweep dropped it spends a
 * token of the dropped bucket, so the caller's next request starts from a full one. The bucket was
 * full when dropped, so this grants at most one extra request in a rare interleaving; making it
 * exact would require a lock on every request.
 */
final class RateLimiter {

  private static final long SWEEP_INTERVAL_NANOS = Duration.ofSeconds(1).toNanos();

  private final String name;
  private final RateLimit limit;
  private final int maxKeys;
  private final LongSupplier nanoClock;
  private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
  private final AtomicLong lastSweep;

  /**
   * Creates the limiter.
   *
   * @param name stable name, used in logs and documentation, never a key
   * @param limit limit applied to each key
   * @param maxKeys most keys held in memory at once
   * @param nanoClock current time in nanoseconds
   */
  RateLimiter(String name, RateLimit limit, int maxKeys, LongSupplier nanoClock) {
    this.name = Objects.requireNonNull(name, "name");
    this.limit = Objects.requireNonNull(limit, "limit");
    if (maxKeys < 1) {
      throw new IllegalArgumentException("maxKeys must be at least 1");
    }
    this.maxKeys = maxKeys;
    this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
    this.lastSweep = new AtomicLong(nanoClock.getAsLong() - SWEEP_INTERVAL_NANOS);
  }

  /**
   * Admits or refuses one request of {@code key}.
   *
   * @return {@link Duration#ZERO} when admitted; otherwise how long the caller should wait
   */
  Duration acquire(String key) {
    long now = nanoClock.getAsLong();
    TokenBucket bucket = buckets.get(key);
    if (bucket == null) {
      if (buckets.size() >= maxKeys) {
        sweep(now);
        if (buckets.size() >= maxKeys) {
          return timeForOneToken();
        }
      }
      bucket = buckets.computeIfAbsent(key, unused -> new TokenBucket(limit, now));
    }
    long wait = bucket.tryConsume(now);
    return wait == 0L ? Duration.ZERO : Duration.ofNanos(wait);
  }

  String name() {
    return name;
  }

  /** Number of keys currently held; for tests of the memory bound. */
  int trackedKeys() {
    return buckets.size();
  }

  // One thread wins the right to sweep per interval; the others go on without waiting.
  private void sweep(long now) {
    long previous = lastSweep.get();
    if (now - previous < SWEEP_INTERVAL_NANOS || !lastSweep.compareAndSet(previous, now)) {
      return;
    }
    buckets.values().removeIf(bucket -> bucket.isFull(now));
  }

  // What a refused new key is told to wait: the time one token takes to accrue.
  private Duration timeForOneToken() {
    return Duration.ofNanos(Math.max(1L, (long) Math.ceil(1 / limit.tokensPerNanosecond())));
  }
}
