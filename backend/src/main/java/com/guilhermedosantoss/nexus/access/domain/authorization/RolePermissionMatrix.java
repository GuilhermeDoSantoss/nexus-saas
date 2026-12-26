package com.guilhermedosantoss.nexus.access.domain.authorization;

import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.ASSIGNED_TO_PROJECT;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.GRANTED_ROLE_IS_NOT_OWNER;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.RESPONSIBLE_FOR_TASK;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.TARGET_IS_NOT_OWNER;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.allow;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.allowIf;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.deny;

import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Which role may perform which action inside its organization ({@code ACC-01}): the one place where
 * that is decided.
 *
 * <p><b>Source.</b> The scope of each role decided in {@code GOV-16} and the notes N1 to N5 of the
 * access matrix ({@code docs/product/ACCESS_CONTROL_MATRIX.md}), refined by the product decisions
 * of {@code GOV-25} on what {@code GOV-16} left open: who lists members and in which view, every
 * member reads the operational plan information, an OWNER may grant OWNER, a MEMBER still creates
 * no task and an ADMIN still reads no payment. Anything not written here is denied.
 *
 * <p><b>Shape.</b> One row per permission, one explicit cell per role, written as a table. There is
 * no role hierarchy and no inheritance: an OWNER may do something only because its cell says so,
 * not because it "is above" another role, and nothing is derived from the order of the enum
 * constants. Construction fails if any permission lacks a row or a row lacks a role, so a new
 * action or a new role cannot be granted by omission.
 *
 * <p><b>Conditions.</b> A conditional cell allows the action only when every condition holds for
 * the facts the use case verified. Missing facts satisfy nothing.
 *
 * <p>Immutable and thread-safe; a decision is two map lookups and at most two fact checks, with no
 * allocation.
 */
public final class RolePermissionMatrix {

  private static final RolePermissionMatrix STANDARD = buildStandard();

  private final Map<Permission, Map<TenantRole, Rule>> rows;

  /**
   * Validates and freezes a complete table.
   *
   * @throws IllegalStateException if a permission has no row or a row does not classify every role
   */
  RolePermissionMatrix(Map<Permission, Map<TenantRole, Rule>> rows) {
    for (Permission permission : Permission.values()) {
      Map<TenantRole, Rule> row = rows.get(permission);
      if (row == null) {
        throw new IllegalStateException("Permission without a row in the matrix: " + permission);
      }
      for (TenantRole role : TenantRole.values()) {
        if (row.get(role) == null) {
          throw new IllegalStateException(
              "Permission " + permission + " does not classify role " + role);
        }
      }
    }
    Map<Permission, Map<TenantRole, Rule>> frozen = new EnumMap<>(Permission.class);
    rows.forEach((permission, row) ->
        frozen.put(permission, Collections.unmodifiableMap(new EnumMap<>(row))));
    this.rows = Collections.unmodifiableMap(frozen);
  }

  /** The matrix of the platform. */
  public static RolePermissionMatrix standard() {
    return STANDARD;
  }

  /**
   * The decision for {@code role} performing {@code permission} on a resource described by {@code
   * facts}.
   *
   * @throws NullPointerException if an argument is null
   */
  public AuthorizationDecision decide(TenantRole role, Permission permission, ResourceFacts facts) {
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(permission, "permission");
    Objects.requireNonNull(facts, "facts");
    return rows.get(permission).get(role).decide(facts);
  }

