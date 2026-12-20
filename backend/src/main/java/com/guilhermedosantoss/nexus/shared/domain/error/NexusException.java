package com.guilhermedosantoss.nexus.shared.domain.error;

import java.util.Objects;

/**
 * Base class of every failure that domain and application code report on purpose.
 *
 * <p>It exists so that the composition root can translate any business failure into a response
 * without knowing each concrete exception: the {@link #code()} identifies the situation, the {@link
 * #category()} says how the caller may react, and {@link #detail()} explains it. Domain failures
 * (invariants of aggregates and value objects) and application failures (authorization, missing
 * resources, stale versions) extend this same class; they are told apart by the package they live
 * in and by their category, not by a parallel hierarchy.
 *
 * <p><strong>The detail is public.</strong> It is returned to API callers as written. It must
 * describe the situation in terms the caller already knows and must never contain data of another
 * tenant, SQL, internal identifiers, credentials or payment data. Diagnostic context belongs in the
 * log entry, which is correlated with the response by the correlation id.
 *
 * <p>Anything that is not a deliberate business failure (a bug, a broken invariant of the code
 * itself) must not extend this class: it is reported as an unexpected error and hides its message
 * from the caller.
 */
public abstract class NexusException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final ErrorCode code;
  private final ErrorCategory category;

  /**
   * Creates a failure.
   *
   * @param code stable identifier of the situation
   * @param category how the caller may react
   * @param detail explanation that is safe to show to the caller
   */
  protected NexusException(ErrorCode code, ErrorCategory category, String detail) {
    this(code, category, detail, null);
  }

  /**
   * Creates a failure caused by another exception. The cause is never exposed to the caller. It is
   * also not logged by the edge unless the failure is reported as a server error: a module that
   * needs the cause in the log for a client error logs it where the failure is raised.
   *
   * @param code stable identifier of the situation
   * @param category how the caller may react
   * @param detail explanation that is safe to show to the caller
   * @param cause underlying exception, or {@code null}
   */
  protected NexusException(ErrorCode code, ErrorCategory category, String detail, Throwable cause) {
    super(Objects.requireNonNull(detail, "detail"), cause);
    this.code = Objects.requireNonNull(code, "code");
    this.category = Objects.requireNonNull(category, "category");
  }

  /** Stable identifier of the situation; part of the public API contract. */
  public final ErrorCode code() {
    return code;
  }

  /** How the caller may react; decides the HTTP status at the edge. */
  public final ErrorCategory category() {
    return category;
  }

  /** Explanation that is safe to show to the caller. Same text as {@link #getMessage()}. */
  public final String detail() {
    return getMessage();
  }
}
