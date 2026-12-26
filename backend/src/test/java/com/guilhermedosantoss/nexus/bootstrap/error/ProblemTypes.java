package com.guilhermedosantoss.nexus.bootstrap.error;

import java.util.Arrays;

/**
 * The {@code type} and {@code title} a problem of a given status and code carries, as {@link
 * ProblemDetailFactory} writes them. A test-side view of the package-private {@link ProblemType},
 * so the examples of the OpenAPI contract (API-03) show exactly what the API answers, from the same
 * table, instead of a copy that could drift.
 */
public final class ProblemTypes {

  private static final String VALIDATION_CODE = "request.validation_failed";

  private ProblemTypes() {}

  /** The type URI and title of {@code code} answered with {@code status}. */
  public static Description of(int status, String code) {
    if (VALIDATION_CODE.equals(code)) {
      return describe(ProblemType.VALIDATION_FAILED);
    }
    return Arrays.stream(ProblemType.values())
        .filter(type -> type != ProblemType.VALIDATION_FAILED)
        .filter(type -> type.status().value() == status)
        .findFirst()
        .map(ProblemTypes::describe)
        .orElseThrow(() -> new IllegalArgumentException("No problem type answers " + status));
  }

  private static Description describe(ProblemType type) {
    return new Description(type.uri().toString(), type.title());
  }

  /** A problem type as it appears in the body. */
  public record Description(String type, String title) {}
}
