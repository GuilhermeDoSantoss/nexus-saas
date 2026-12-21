package com.guilhermedosantoss.nexus.shared.domain.error;

import java.io.Serializable;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stable, machine-readable identifier of a failure, written as {@code <context>.<reason>} (for
 * example {@code projects.quota_exceeded}).
 *
 * <p>The code is part of the public API contract: clients branch on it, dashboards group by it and
 * support searches the logs for it. Once published, a code is never renamed and never reused with
 * another meaning; a new situation gets a new code. Human-readable texts may be reworded, the code
 * may not.
 *
 * <p>The format is restricted to lowercase ASCII so the value travels unescaped through JSON, log
 * pipelines and metric labels. An invalid code is a programming error, reported at construction.
 *
 * @param value the identifier, for example {@code organizations.slug_already_taken}
 */
public record ErrorCode(String value) implements Serializable {

  /** Upper bound that keeps a code usable as a metric label and as a log field. */
  private static final int MAX_LENGTH = 80;

  /** Two or more dot-separated segments in lowercase snake case, each starting with a letter. */
  private static final Pattern FORMAT =
      Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*(\\.[a-z][a-z0-9]*(_[a-z0-9]+)*)+");

  /**
   * Validates the format.
   *
   * @throws NullPointerException if {@code value} is null
   * @throws IllegalArgumentException if {@code value} does not follow the documented format
   */
  public ErrorCode {
    Objects.requireNonNull(value, "value");
    if (value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
      throw new IllegalArgumentException(
          "An error code must look like 'context.reason' in lowercase snake case, got: " + value);
    }
  }

  /** Factory that reads better than the constructor at the declaration site of a constant. */
  public static ErrorCode of(String value) {
    return new ErrorCode(value);
  }

  @Override
  public String toString() {
    return value;
  }
}
