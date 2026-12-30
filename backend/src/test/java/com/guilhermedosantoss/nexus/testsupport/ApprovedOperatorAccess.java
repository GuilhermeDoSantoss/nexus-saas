package com.guilhermedosantoss.nexus.testsupport;

import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.CANONICAL_EXPRESSION;
import static com.guilhermedosantoss.nexus.testsupport.TenantIsolationCatalog.TENANT_ROOT_EXPRESSION;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Exactly what one group of operator functions may do, as reviewed with the migration that creates
 * it: the owner of the functions, which privileges and policies it holds on each table, and who
 * executes them ({@code GOV-35}, {@code GOV-39}).
 *
 * <p>The owner has no login: its privileges are exercised only through its SECURITY DEFINER
 * functions. Each tenant-scoped policy uses the canonical tenant expression, so the functions reach
 * only the organization their transaction binds. The catalog verifiers ({@link
 * TenantIsolationCatalog}, {@link GlobalTableCatalog}) accept these entries and nothing else for
 * these roles; {@code OperatorAccessCatalogIntegrationTest} proves the database holds every one of
 * them and no other, so a declaration cannot drift from its migration in either direction. Widening
 * one is a security decision.
 *
 * @param owner the role that owns the functions
 * @param operators the group whose members execute them
 * @param functions the functions of the operators, as {@code name(argument types)}
 * @param helpers what those functions share and nobody else may execute
 * @param grants privileges per table, as {@code PRIVILEGE(column)}: column grants only, never
 *     table-wide
 * @param policies policies per table, each permissive and for the owner alone
 */
