package com.guilhermedosantoss.nexus.organizations.domain.organization;

/**
 * Whether an organization may operate on the platform.
 *
 * <p>This is the organization's own state and nothing else (decision GOV-15). It is deliberately
 * independent of the other states that can stop someone from working:
 *
 * <ul>
 *   <li>a <b>subscription</b> that is past due, suspended or expired (module {@code entitlements})
 *       limits what the organization may consume, not whether it exists;
 *   <li>a <b>membership</b> that is suspended or revoked stops one person in one organization;
 *   <li>an <b>identity</b> disabled at the identity provider stops one person everywhere.
 * </ul>
 *
 * <p>Folding them into one status would make one change (an unpaid invoice, for instance) silently
 * imply another (members locked out), which the Blueprint keeps as separate decisions. Who may
 * suspend or reactivate an organization, and what suspension blocks, is decided with the
 * organization administration capability (GOV-21); this type only names the states.
 */
public enum OrganizationStatus {
  /** The organization operates normally. Every organization is created in this state. */
  ACTIVE,
  /** The organization is stopped as a whole; its data is kept. */
  SUSPENDED
}
