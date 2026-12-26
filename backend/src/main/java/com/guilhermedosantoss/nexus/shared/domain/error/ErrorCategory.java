package com.guilhermedosantoss.nexus.shared.domain.error;

/**
 * What kind of failure happened, from the caller's point of view and independently of any
 * transport.
 *
 * <p>The category answers "what can the caller do about it?". The composition root maps each
 * category to exactly one HTTP status; a use case never chooses a status. Adding a constant here
 * changes the public contract and requires updating that mapping and the error catalogue, which is
 * why the set is small and closed.
 */
public enum ErrorCategory {

  /**
   * A supplied value cannot be accepted by the model (malformed identifier, value out of range).
   * Sending the same request again cannot succeed.
   */
  INVALID_INPUT,

  /**
   * The caller is authenticated but may not perform the operation: its role does not allow it, the
   * organization is suspended (answered to its active members and linked service principals), or
   * the caller lacks what the operation requires (a service principal on a route for people, an
   * unverified e-mail address at invitation acceptance). Never used for a resource of another
   * tenant: that case is {@link #NOT_FOUND}, so the existence of the resource is not confirmed.
   */
  ACCESS_DENIED,

  /**
   * The resource does not exist or is not visible to the caller. A resource that belongs to another
   * tenant is always reported this way.
   */
  NOT_FOUND,

  /**
   * The request is well formed but conflicts with the current state: duplicate, exhausted quota,
   * invalid state transition, or an idempotency key reused with a different payload.
   */
  CONFLICT,

  /**
   * The caller acted on a stale version of the resource (optimistic concurrency). It must read the
   * current version before trying again.
   */
  PRECONDITION_FAILED,

  /**
   * A change that requires a precondition naming the version it was based on arrived without one
   * ({@code API-04}, RFC 6585). The caller must read the resource and send its version back.
   */
  PRECONDITION_REQUIRED,

  /**
   * A business rule rejects a well-formed request for a reason that is not a state conflict. Used
   * only where the API contract documents it.
   */
  RULE_VIOLATION,

  /**
   * A system the operation depends on did not answer. Whoever throws it must guarantee that
   * repeating the operation is safe, because the caller is told to retry later.
   */
  DEPENDENCY_UNAVAILABLE
}
