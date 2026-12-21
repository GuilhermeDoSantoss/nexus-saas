package com.guilhermedosantoss.nexus.testsupport;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the lookup role ({@code nexus_lookup}) is allowed to own and read, declared object by
 * object ({@code ISO-03}, ADR-013).
 *
 * <p>Why a declaration: the restricted lookups are the only sanctioned path across tenants before a
 * tenant context exists. They are safe only while each one is exactly what was reviewed: a named
 * function with a fixed signature and result, reading named columns through read-only policies. The
 * catalog checks ({@link RestrictedLookupCatalog}, {@link TenantIsolationCatalog}) accept what is
 * declared here and report everything else, so a new function, a wider result, an extra column or a
 * write privilege for the lookup role fails the build until someone changes this declaration on
 * purpose, in a reviewed change. There is no exception by schema name or prefix.
 *
 * @param functions approved lookup functions: identity signature as {@code schema.name(argument
 *     types)} mapped to the result exactly as {@code pg_get_function_result} prints it; pinning the
 *     result makes a function that returns more columns a violation
 * @param readableColumns per table of the data schema, the only columns the lookup role may read
 */
public record ApprovedLookupAccess(
    Map<String, String> functions, Map<String, Set<String>> readableColumns) {

  /** The only policy shape the lookup role may receive: read-only, for itself alone. */
  static final String READ_POLICY_COMMAND = "r";

  /**
   * Stored form of {@code using (true)}. The policy does not narrow rows because the function does:
   * the lookup role only ever runs inside the approved functions, whose {@code WHERE} clause is the
   * restriction. Column grants narrow what a defect in a function could reveal.
   */
  static final String READ_POLICY_EXPRESSION = "true";

  /** Nothing approved: no lookup function exists and the lookup role reads nothing. */
  public static final ApprovedLookupAccess NONE = new ApprovedLookupAccess(Map.of(), Map.of());

  /**
   * What the migrated application schema may contain. Adding an entry is a security decision and
   * needs its own review, in the same change that creates the function or the grant.
   *
   * <ul>
   *   <li>{@code lookup.identity_of_principal}: the internal identifier of one authenticated
   *       principal, needed to register and resolve identities without giving the runtime role any
   *       read access to {@code identities} ({@code IAM-04}).
   *   <li>{@code identities (id, issuer, subject)}: what that function reads, and what the
   *       membership lookup will read when {@code tenants} and {@code memberships} exist ({@code
   *       ORG-01}, {@code ORG-02}).
   * </ul>
   */
  public static final ApprovedLookupAccess APPLICATION =
      new ApprovedLookupAccess(
          Map.of("lookup.identity_of_principal(text, text)", "uuid"),
          Map.of("identities", Set.of("id", "issuer", "subject")));

  public ApprovedLookupAccess {
    functions = Map.copyOf(functions);
    readableColumns = Map.copyOf(readableColumns);
  }

  boolean allowsRead(String table, String column) {
    return readableColumns.getOrDefault(table, Set.of()).contains(column);
  }

  /** A policy is accepted only on a declared table, for SELECT, permissive and unconditional. */
  boolean isApprovedReadPolicy(
      String table,
      String command,
      boolean permissive,
      List<String> roles,
      String using,
      String check) {
    return readableColumns.containsKey(table)
        && READ_POLICY_COMMAND.equals(command)
        && permissive
        && roles.equals(List.of(PostgresTestDatabase.LOOKUP_ROLE))
        && READ_POLICY_EXPRESSION.equals(using)
        && check == null;
  }
}
