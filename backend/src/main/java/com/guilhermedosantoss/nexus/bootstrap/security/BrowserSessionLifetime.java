package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * How long a signed-in browser session may live ({@code IAM-06}).
 *
 * <p>Two independent limits. The idle limit ends a session nobody uses; every request renews it.
 * The absolute limit ends a session a fixed time after the sign-in, however active, so a stolen or
 * forgotten session cannot be kept alive forever by activity; nothing renews it. A limit is reached
 * at its exact instant: a request made at {@code start + limit} is already refused.
 *
 * <p>These limits govern the application's own session only. They do not end the identity
 * provider's single sign-on session, and they are unrelated to the lifetime of the tokens the
 * provider issued at sign-in (the browser surface never presents them again).
 *
 * @param idle how long a session may go without a request
 * @param absolute how long a session may exist after the sign-in; at least {@code idle}
 */
record BrowserSessionLifetime(Duration idle, Duration absolute) {

  BrowserSessionLifetime {
    Objects.requireNonNull(idle, "idle");
    Objects.requireNonNull(absolute, "absolute");
    if (idle.isNegative() || idle.isZero()) {
      throw new IllegalArgumentException("The idle session limit must be positive");
    }
    if (absolute.compareTo(idle) < 0) {
      throw new IllegalArgumentException(
          "The absolute session limit cannot be shorter than the idle limit");
    }
  }

  /**
   * Refuses a container session timeout shorter than the absolute limit. The container drops a
   * session once its own timeout passes without a request; if that came before the limits of this
   * class, the request after it would carry no session at all, answer {@code
   * auth.authentication_required} instead of {@code auth.session_expired}, and leave the stale
   * cookie in the browser. With the container holding every session at least until the absolute
   * limit, the browser chain is always the one that ends it.
   *
   * @throws IllegalStateException if {@code containerTimeout} is shorter than {@link #absolute()}
   */
  void requireContainerTimeoutCovers(Duration containerTimeout) {
    Objects.requireNonNull(containerTimeout, "containerTimeout");
    if (containerTimeout.compareTo(absolute) < 0) {
      throw new IllegalStateException(
          "The container session timeout must be at least the absolute session limit");
    }
  }

  /**
   * Whether a session signed in at {@code start}, last used at {@code lastUsed}, is over at {@code
   * now}.
   */
  boolean isOver(Instant start, Instant lastUsed, Instant now) {
    return !now.isBefore(start.plus(absolute)) || !now.isBefore(lastUsed.plus(idle));
  }
}
