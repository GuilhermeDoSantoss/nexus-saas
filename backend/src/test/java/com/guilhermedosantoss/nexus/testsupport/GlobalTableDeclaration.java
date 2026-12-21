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
 */
public record GlobalTableDeclaration(
    String purpose, Set<String> runtimeGrants, List<RuntimePolicy> runtimePolicies) {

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
  public static final Map<String, GlobalTableDeclaration> APPLICATION =
      Map.of(
          "identities",
          new GlobalTableDeclaration(
              "One row per (issuer, subject) of the identity provider; a person who works for"
                  + " several organizations is one identity with one membership in each (IAM-04)."
                  + " The runtime role only registers: it cannot list, change or delete identities"
                  + " and resolves one through lookup.identity_of_principal.",
              Set.of("INSERT(id)", "INSERT(issuer)", "INSERT(subject)"),
              List.of(new RuntimePolicy("a", null, "true"))));

  public GlobalTableDeclaration {
    runtimeGrants = Set.copyOf(runtimeGrants);
    runtimePolicies = List.copyOf(runtimePolicies);
  }
}
