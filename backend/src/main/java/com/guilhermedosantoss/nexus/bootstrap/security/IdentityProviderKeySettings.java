package com.guilhermedosantoss.nexus.bootstrap.security;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Limits on how the application obtains the identity provider's signing keys.
 *
 * <p>Every value bounds a cost an anonymous client could otherwise impose: how long a request
 * thread may wait for the provider, how often the provider may be asked, how much data is read and
 * for how long keys are trusted without being confirmed. The defaults live in {@code
 * application.yaml}, next to the other security settings, so a deployment reads them in one place.
 *
 * <p>The constructor refuses inconsistent combinations at startup instead of running with a bound
 * that silently does not hold. In particular a single attempt (connection plus read) must fit
 * inside the minimum refresh interval; otherwise the interval would not limit anything.
 *
 * @param connectTimeout maximum time to open the connection to the key-set endpoint
 * @param readTimeout maximum time to wait for data once connected
 * @param sizeLimit largest key-set document accepted
 * @param timeToLive age after which held keys are refreshed before being used again
 * @param minimumRefreshInterval minimum time between two attempts to fetch the key set, whatever
 *     triggered them (expiry, unknown key id, previous failure)
 * @param maximumStaleness how long held keys may still be used while every refresh fails; after
 *     that, tokens are refused as "provider unavailable" instead of being checked against keys the
 *     provider may have withdrawn
 */
@ConfigurationProperties("nexus.security.identity-provider-keys")
record IdentityProviderKeySettings(
    Duration connectTimeout,
    Duration readTimeout,
    DataSize sizeLimit,
    Duration timeToLive,
    Duration minimumRefreshInterval,
    Duration maximumStaleness) {

  IdentityProviderKeySettings {
    requirePositive(connectTimeout, "connect-timeout");
    requirePositive(readTimeout, "read-timeout");
    requirePositive(timeToLive, "time-to-live");
    requirePositive(minimumRefreshInterval, "minimum-refresh-interval");
    requirePositive(maximumStaleness, "maximum-staleness");
    Objects.requireNonNull(sizeLimit, "size-limit");
    if (sizeLimit.toBytes() <= 0 || sizeLimit.toBytes() > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("size-limit must be between 1 byte and 2 GiB");
    }
    if (attemptBudget(connectTimeout, readTimeout).compareTo(minimumRefreshInterval) >= 0) {
      throw new IllegalArgumentException(
          "connect-timeout plus read-timeout must be shorter than minimum-refresh-interval");
    }
    if (timeToLive.compareTo(maximumStaleness) > 0) {
      throw new IllegalArgumentException("time-to-live must not exceed maximum-staleness");
    }
  }

  /**
   * Connect timeout plus read timeout: the expected length of one fetch, and the base of how long a
   * caller waits for someone else's refresh. Not a hard cap on the fetch itself: the read timeout
   * applies to each read rather than to the whole response, and DNS resolution is not covered.
   * Waiters stay bounded anyway: they wait for the attempt lock only this long (plus a margin) and
   * then fail as unavailable.
   */
  Duration attemptBudget() {
    return attemptBudget(connectTimeout, readTimeout);
  }

  private static Duration attemptBudget(Duration connect, Duration read) {
    return connect.plus(read);
  }

  private static void requirePositive(Duration value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isNegative() || value.isZero()) {
      throw new IllegalArgumentException(name + " must be positive");
    }
  }
}
