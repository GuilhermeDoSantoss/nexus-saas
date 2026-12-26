package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;

/**
 * One rate limit (SEC-02, ADR-019): a caller may send {@code burst} requests at once and, after
 * that, {@code requests} requests per {@code per} on average.
 *
 * <p>Expressed as a sustained rate plus a burst because that is how the two kinds of legitimate
 * traffic differ: a page that loads fires several requests together, then the person reads; an
 * integration job sends a steady stream. The values and their justification live in {@code
 * application.yaml} and in {@code docs/security/RATE_LIMITING.md}.
 *
 * @param burst requests admitted back to back by a caller that was idle; at least one
 * @param requests requests admitted per {@code per} once the burst is spent; at least one
 * @param per period of the sustained rate; positive
 */
record RateLimit(int burst, int requests, Duration per) {

  RateLimit {
    Objects.requireNonNull(per, "per");
    if (burst < 1 || requests < 1) {
      throw new IllegalArgumentException("burst and requests must be at least 1");
    }
    if (per.isNegative() || per.isZero()) {
      throw new IllegalArgumentException("per must be positive");
    }
  }

  /** Sustained rate in tokens per nanosecond, the unit {@link TokenBucket} works in. */
  double tokensPerNanosecond() {
    return requests / (double) per.toNanos();
  }
}
