package com.guilhermedosantoss.nexus.shared.domain.authorization;

/**
 * Outcome of asking whether a member may perform an action ({@code ACC-01}).
 *
 * <p>Two kinds of denial are told apart because they are answered differently (ADR-005): a role
 * that never allows the action is {@code 403}; a role that allows it only on resources the member
 * is attached to, asked about a resource it is not attached to, lets the owning module answer as it
 * documents, typically {@code 404} for a project the member cannot see. Both are denials; neither
 * may be treated as permission.
 */
public enum AuthorizationDecision {

  /** The role allows the action, unconditionally or with every condition satisfied. */
  ALLOWED,

  /** The role does not allow the action in this organization, whatever the resource. */
  DENIED_FOR_ROLE,

  /**
   * The role allows the action only under a condition on the resource, and the facts given do not
   * satisfy it (or do not state it).
   */
  DENIED_FOR_RESOURCE;

  /** Whether the action may proceed. */
  public boolean allowed() {
    return this == ALLOWED;
  }
}
