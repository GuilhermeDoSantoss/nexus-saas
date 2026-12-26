package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Grant;
import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Policy;
import com.guilhermedosantoss.nexus.testsupport.GlobalTableDeclaration.RuntimePolicy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Holds every declared global table to its {@link GlobalTableDeclaration} ({@code ISO-04}).
 *
 * <p>What it protects: a global table is the one place where Row-Level Security cannot fall back on
 * the tenant: whatever the runtime role may read there, it may read for every customer. The tenant
 * isolation check accepts such a table only because it is declared; this check makes the
 * declaration binding, rule by rule (one {@link Rule} each): the table exists, is under {@code
 * ENABLE} and {@code FORCE} Row-Level Security, is owned by the migration role, and grants the
 * runtime role exactly the declared privileges through exactly the declared policies. The lookup
 * role's reads are accepted only as declared in {@link ApprovedLookupAccess}; every other role, and
 * PUBLIC, may hold nothing.
 *
 * <p>Test support only. Catalog tables are readable by any role.
 */
public final class GlobalTableCatalog {

  private GlobalTableCatalog() {}

  /** One broken rule on one declared table. */
  public record Violation(String table, Rule rule, String detail) {

    @Override
    public String toString() {
      return table + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** The declaration, rule by rule. Each constant names the exposure it prevents. */
  public enum Rule {
    /** A declared table that does not exist: the declaration no longer describes the schema. */
    GLOBAL_TABLE_MISSING,
    /** Without it, any grant exposes every row: no policy is evaluated at all. */
    GLOBAL_TABLE_RLS_NOT_ENABLED,
    /** Without it, the owner reads and writes every row without any policy. */
    GLOBAL_TABLE_RLS_NOT_FORCED,
    /** The owner can drop the policies; only the migration role may be one. */
    GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE,
    /** A privilege nobody declared: a read of every customer's rows, a write, or PUBLIC. */
    GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED,
    /** A policy nobody declared: for permissive policies, one more is one more way in. */
    GLOBAL_TABLE_POLICY_NOT_DECLARED,
    /** Declared but not in place: the documented access model is not the real one. */
    GLOBAL_TABLE_DECLARED_ACCESS_MISSING,
    /**
     * A declaration that lets the runtime role read a global table other than the plan catalog:
     * whatever it reads there, it reads for every customer. Declaring it does not make it allowed
     * (ADR-014: the catalog read is a named exception, not a shape to reuse).
     */
    GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL
  }

  /**
   * Every violation of the declarations, in {@code schema}.
   *
   * @param declared the global tables of the schema and what the runtime role may do with each
   * @param lookupAccess the lookup role's reads that are approved; checked in full by {@link
   *     RestrictedLookupCatalog}, accepted here
   */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Map<String, GlobalTableDeclaration> declared,
      ApprovedLookupAccess lookupAccess)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    for (Map.Entry<String, GlobalTableDeclaration> entry : declared.entrySet()) {
      checkTable(connection, schema, entry.getKey(), entry.getValue(), lookupAccess, violations);
    }
    return violations;
  }