  // Column order of every row: OWNER, ADMIN, MANAGER, MEMBER, VIEWER.
  private static RolePermissionMatrix buildStandard() {
    Map<Permission, Map<TenantRole, Rule>> rows = new EnumMap<>(Permission.class);

    // Organization, plan and payments: the OWNER only (GOV-16), except the operational plan
    // information, which every member reads (GOV-25, decision B), and the audit trail, which the
    // OWNER and the ADMIN read. Payments stay with the OWNER (GOV-25, decision E). Every member
    // reads the organization's basic data, the projection the list of their organizations already
    // shows them (UC-ORG-02, ORG-03); only the OWNER changes it (FR-ORG-06).
    row(rows, Permission.ORGANIZATION_READ, allow(), allow(), allow(), allow(), allow());
    row(rows, Permission.ORGANIZATION_UPDATE_SETTINGS, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.PLAN_READ_USAGE, allow(), allow(), allow(), allow(), allow());
    row(rows, Permission.PLAN_SUBSCRIBE, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.PAYMENT_READ, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.AUDIT_READ, allow(), allow(), deny(), deny(), deny());

    // Members and invitations (N1, N2, N3). An ADMIN never acts on an OWNER and never grants OWNER.
    // An OWNER may grant OWNER: an organization may have several (GOV-25, decision C). The
    // last-OWNER invariant is not a cell: the use case that changes memberships enforces it inside
    // its transaction, under a lock (ACC-02). Listing is not administering: the MANAGER sees roles
    // and status, the MEMBER only the collaboration view, the VIEWER neither (decision A).
    row(rows, Permission.MEMBER_LIST, allow(), allow(), allow(), deny(), deny());
    row(rows, Permission.MEMBER_LIST_COLLABORATORS, allow(), allow(), allow(), allow(), deny());
    // Those who invite see every invitation, OWNER ones included, so an ADMIN knows an address is
    // already invited; seeing is not revoking: an ADMIN still cannot revoke an OWNER invitation
    // (GOV-29, decided on 2026-12-23).
    row(rows, Permission.INVITATION_LIST, allow(), allow(), deny(), deny(), deny());
    row(
        rows,
        Permission.INVITATION_CREATE,
        allow(),
        allowIf(GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.INVITATION_REVOKE,
        allow(),
        allowIf(GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.MEMBER_CHANGE_ROLE,
        allow(),
        allowIf(TARGET_IS_NOT_OWNER, GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.MEMBER_REMOVE,
        allow(),
        allowIf(TARGET_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());

    // Projects (N4): OWNER and ADMIN on every project; MANAGER, MEMBER and VIEWER only on projects
    // they are assigned to; only the MANAGER of the three may change one.
    row(rows, Permission.PROJECT_CREATE, allow(), allow(), allow(), deny(), deny());
    row(
        rows,
        Permission.PROJECT_READ,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT));
    row(
        rows,
        Permission.PROJECT_UPDATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_ARCHIVE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_MANAGE_MEMBERS,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_READ_HISTORY,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());

    // Tasks (N4, N5, N6). A MEMBER changes only the status, its progress, of tasks it is
    // responsible for, and creates none (Q3). A VIEWER never writes and never holds a task.
    row(
        rows,
        Permission.TASK_READ,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT));
    row(
        rows,
        Permission.TASK_CREATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_UPDATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_ASSIGN,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_UPDATE_PROGRESS,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT, RESPONSIBLE_FOR_TASK),
        deny());
    // Every role but VIEWER may hold a task of a project it takes part in; even an OWNER must take
    // part, since the assignee is a participant of the project (tasks_assignee_fkey).
    row(
        rows,
        Permission.TASK_HOLD_ASSIGNMENT,
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        deny());

    return new RolePermissionMatrix(rows);
  }

  private static void row(
      Map<Permission, Map<TenantRole, Rule>> rows,
      Permission permission,
      Rule owner,
      Rule admin,
      Rule manager,
      Rule member,
      Rule viewer) {
    Map<TenantRole, Rule> row = new EnumMap<>(TenantRole.class);
    row.put(TenantRole.OWNER, owner);
    row.put(TenantRole.ADMIN, admin);
    row.put(TenantRole.MANAGER, manager);
    row.put(TenantRole.MEMBER, member);
    row.put(TenantRole.VIEWER, viewer);
    if (rows.put(permission, Collections.unmodifiableMap(row)) != null) {
      throw new IllegalStateException("Permission defined twice in the matrix: " + permission);
    }
  }
}
