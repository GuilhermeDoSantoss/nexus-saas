package com.guilhermedosantoss.nexus.bootstrap.security;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Token bucket of one rate-limit key (SEC-02, ADR-019): holds up to {@code burst} tokens, gains
 * tokens continuously at the sustained rate and spends one per request.
 *
 * <p>Why a token bucket: it allows the short bursts a browser produces when a page loads (several
 * requests at once) while bounding the sustained rate, and its whole state is two numbers, so a
 * bucket per caller is cheap. A fixed window would allow twice the limit across a window boundary;
 * a sliding log would keep one timestamp per request.
 *
 * <p>Concurrency: the state is one immutable value swapped with compare-and-set, so concurrent
 * requests of the same caller never spend the same token twice and never block each other; a lost
 * race simply retries with the fresh state. No lock is held, and nothing here touches the database:
 * this is an admission control in front of the application, not a consistency mechanism (quota and
 * authorization stay in PostgreSQL).
 *
 * <p>Time comes from the caller in nanoseconds on any monotonic or wall scale. A time earlier than
 * the last one seen (a clock adjusted backwards, or a thread that read the clock before another one
 * committed) adds no tokens and never moves the stored instant backwards, so it can neither mint
 * tokens nor make a later request refill the same interval twice.
 */
final class TokenBucket {

  private final double burst;
  private final double tokensPerNanosecond;
  private final AtomicReference<State> state;

  /**
   * Creates a full bucket.
   *
   * @param limit capacity and sustained rate
   * @param now current time in nanoseconds
   */
  TokenBucket(RateLimit limit, long now) {
    this.burst = limit.burst();
    this.tokensPerNanosecond = limit.tokensPerNanosecond();
    this.state = new AtomicReference<>(new State(burst, now));
  }

  /**
   * Spends one token if one is available.
   *
   * @param now current time in nanoseconds
   * @return zero when the request is admitted; otherwise how many nanoseconds until a token is
   *     available (at least one), without spending anything
   */
  long tryConsume(long now) {
    while (true) {
      State current = state.get();
      double available = availableAt(current, now);
      if (available < 1) {
        return Math.max(1L, (long) Math.ceil((1 - available) / tokensPerNanosecond));
      }
      State next = new State(available - 1, Math.max(now, current.refilledAt()));
      if (state.compareAndSet(current, next)) {
        return 0L;
      }
    }
  }

  /**
   * Whether the bucket has refilled completely. A full bucket behaves exactly like a bucket that
   * does not exist yet, so dropping it loses nothing: that is what lets {@link RateLimiter} bound
   * its memory without ever giving a caller tokens it would not have had.
   */
  boolean isFull(long now) {
    return availableAt(state.get(), now) >= burst;
  }

  private double availableAt(State current, long now) {
    long elapsed = Math.max(0L, now - current.refilledAt());
    return Math.min(burst, current.tokens() + elapsed * tokensPerNanosecond);
  }

  /** Tokens left at the instant of the last refill. */
  private record State(double tokens, long refilledAt) {}
}
