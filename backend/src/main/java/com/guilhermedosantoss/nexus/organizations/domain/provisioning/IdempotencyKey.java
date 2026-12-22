package com.guilhermedosantoss.nexus.organizations.domain.provisioning;

import java.util.regex.Pattern;

/**
 * The {@code Idempotency-Key} a client sends with a creation: an opaque token, typically a UUID.
 *
 * <p>It only identifies an attempt within the authenticated identity; it never authorizes anything
 * (ADR-014). The format is narrow on purpose (16 to 128 letters, digits, {@code -} or {@code _}):
 * long enough to be unguessable, and unable to carry free text such as an e-mail into the database
 * or the logs. The database checks the same format. Its {@link #toString()} never reveals the
 * value.
 */
public record IdempotencyKey(String value) {

  private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{16,128}");

  public IdempotencyKey {
    if (value == null || !FORMAT.matcher(value).matches()) {
      throw new InvalidIdempotencyKeyException();
    }
  }

  public static IdempotencyKey of(String value) {
    return new IdempotencyKey(value);
  }

  @Override
  public String toString() {
    return "IdempotencyKey[redacted]";
  }
}
