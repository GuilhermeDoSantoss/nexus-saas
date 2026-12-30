package com.guilhermedosantoss.nexus.audit.application.dto;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The closed catalog of audit actions (AUD-04): every event the platform records, with the type of
 * resource it is about and the exact shape of that resource's identifier. A capability records an
 * event only by naming one of these constants, so a new action, a typo or a free-text value cannot
 * reach the trail without a change here, which the documentation conformance test then demands in
 * {@code docs/architecture/AUDIT.md} as well.
 *
 * <p>Why identifiers are UUIDs (or a pair of them) and nothing else: the trail is immutable, so
 * anything personal written into it can never be removed. An identifier shape that admits only
 * generated UUIDs keeps names, e-mail addresses, tokens, card numbers and any other free text out
 * by construction, not by review. The database enforces the same shape ({@code
 * audit_events_resource_id_identifier}), so a path that bypasses this catalog is refused too.
 *
 * <p>Adding an action: add a constant, add its row to the catalog table in {@code AUDIT.md}, and
 * record it inside the transaction of the change it describes. Removing or renaming one would
 * orphan events already stored: never do it, keep the old constant.
 */
public enum AuditAction {
  ORGANIZATION_PROVISIONED("organization.provisioned", "organization", IdentifierFormat.UUID),
  ORGANIZATION_RENAMED("organization.renamed", "organization", IdentifierFormat.UUID),
  // Written by the operator procedure public.change_organization_status (ORG-04), not by Java code:
  // listed so the catalog, the document and the trail's readers know every action that exists.
  // The actor is the platform operator's identifier, not a member.
  ORGANIZATION_SUSPENDED("organization.suspended", "organization", IdentifierFormat.UUID),
  ORGANIZATION_REACTIVATED("organization.reactivated", "organization", IdentifierFormat.UUID),
  MEMBERSHIP_ROLE_CHANGED("membership.role_changed", "membership", IdentifierFormat.UUID, true),
  MEMBERSHIP_REMOVED("membership.removed", "membership", IdentifierFormat.UUID),
  INVITATION_CREATED("invitation.created", "invitation", IdentifierFormat.UUID),
  INVITATION_REVOKED("invitation.revoked", "invitation", IdentifierFormat.UUID),
  INVITATION_REVOKED_ON_AUTHORITY_LOSS(
      "invitation.revoked_on_authority_loss", "invitation", IdentifierFormat.UUID),
  INVITATION_ACCEPTED("invitation.accepted", "invitation", IdentifierFormat.UUID),
  PROJECT_CREATED("project.created", "project", IdentifierFormat.UUID),
  PROJECT_UPDATED("project.updated", "project", IdentifierFormat.UUID),
  PROJECT_ARCHIVED("project.archived", "project", IdentifierFormat.UUID),
  PROJECT_MEMBER_ASSIGNED("project.member_assigned", "project_member", IdentifierFormat.UUID_PAIR),
  PROJECT_MEMBER_UNASSIGNED(
      "project.member_unassigned", "project_member", IdentifierFormat.UUID_PAIR),
  TASK_CREATED("task.created", "task", IdentifierFormat.UUID),
  TASK_UPDATED("task.updated", "task", IdentifierFormat.UUID),
  TASK_STATUS_CHANGED("task.status_changed", "task", IdentifierFormat.UUID),
  TASK_COMPLETED("task.completed", "task", IdentifierFormat.UUID),
  TASK_CANCELED("task.canceled", "task", IdentifierFormat.UUID),
  TASK_REOPENED("task.reopened", "task", IdentifierFormat.UUID),
  TASK_ASSIGNED("task.assigned", "task", IdentifierFormat.UUID),
  TASK_UNASSIGNED("task.unassigned", "task", IdentifierFormat.UUID),
  // Financial: recorded here and never listed by the general trail (see financial()).
  PAYMENT_CREATED("payment.created", "payment", IdentifierFormat.UUID),
  // The charge ended without buying anything: refused by the provider or the bank, or given up. The
  // organization gives it up, or the provider proves that it was never made, or a platform operator
  // finds it so there, or treats the wrong money that kept it open.
  PAYMENT_DECLINED("payment.declined", "payment", IdentifierFormat.UUID),
  PAYMENT_CANCELED("payment.canceled", "payment", IdentifierFormat.UUID),
  PAYMENT_EXPIRED("payment.expired", "payment", IdentifierFormat.UUID),
  PAYMENT_CONFIRMED("payment.confirmed", "payment", IdentifierFormat.UUID),
  // Money arrived and buys nothing: late, of another amount, or of a second purchase (GOV-39).
  PAYMENT_DIVERGENCE_DETECTED("payment.divergence_detected", "payment", IdentifierFormat.UUID),
  // What a person did about a payment (PAY-06, GOV-39). Written by the operator procedures of the
  // database, with the platform operator as the actor, as the two states of an organization are.
  PAYMENT_DIVERGENCE_TREATED("payment.divergence_treated", "payment", IdentifierFormat.UUID),
  PAYMENT_REFUND_RECORDED("payment.refund_recorded", "payment", IdentifierFormat.UUID),
  PAYMENT_CHARGEBACK_RECORDED("payment.chargeback_recorded", "payment", IdentifierFormat.UUID),
  PAYMENT_CHARGE_LOCATED("payment.charge_located", "payment", IdentifierFormat.UUID),
  // About the plan and not about the money, so the general trail shows it (FR-ENT-08): its
  // resource is the period, and never the payment that bought it.
  SUBSCRIPTION_ACTIVATED("subscription.activated", "subscription", IdentifierFormat.UUID),
  // The period reached its end and the organization is back on FREE. Nobody does it: it is written
  // a moment after it happened (ADR-012, decision D2).
  SUBSCRIPTION_EXPIRED("subscription.expired", "subscription", IdentifierFormat.UUID),
  // The period ended before its time, because its money left. Also written by a procedure, and also
  // shown: the people of the organization need to know that the plan changed, and not why.
  SUBSCRIPTION_SUSPENDED("subscription.suspended", "subscription", IdentifierFormat.UUID);

