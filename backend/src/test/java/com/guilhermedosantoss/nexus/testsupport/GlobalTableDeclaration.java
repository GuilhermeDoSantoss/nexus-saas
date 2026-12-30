package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Why one table of the application schema has no {@code tenant_id}, and exactly what the runtime
 * role may do with it ({@code ISO-04}).
 *
 * <p>Why a declaration: a table without {@code tenant_id} cannot carry the canonical tenant policy,
 * so the tenant isolation check ({@link TenantIsolationCatalog}) can only ask whether it is
 * declared global. Declared alone, a global table would escape every rule: a {@code SELECT} grant
 * or a {@code USING (true)} policy for the runtime role would expose every row of every customer.
 * {@link GlobalTableCatalog} holds each declared table to this record, both ways: anything granted
 * that is not declared, and anything declared that is not granted, is a violation. The lookup
 * role's reads are not declared here; they belong to {@link ApprovedLookupAccess}.
 *
 * @param purpose why the table is global; read in review, never by the check
 * @param runtimeGrants every privilege of the runtime role, as {@code PRIVILEGE} for a table-level
 *     grant or {@code PRIVILEGE(column)} for a column-level one
 * @param runtimePolicies every policy of the runtime role, permissive and for that role alone
 * @param writerGrants every privilege of the display name writer role ({@code
 *     nexus_profile_writer}, ADR-015), same notation; empty for every table but {@code identities}
 * @param writerPolicies every policy of the display name writer role
 */
public record GlobalTableDeclaration(
    String purpose,
    Set<String> runtimeGrants,
    List<RuntimePolicy> runtimePolicies,
    Set<String> writerGrants,
    List<RuntimePolicy> writerPolicies) {

  /** A global table the display name writer does not touch. */
  public GlobalTableDeclaration(
      String purpose, Set<String> runtimeGrants, List<RuntimePolicy> runtimePolicies) {
    this(purpose, runtimeGrants, runtimePolicies, Set.of(), List.of());
  }

  /**
   * One policy as PostgreSQL stores it.
   *
   * @param command {@code r} (select), {@code a} (insert), {@code w} (update), {@code d} (delete)
   *     or {@code *} (all)
   * @param using deparsed {@code USING} expression, or null when the command has none
   * @param check deparsed {@code WITH CHECK} expression, or null when the command has none
   */
  public record RuntimePolicy(String command, String using, String check) {}

  /**
   * The global tables of the migrated application schema. Adding a table, or widening one, is a
   * security decision reviewed with the change that makes it.
   */
  /**
   * The one global table whose rows the runtime role may read (ADR-014, GOV-24): the plan catalog.
   * The exception is by name; {@link GlobalTableCatalog} reports any other declaration that grants
   * the runtime role a read, so the exception cannot become a precedent by copy and paste.
   */
  public static final String NOMINAL_CATALOG_READ = "plans";

  public static final Map<String, GlobalTableDeclaration> APPLICATION =
      Map.of(
          "identities",
          new GlobalTableDeclaration(
              "One row per (issuer, subject) of the identity provider; a person who works for"
                  + " several organizations is one identity with one membership in each (IAM-04)."
                  + " The runtime role only registers: it cannot list, change or delete identities"
                  + " and resolves one through lookup.identity_of_principal. The display name"
                  + " (GOV-27, ADR-015) is changed only by identity_profile.record_display_name,"
                  + " owned by the writer role, which finds the row by issuer and subject and"
                  + " changes nothing but the display name.",
              Set.of("INSERT(id)", "INSERT(issuer)", "INSERT(subject)"),
              List.of(new RuntimePolicy("a", null, "true")),
              Set.of(
                  "SELECT(issuer)",
                  "SELECT(subject)",
                  "SELECT(display_name)",
                  "UPDATE(display_name)"),
              List.of(
                  new RuntimePolicy("r", "true", null), new RuntimePolicy("w", "true", "true"))),
          NOMINAL_CATALOG_READ,
          new GlobalTableDeclaration(
              "The product's plan catalog, the same for every organization and free of customer,"
                  + " personal or private financial data (ENT-01); the price is the public price of"
                  + " the plan (PAY-01, GOV-38). The named read exception of"
                  + " ADR-014: the runtime role selects the catalog columns and writes nothing; the"
                  + " catalog changes only by migration.",
              Set.of(
                  "SELECT(code)",
                  "SELECT(active_project_limit)",
                  "SELECT(requires_payment)",
                  "SELECT(price_cents)",
                  "SELECT(currency)",
                  "SELECT(period_days)"),
              List.of(new RuntimePolicy("r", "true", null))),
          "platform_operators",
          new GlobalTableDeclaration(
              "The platform operators allowed to suspend and reactivate organizations (ORG-04,"
                  + " GOV-21, GOV-35) or to treat payments (PAY-06, GOV-39), each tied to one"
                  + " PostgreSQL login. Written only by the database administrator through the"
                  + " runbooks; read by the owners of the operator functions"
                  + " (ApprovedOperatorAccess). The runtime role has no"
                  + " privilege and no policy on it, so the application can neither list operators"
                  + " nor make one.",
              Set.of(),
              List.of()),
          "provisioning_requests",
          new GlobalTableDeclaration(
              "The idempotency record of organization provisioning (ORG-02, ADR-014): it exists"
                  + " before the organization does and tells who created which organization. The"
                  + " runtime role only registers a request for the organization its transaction is"
                  + " bound to, never reads the table, and learns a previous result only through"
                  + " lookup.provisioning_result, for its own identity and key.",
              Set.of(
                  "INSERT(identity_id)",
                  "INSERT(operation)",
                  "INSERT(idempotency_key)",
                  "INSERT(payload_hash)",
                  "INSERT(organization_id)"),
              List.of(
                  new RuntimePolicy(
                      "a",
                      null,
                      "(organization_id = (NULLIF(current_setting('app.tenant_id'::text, true),"
                          + " ''::text))::uuid)"))));

  public GlobalTableDeclaration {
    runtimeGrants = Set.copyOf(runtimeGrants);
    runtimePolicies = List.copyOf(runtimePolicies);
    writerGrants = Set.copyOf(writerGrants);
    writerPolicies = List.copyOf(writerPolicies);
  }
}
