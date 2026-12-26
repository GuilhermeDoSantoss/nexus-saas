package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;
import java.time.Duration;
import java.util.Objects;

/**
 * The caller exhausted one of its rate limits (SEC-02, ADR-019). Answered {@code 429
 * request.rate_limited} with {@code Retry-After}.
 *
 * <p>Neither the limit nor the key that was exhausted is published: the caller learns only how long
 * to wait, which is all a well-behaved client needs and nothing an attacker can use to map the
 * limits per route. The message is fixed.
 */
public final class RequestRateLimitedException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  /** Whole seconds to wait, as {@code Retry-After} carries them (RFC 9110, section 10.2.3). */
  private final long retryAfterSeconds;

  /**
   * Creates the exception.
   *
   * @param wait time until the exhausted limit admits a request again; rounded up to whole seconds
   *     and never below one, so a client that waits exactly that long is admitted
   */
  public RequestRateLimitedException(Duration wait) {
    super("Request rate limited", null, false, false);
    Objects.requireNonNull(wait, "wait");
    long seconds = wait.toSeconds() + (wait.toNanosPart() > 0 ? 1 : 0);
    this.retryAfterSeconds = Math.max(1L, seconds);
  }

  long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