public record ApprovedOperatorAccess(
    String owner,
    String operators,
    Set<String> functions,
    Set<String> helpers,
    Map<String, Set<String>> grants,
    Map<String, Set<OwnerPolicy>> policies) {

  /**
   * One policy as PostgreSQL stores it.
   *
   * @param command {@code r} (select), {@code a} (insert), {@code w} (update) or {@code *} (all)
   * @param using deparsed {@code USING} expression, or null when the command has none
   * @param check deparsed {@code WITH CHECK} expression, or null when the command has none
   */
  public record OwnerPolicy(String command, String using, String check) {}

  // What both owners do with the registry. UPDATE(status) exists only because PostgreSQL requires
  // it to lock a row FOR SHARE; the check of the update policy is false, so no row can be changed.
  private static final Set<String> REGISTRY_GRANTS =
      Set.of(
          "SELECT(id)", "SELECT(handle)", "SELECT(status)", "SELECT(db_login)", "UPDATE(status)");

  private static final Set<OwnerPolicy> REGISTRY_POLICIES =
      Set.of(
          new OwnerPolicy("r", "true", null),
          new OwnerPolicy("w", "(db_login = (SESSION_USER)::text)", "false"));

  private static final Set<String> AUDIT_GRANTS =
      columns(
          "INSERT",
          "tenant_id",
          "id",
          "actor_identity_id",
          "actor_kind",
          "action",
          "resource_type",
          "resource_id",
          "occurred_at",
          "correlation_id");

  private static final OwnerPolicy AUDIT_POLICY = new OwnerPolicy("a", null, CANONICAL_EXPRESSION);

  private static final OwnerPolicy WITHIN_THE_ORGANIZATION =
      new OwnerPolicy("*", CANONICAL_EXPRESSION, CANONICAL_EXPRESSION);

  /** Suspend, reactivate and inspect one organization ({@code ORG-04}, {@code GOV-35}). */
  public static final ApprovedOperatorAccess ORGANIZATION_LIFECYCLE =
      new ApprovedOperatorAccess(
          "nexus_lifecycle",
          "nexus_platform_operator",
          Set.of(
              "change_organization_status(uuid,text,text,text)",
              "organization_lifecycle_status(uuid)",
              "organization_lifecycle_history(uuid)"),
          Set.of(),
          Map.of(
              "tenants",
              union(
                  columns("SELECT", "id", "status", "suspended_at", "suspension_reason", "version"),
                  columns("UPDATE", "status", "suspended_at", "suspension_reason", "version")),
              "organization_status_changes",
              readAndWritten(
                  "tenant_id",
                  "id",
                  "from_status",
                  "to_status",
                  "reason",
                  "operator_id",
                  "reference",
                  "changed_at"),
              "audit_events",
              AUDIT_GRANTS,
              "platform_operators",
              REGISTRY_GRANTS),
          Map.of(
              "tenants",
              Set.of(new OwnerPolicy("*", TENANT_ROOT_EXPRESSION, TENANT_ROOT_EXPRESSION)),
              "organization_status_changes",
              Set.of(WITHIN_THE_ORGANIZATION),
              "audit_events",
              Set.of(AUDIT_POLICY),
              "platform_operators",
              REGISTRY_POLICIES));

  /**
   * Treat a payment that the platform could not settle ({@code PAY-06}, {@code GOV-39}).
   *
   * <p>Three policies say what this owner is for. A payment that it writes is {@code CANCELED},
   * never confirmed; a period that it writes is {@code SUSPENDED}, never active; and the usage
   * counter is only locked.
   */
  public static final ApprovedOperatorAccess PAYMENT_OPERATIONS =
      new ApprovedOperatorAccess(
          "nexus_payment_operations",
          "nexus_payment_operator",
          Set.of(
              "treat_payment_divergence(uuid,uuid,text,text)",
              "record_payment_reversal(uuid,uuid,text,text)",
              "locate_payment_charge(uuid,uuid,text,text)",
              "close_uncharged_payment(uuid,uuid,text)",
              "payments_to_treat()",
              "payment_to_treat(uuid,uuid)",
              "payment_treatment_history(uuid,uuid)"),
          Set.of(
              "acting_payment_operator()",
              "record_payment_operation(uuid,uuid,text,text,uuid,timestampwithtimezone,text)"),
          Map.of(
              "usage",
              Set.of("SELECT(tenant_id)", "UPDATE(updated_at)"),
              "subscriptions",
              union(
                  columns("SELECT", "tenant_id", "id", "status", "ends_at", "payment_id"),
                  columns("UPDATE", "status")),
              "payments",
              union(
                  columns(
                      "SELECT",
                      "tenant_id",
                      "id",
                      "amount_cents",
                      "currency",
                      "method",
                      "status",
                      "provider",
                      "provider_reference",
                      "expires_at",
                      "confirmed_at",
                      "created_at"),
                  columns("UPDATE", "status", "pix_code")),
              "payment_status_changes",
              readAndWritten(
                  "tenant_id", "payment_id", "version", "from_status", "to_status", "changed_at"),
              "payment_divergences",
              columns(
                  "SELECT",
                  "tenant_id",
                  "id",
                  "payment_id",
                  "provider_reference",
                  "amount_cents",
                  "currency",
                  "reason",
                  "detected_at"),
              "payment_checks",
              union(
                  columns("SELECT", "tenant_id", "payment_id", "next_check_at", "located_charge"),
                  columns("UPDATE", "next_check_at", "located_charge", "located_at")),
              "payment_treatments",
              readAndWritten(
                  "tenant_id",
                  "id",
                  "payment_id",
                  "kind",
                  "divergence_id",
                  "outcome",
                  "provider_reference",
                  "operator_id",
                  "reference",
                  "treated_at"),
              "audit_events",
              AUDIT_GRANTS,
              "platform_operators",
              REGISTRY_GRANTS),
          Map.of(
              "usage",
              Set.of(new OwnerPolicy("*", CANONICAL_EXPRESSION, "false")),
              "subscriptions",
              Set.of(
                  new OwnerPolicy(
                      "*",
                      CANONICAL_EXPRESSION,
                      "(" + CANONICAL_EXPRESSION + " AND (status = 'SUSPENDED'::text))")),
              "payments",
              Set.of(
                  new OwnerPolicy(
                      "*",
                      CANONICAL_EXPRESSION,
                      "(" + CANONICAL_EXPRESSION + " AND (status = 'CANCELED'::text))")),
              "payment_status_changes",
              Set.of(WITHIN_THE_ORGANIZATION),
              "payment_divergences",
              Set.of(new OwnerPolicy("r", CANONICAL_EXPRESSION, null)),
              "payment_checks",
              Set.of(WITHIN_THE_ORGANIZATION),
              "payment_treatments",
              Set.of(WITHIN_THE_ORGANIZATION),
              "audit_events",
              Set.of(AUDIT_POLICY),
              "platform_operators",
              REGISTRY_POLICIES));

  /** Every group of operator functions of the platform. */
  public static final List<ApprovedOperatorAccess> ALL =
      List.of(ORGANIZATION_LIFECYCLE, PAYMENT_OPERATIONS);

  /**
   * Whether {@code privilege} (as {@code PRIVILEGE(column)}) on {@code table} is declared for
   * {@code grantee}, the owner of some group of functions.
   */
  public static boolean allowsGrant(String grantee, String table, String privilege) {
    return ALL.stream()
        .filter(access -> access.owner.equals(grantee))
        .anyMatch(access -> access.grants.getOrDefault(table, Set.of()).contains(privilege));
  }

  /** Whether a stored policy is exactly one declared for {@code table} and one owner alone. */
  public static boolean allowsPolicy(
      String table,
      String command,
      boolean permissive,
      List<String> roles,
      String using,
      String check) {
    return permissive
        && ALL.stream()
            .filter(access -> roles.equals(List.of(access.owner)))
            .anyMatch(access ->
                access
                    .policies
                    .getOrDefault(table, Set.of())
                    .contains(new OwnerPolicy(command, using, check)));
  }

  @Override
  public String toString() {
    return owner;
  }

  private static Set<String> columns(String privilege, String... names) {
    return Stream.of(names)
        .map(name -> privilege + "(" + name + ")")
        .collect(Collectors.toUnmodifiableSet());
  }

  private static Set<String> readAndWritten(String... names) {
    return union(columns("SELECT", names), columns("INSERT", names));
  }

  private static Set<String> union(Set<String> some, Set<String> others) {
    return Stream.concat(some.stream(), others.stream()).collect(Collectors.toUnmodifiableSet());
  }
}
