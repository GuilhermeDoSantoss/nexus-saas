package com.guilhermedosantoss.nexus.organizations.domain.membership;

/**
 * Whether a membership is in force.
 *
 * <p>Only {@link #ACTIVE} grants anything. {@link #REVOKED} keeps the row (who belonged, with which
 * role, until when) for audit and history. The approved state machine has exactly one way back:
 * accepting a <em>new</em> invitation reactivates the same row, because the key is (organization,
 * identity). That transition belongs to invitation acceptance ({@code ACC-04}, through {@code
 * Membership.rejoin}) and is audited there; nothing else leaves {@code REVOKED}, so nothing
 * reactivates a member by accident.
 *
 * <p>This is the state of the person's link to one organization, independent of the organization's
 * own state ({@code OrganizationStatus}, GOV-15) and of the subscription's.
 */
public enum MembershipStatus {
  ACTIVE,
  REVOKED
}
