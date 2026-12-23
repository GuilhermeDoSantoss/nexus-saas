package com.guilhermedosantoss.nexus.testsupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A clock tests move by hand, so time limits are exercised at their exact boundaries without
 * waiting ({@code IAM-06}).
 *
 * <p>It follows the real clock until a test moves it, and goes back to following it on {@link
 * #reset()}. A test that moves it must reset it (in a {@code finally} or an {@code @AfterEach}),
 * because the integration test context, and therefore this clock, is shared by every integration
 * test class. Always UTC: no decision may depend on the machine's time zone.
 */
public final class MutableClock extends Clock {

  private final AtomicReference<Duration> offset = new AtomicReference<>(Duration.ZERO);

  /** Moves the clock forward by {@code amount}, on top of earlier moves. */
  public void advance(Duration amount) {
    offset.accumulateAndGet(amount, Duration::plus);
  }

  /** Back to the real time. */
  public void reset() {
    offset.set(Duration.ZERO);
  }

  @Override
  public Instant instant() {
    return Instant.now().plus(offset.get());
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    throw new UnsupportedOperationException("The test clock is always UTC");
  }
}
