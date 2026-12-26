package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exactly what the owner of the organization lifecycle functions ({@code nexus_lifecycle}, {@code
 * ORG-04}, {@code GOV-35}) may do with each table, as reviewed with the migration that grants it.
 *
 * <p>The role has no login: its privileges are exercised only through the SECURITY DEFINER
 * functions that suspend, reactivate and inspect one organization. Each tenant-scoped policy uses
 * the canonical tenant expression, so the functions reach only the organization their transaction
 * binds. The catalog verifiers ({@link TenantIsolationCatalog}, {@link GlobalTableCatalog}) accept
 * these entries and nothing else for this role; {@code LifecycleAccessCatalogIntegrationTest}
 * proves the database holds every one of them and no other, so the declaration cannot drift from
 * the migration in either direction. Widening it is a security decision.
 */
public final class ApprovedLifecycleAccess {

  /** The owner role of the lifecycle functions. */
  public static final String ROLE = "nexus_lifecycle";

  /**
   * One policy as PostgreSQL stores it.
   *
   * @param command {@code r} (select), {@code a} (insert), {@code w} (update) or {@code *} (all)
   * @param using deparsed {@code USING} expression, or null when the command has none
   * @param check deparsed {@code WITH CHECK} expression, or null when the command has none
   */
  public record LifecyclePolicy(String command, String using, String check) {}

  /** Privileges per table, as {@code PRIVILEGE(column)}: column grants only, never table-wide. */
  public static final Map<String, Set<String>> GRANTS =
      Map.of(
          "tenants",
          Set.of(
              "SELECT(id)",
              "SELECT(status)",
              "SELECT(suspended_at)",
              "SELECT(suspension_reason)",
              "SELECT(version)",
              "UPDATE(status)",
              "UPDATE(suspended_at)",
              "UPDATE(suspension_reason)",
              "UPDATE(version)"),
          "organization_status_changes",
          Set.of(
              "SELECT(tenant_id)",
              "SELECT(id)",
              "SELECT(from_status)",
              "SELECT(to_status)",
              "SELECT(reason)",
              "SELECT(operator_id)",
              "SELECT(reference)",
              "SELECT(changed_at)",
              "INSERT(tenant_id)",
              "INSERT(id)",
              "INSERT(from_status)",
              "INSERT(to_status)",
              "INSERT(reason)",
              "INSERT(operator_id)",
              "INSERT(reference)",
              "INSERT(changed_at)"),
          "audit_events",
          Set.of(
              "INSERT(tenant_id)",
              "INSERT(id)",
              "INSERT(actor_identity_id)",
              "INSERT(actor_kind)",
              "INSERT(action)",
              "INSERT(resource_type)",
              "INSERT(resource_id)",
              "INSERT(occurred_at)",
              "INSERT(correlation_id)"),
          // UPDATE(status) exists only because PostgreSQL requires it to lock a row FOR SHARE; the
          // update policy's check is false, so no row can be changed through it.
          "platform_operators",
          Set.of(
              "SELECT(id)",
              "SELECT(handle)",
              "SELECT(status)",
              "SELECT(db_login)",
              "UPDATE(status)"));

  /** Policies per table, each permissive and for this role alone. */
  public static final Map<String, Set<LifecyclePolicy>> POLICIES =
      Map.of(
          "tenants",
          Set.of(
              new LifecyclePolicy(
                  "*",
                  TenantIsolationCatalog.TENANT_ROOT_EXPRESSION,
                  TenantIsolationCatalog.TENANT_ROOT_EXPRESSION)),
          "organization_status_changes",
          Set.of(
              new LifecyclePolicy(
                  "*",
                  TenantIsolationCatalog.CANONICAL_EXPRESSION,
                  TenantIsolationCatalog.CANONICAL_EXPRESSION)),
          "audit_events",
          Set.of(new LifecyclePolicy("a", null, TenantIsolationCatalog.CANONICAL_EXPRESSION)),
          "platform_operators",
          Set.of(
              new LifecyclePolicy("r", "true", null),
              new LifecyclePolicy("w", "(db_login = (SESSION_USER)::text)", "false")));

  private ApprovedLifecycleAccess() {}

  /** Whether {@code privilege} (as {@code PRIVILEGE(column)}) is declared for {@code table}. */
  public static boolean allowsGrant(String table, String privilege) {
    return GRANTS.getOrDefault(table, Set.of()).contains(privilege);
  }

  /** Whether a stored policy is exactly one declared for {@code table} and this role alone. */
  public static boolean allowsPolicy(
      String table,
      String command,
      boolean permissive,
      List<String> roles,
      String using,
      String check) {
    return permissive
        && roles.equals(List.of(ROLE))
        && POLICIES
            .getOrDefault(table, Set.of())
            .contains(new LifecyclePolicy(command, using, check));
  }
}
