package com.guilhermedosantoss.nexus.organizations.domain.invitation;

/**
 * Stored state of an invitation ({@code ACC-03}, domain rules section 5). Only {@link #PENDING}
 * changes, and only to one of the three terminal states; the database trigger {@code
 * invitations_guard_transition} enforces the same rule.
 */
public enum InvitationStatus {
  /**
   * Created, not yet used, revoked or marked expired. Past its expiry it is effectively expired.
   */
  PENDING,
  /** Used once by the intended recipient ({@code ACC-04}). */
  ACCEPTED,
  /** Cancelled by an OWNER or ADMIN. */
  REVOKED,
  /** Recorded as expired by an operation that found it past its expiry. */
  EXPIRED
}
