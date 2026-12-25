package com.guilhermedosantoss.nexus.shared.domain.authorization;

/**
 * An action a member may ask to perform inside the organization of its tenant context ({@code
 * ACC-01}).
 *
 * <p>The catalogue is closed and explicit. Every constant is classified for every role by the
 * permission matrix of the {@code access} module; a constant added here without a classification
 * fails the application at startup and the build in the matrix tests, so a new action can never be
 * granted by omission. Nothing is compared as text: callers name a constant.
 *
 * <p>Permissions say what a role may do in general. Several of them are granted to some roles only
 * under a condition on the resource (a project the member is assigned to, a task the member is
 * responsible for, a target that is not an OWNER); the use case states the facts it verified with
 * {@link ResourceFacts} and the matrix evaluates the condition. Business invariants that depend on
 * other rows of the database, such as "never remove the last OWNER", are not permissions: the use
 * case that changes memberships enforces them inside its transaction.
 */
public enum Permission {

  // Organization, plan and payments

  /**
   * Read the organization's basic data: identifier, name, slug and status, the same projection
   * every member already receives in the list of their own organizations (UC-ORG-02). Nothing
   * administrative or financial.
   */
  ORGANIZATION_READ,

  /** Change the settings the organization may change (display name). */
  ORGANIZATION_UPDATE_SETTINGS,

  /**
   * Read the operational plan information: current plan, active project limit, used and available
   * projects. Never payments, provider references or payer data, which are {@link #PAYMENT_READ}.
   */
  PLAN_READ_USAGE,

  /** Contract the PRO plan, which creates a payment. */
  PLAN_SUBSCRIBE,

  /** Read payments and the payment history. */
  PAYMENT_READ,

  /** Read the audit trail of the organization. */
  AUDIT_READ,

  // Members and invitations

  /**
   * List the members with their role and membership status, the view of those who manage work. Not
   * permission to administer them.
   */
  MEMBER_LIST,

  /**
   * List the collaborators of the organization in the restricted collaboration view: public
   * identifier and display name only, never e-mail, issuer, subject or administrative data.
   */
  MEMBER_LIST_COLLABORATORS,

  /**
   * List the invitations of the organization, pending or not, including those for OWNER (GOV-29):
   * address, role, status, validity and who invited. Never the token or its hash.
   */
  INVITATION_LIST,

  /** Invite a person with a role. Facts: the invited role. */
  INVITATION_CREATE,

  /** Revoke a pending invitation. Facts: the invited role. */
  INVITATION_REVOKE,

  /** Change the role of a member. Facts: the member's current role and the new role. */
  MEMBER_CHANGE_ROLE,

  /** Remove a member. Facts: the member's current role. */
  MEMBER_REMOVE,

  // Projects

  /** Create a project. */
  PROJECT_CREATE,

  /** List and read projects. Facts: whether the member is assigned to the project. */
  PROJECT_READ,

  /** Update a project. Facts: whether the member is assigned to the project. */
  PROJECT_UPDATE,

  /** Archive a project. Facts: whether the member is assigned to the project. */
  PROJECT_ARCHIVE,

  /** Assign or remove members of a project. Facts: whether the member is assigned to it. */
  PROJECT_MANAGE_MEMBERS,

  /** Read the history of a project. Facts: whether the member is assigned to it. */
  PROJECT_READ_HISTORY,

  // Tasks

  /** List and read tasks. Facts: whether the member is assigned to the task's project. */
  TASK_READ,

  /** Create a task. Facts: whether the member is assigned to the project. */
  TASK_CREATE,

  /** Update any field of a task. Facts: whether the member is assigned to the project. */
  TASK_UPDATE,

  /** Assign or reassign the person responsible for a task. Facts: project assignment. */
  TASK_ASSIGN,

  /**
   * Update the status of a task, which is its progress (GOV-05), nothing else. Facts: project
   * assignment and whether the member is the person responsible for the task.
   */
  TASK_UPDATE_PROGRESS,

  /**
   * Be the person responsible for a task (TSK-03). Not an action the member asks for: the use case
   * that assigns a task, or reopens one, asks it about the assignee's role, so who may hold tasks
   * is decided by this matrix like everything else. Facts: whether the assignee takes part in the
   * task's project. A VIEWER reads and never holds a task: it could never move it.
   */
  TASK_HOLD_ASSIGNMENT
}
