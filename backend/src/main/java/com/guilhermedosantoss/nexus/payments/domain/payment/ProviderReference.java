package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The identifier that the provider gave to a charge: the only one it can be asked about, since the
 * provider has no query by our own reference (ADR-007, section 3).
 *
 * <p>Opaque: which of the identifiers of a provider it is, and what it looks like, is decided by
 * the adapter. The alphabet and the length are checked because the value comes from outside and
 * ends up in the path of a request, in a log and in a runbook command, where a slash, a line break
 * or a space would change the meaning of what surrounds it.
 *
 * @param value 1 to 64 letters, digits, hyphens or underscores
 */
public record ProviderReference(String value) {

  private static final Pattern SHAPE = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  public ProviderReference {
    Objects.requireNonNull(value, "value");
    if (!SHAPE.matcher(value).matches()) {
      // The value is not repeated: it is outside data that failed the check.
      throw new IllegalArgumentException("Not the identifier of a charge at the provider");
    }
  }
}