  private static void checkTable(
      Connection connection,
      String schema,
      String table,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.oid, c.relrowsecurity, c.relforcerowsecurity, pg_get_userbyid(c.relowner)
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and c.relname = ? and c.relkind in ('r', 'p')
            """)) {
      statement.setString(1, schema);
      statement.setString(2, table);
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_MISSING, ""));
          return;
        }
        long oid = row.getLong(1);
        if (!row.getBoolean(2)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RLS_NOT_ENABLED, ""));
        }
        if (!row.getBoolean(3)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RLS_NOT_FORCED, ""));
        }
        String owner = row.getString(4);
        if (!PostgresTestDatabase.MIGRATION_ROLE.equals(owner)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_OWNER_NOT_MIGRATION_ROLE, owner));
        }
        if (declaresRuntimeRead(declaration)
            && !GlobalTableDeclaration.NOMINAL_CATALOG_READ.equals(table)) {
          violations.add(new Violation(table, Rule.GLOBAL_TABLE_RUNTIME_READ_NOT_NOMINAL, ""));
        }
        checkGrants(connection, table, oid, owner, declaration, lookupAccess, violations);
        checkPolicies(connection, table, oid, declaration, lookupAccess, violations);
      }
    }
  }

  /** Whether the declaration gives the runtime role any read: a SELECT grant or a read policy. */
  private static boolean declaresRuntimeRead(GlobalTableDeclaration declaration) {
    return declaration.runtimeGrants().stream().anyMatch(grant -> grant.startsWith("SELECT"))
        || declaration.runtimePolicies().stream()
            .anyMatch(policy -> policy.command().equals("r") || policy.command().equals("*"));
  }

  private static void checkGrants(
      Connection connection,
      String table,
      long oid,
      String owner,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    Set<String> granted = new HashSet<>();
    Set<String> writerGranted = new HashSet<>();
    for (Grant grant : CatalogReader.grants(connection, oid)) {
      if (grant.grantee().equals(owner)) {
        continue;
      }
      boolean approvedLookupRead =
          grant.grantee().equals(PostgresTestDatabase.LOOKUP_ROLE)
              && grant.privilege().equals("SELECT")
              && !grant.column().isEmpty()
              && lookupAccess.allowsRead(table, grant.column());
      if (approvedLookupRead) {
        continue;
      }
      String privilege =
          grant.privilege() + (grant.column().isEmpty() ? "" : "(" + grant.column() + ")");
      // The owner of the lifecycle functions (GOV-35) reads the operator registry; its exact
      // privileges are declared in ApprovedLifecycleAccess.
      if (grant.grantee().equals(ApprovedLifecycleAccess.ROLE)
          && ApprovedLifecycleAccess.allowsGrant(table, privilege)) {
        continue;
      }
      if (grant.grantee().equals(PostgresTestDatabase.RUNTIME_ROLE)
          && declaration.runtimeGrants().contains(privilege)) {
        granted.add(privilege);
      } else if (grant.grantee().equals(PostgresTestDatabase.PROFILE_WRITER_ROLE)
          && declaration.writerGrants().contains(privilege)) {
        writerGranted.add(privilege);
      } else {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_PRIVILEGE_NOT_DECLARED, grant.toString()));
      }
    }
    for (String privilege : declaration.runtimeGrants()) {
      if (!granted.contains(privilege)) {
        violations.add(new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, privilege));
      }
    }
    for (String privilege : declaration.writerGrants()) {
      if (!writerGranted.contains(privilege)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, "writer " + privilege));
      }
    }
  }

  private static void checkPolicies(
      Connection connection,
      String table,
      long oid,
      GlobalTableDeclaration declaration,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    Set<RuntimePolicy> present = new HashSet<>();
    Set<RuntimePolicy> writerPresent = new HashSet<>();
    for (Policy policy : CatalogReader.policies(connection, oid)) {
      boolean approvedLookupRead =
          lookupAccess.isApprovedReadPolicy(
              table,
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check());
      if (approvedLookupRead
          || ApprovedLifecycleAccess.allowsPolicy(
              table,
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check())) {
        continue;
      }
      RuntimePolicy shape = new RuntimePolicy(policy.command(), policy.using(), policy.check());
      boolean declaredRuntimePolicy =
          policy.permissive()
              && policy.roles().equals(List.of(PostgresTestDatabase.RUNTIME_ROLE))
              && declaration.runtimePolicies().contains(shape);
      // The display name writer (ADR-015) is the only other role a global table may name, and
      // only with the exact policies its declaration lists.
      boolean declaredWriterPolicy =
          policy.permissive()
              && policy.roles().equals(List.of(PostgresTestDatabase.PROFILE_WRITER_ROLE))
              && declaration.writerPolicies().contains(shape);
      if (declaredRuntimePolicy) {
        present.add(shape);
      } else if (declaredWriterPolicy) {
        writerPresent.add(shape);
      } else {
        violations.add(
            new Violation(
                table,
                Rule.GLOBAL_TABLE_POLICY_NOT_DECLARED,
                "%s for %s to %s using %s check %s"
                    .formatted(
                        policy.name(),
                        policy.command(),
                        policy.roles(),
                        policy.using(),
                        policy.check())));
      }
    }
    for (RuntimePolicy policy : declaration.runtimePolicies()) {
      if (!present.contains(policy)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, policy.toString()));
      }
    }
    for (RuntimePolicy policy : declaration.writerPolicies()) {
      if (!writerPresent.contains(policy)) {
        violations.add(
            new Violation(table, Rule.GLOBAL_TABLE_DECLARED_ACCESS_MISSING, "writer " + policy));
      }
    }
  }
}