  /** The type of every event about money. The type and not each action, so none can forget it. */
  public static final String FINANCIAL_RESOURCE_TYPE = "payment";

  /**
   * The shapes a resource identifier may take. Lower-case canonical UUIDs, as {@code
   * UUID.toString()} writes them: one spelling per resource, so filtering by identifier is exact.
   */
  public enum IdentifierFormat {
    /** One generated identifier, as every resource has that is not an assignment. */
    UUID("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),
    /** {@code <project>:<identity>}: an assignment, which has no identifier of its own. */
    UUID_PAIR(
        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
            + ":[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final Pattern shape;

    IdentifierFormat(String regex) {
      this.shape = Pattern.compile(regex);
    }

    /** Whether {@code value} is an identifier of this shape; {@code null} never is. */
    public boolean accepts(String value) {
      return value != null && shape.matcher(value).matches();
    }
  }

  private final String code;
  private final String resourceType;
  private final IdentifierFormat identifierFormat;
  private final boolean carriesRoles;

  AuditAction(String code, String resourceType, IdentifierFormat identifierFormat) {
    this(code, resourceType, identifierFormat, false);
  }

  AuditAction(
      String code, String resourceType, IdentifierFormat identifierFormat, boolean carriesRoles) {
    this.code = code;
    this.resourceType = resourceType;
    this.identifierFormat = identifierFormat;
    this.carriesRoles = carriesRoles;
  }

  /** The value stored in {@code audit_events.action}, e.g. {@code membership.role_changed}. */
  public String code() {
    return code;
  }

  /** The value stored in {@code audit_events.resource_type}. */
  public String resourceType() {
    return resourceType;
  }

  public IdentifierFormat identifierFormat() {
    return identifierFormat;
  }

  /** Whether the event carries the previous and the new role; only a role change does. */
  public boolean carriesRoles() {
    return carriesRoles;
  }

  /**
   * Whether the event is about money. It is recorded like any other, and the general trail does not
   * show it to anybody: an ADMIN reads that trail and may not read payments ({@code GOV-25}). An
   * OWNER sees what happened to a payment in the payment itself.
   */
  public boolean financial() {
    return resourceType.equals(FINANCIAL_RESOURCE_TYPE);
  }

  /**
   * The resource identifier, checked against this action's shape.
   *
   * @throws IllegalArgumentException when it is not of that shape. The message does not repeat the
   *     value: a rejected identifier may be exactly the personal data this check keeps out, and
   *     messages reach logs
   */
  public String requireIdentifier(String resourceId) {
    Objects.requireNonNull(resourceId, "resourceId");
    if (!identifierFormat.accepts(resourceId)) {
      throw new IllegalArgumentException(
          "The resource identifier of " + code + " must be a " + identifierFormat);
    }
    return resourceId;
  }

  /** The action stored as {@code code}, if the catalog has it. */
  public static Optional<AuditAction> ofCode(String code) {
    return Arrays.stream(values()).filter(action -> action.code.equals(code)).findFirst();
  }
}
