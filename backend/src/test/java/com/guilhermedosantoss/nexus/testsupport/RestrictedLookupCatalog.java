package com.guilhermedosantoss.nexus.testsupport;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads the PostgreSQL catalog and reports every way in which the restricted lookups could stop
 * being restricted ({@code ISO-03}, ADR-013).
 *
 * <p>What it protects: the lookups that run before a tenant context exists are {@code SECURITY
 * DEFINER} functions owned by {@code nexus_lookup}, a role that reads across tenants. Their safety
 * rests on properties nobody sees in a functional test: who owns them, who may execute them, the
 * {@code search_path} they run with, whether they can write or run dynamic SQL, which columns the
 * lookup role may read, and whether that role can create anything. A changeset that gets one of
 * those wrong keeps every functional test green. This check makes it a build failure.
 *
 * <p>The approved model, rule by rule (one {@link Rule} each):
 *
 * <ul>
 *   <li>the lookup schema exists, is owned by the migration role, grants nothing but {@code USAGE}
 *       to the roles that execute an approved function, and holds functions only;
 *   <li>every function in it is declared in {@link ApprovedLookupAccess} with its exact signature
 *       and result, is owned by the lookup role, runs as {@code SECURITY DEFINER} with {@code
 *       search_path = pg_catalog, pg_temp}, is a plain {@code STABLE STRICT} SQL function (no
 *       procedural language, so no dynamic SQL; not volatile, so a data-modifying statement written
 *       in its body is rejected; STABLE alone does not make it read-only, see the rule below), and
 *       is executable by its declared executor alone: the runtime role, unless the declaration
 *       names another;
 *   <li>the lookup role reads only declared columns of declared tables, through read-only policies,
 *       owns nothing but the approved functions, and can create nothing anywhere.
 * </ul>
 *
 * <p>Role attributes and role memberships are provisioned by infrastructure, which no changeset can
 * alter (the migration role has no {@code CREATEROLE} and no {@code ADMIN} on any role); they are
 * asserted directly in {@code DatabaseFoundationIntegrationTest} and {@code
 * RestrictedLookupPrivilegesIntegrationTest}.
 *
 * <p>Test support only. Catalog tables are readable by any role, so the connection may be the
 * migration role's; it may also be one inside an uncommitted transaction, which is how fixtures
 * prove database-wide rules without leaving anything behind.
 */
public final class RestrictedLookupCatalog {

  public static final String LOOKUP_ROLE = PostgresTestDatabase.LOOKUP_ROLE;
  public static final String MIGRATION_ROLE = PostgresTestDatabase.MIGRATION_ROLE;

  /**
   * {@code pg_temp} last: when it is not listed, PostgreSQL searches it first for relations and a
   * temporary table could stand in for a real one (reproduced in the ADR-013 kit, experiment 10).
   */
  public static final String PINNED_SEARCH_PATH = "search_path=pg_catalog, pg_temp";

  /** The subject of the database-wide rules. */
  public static final String DATABASE = "database";

  private RestrictedLookupCatalog() {}

  /** One broken rule on one subject (schema, function signature, relation or the database). */
  public record Violation(String subject, Rule rule, String detail) {

    @Override
    public String toString() {
      return subject + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** The approved model, rule by rule. Each constant names the widening it prevents. */
  public enum Rule {
    /** Without the schema the lookups have no home, or end up next to the tenant tables. */
    LOOKUP_SCHEMA_MISSING,
    /** Only the migration role may own it, so that only migrations change what it contains. */
    LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE,
    /** Anything but USAGE for a declared executor: CREATE would let a role add functions. */
    LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED,
    /** A table or view here would hold data outside the tenant isolation checks. */
    RELATION_IN_LOOKUP_SCHEMA,
    /** A function nobody reviewed, running with the lookup role's cross-tenant reads. */
    LOOKUP_FUNCTION_NOT_APPROVED,
    /** The approved function now returns more than was reviewed. */
    LOOKUP_FUNCTION_RESULT_NOT_APPROVED,
    /**
     * Owned by another role: by the migration role it would see nothing under FORCE (or tempt
     * someone to drop FORCE); by the runtime role it would be alterable at runtime.
     */
    LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE,
    /** Invoker rights: the function sees what the caller sees, so it is not a lookup at all. */
    LOOKUP_FUNCTION_NOT_SECURITY_DEFINER,
    /** Without the pinned path, a temporary relation or function can hijack the body. */
    LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED,
    /** A procedural language can build and run SQL text; a procedure can control transactions. */
    LOOKUP_FUNCTION_NOT_PLAIN_SQL,
    /**
     * A volatile function is planned as one that may change the database. STABLE is a narrower
     * promise, but not a read-only guarantee: PostgreSQL rejects an INSERT, UPDATE or DELETE
     * written in the body of a non-volatile SQL function, yet such a function may still call a
     * volatile function that writes, or {@code set_config}. What keeps a lookup read-only is the
     * lookup role's privileges (column SELECT only, no EXECUTE on anything that writes), proven by
     * {@code privilegesNotVolatilityKeepALookupFromWriting}.
     */
    LOOKUP_FUNCTION_VOLATILE,
    /** STRICT makes a NULL argument return nothing instead of matching anything. */
    LOOKUP_FUNCTION_NOT_STRICT,
    /** EXECUTE for PUBLIC or another role, or not exactly for the declared executor. */
    LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED,
    /** A table-level grant, an undeclared column, or any privilege other than SELECT. */
    LOOKUP_READ_NOT_APPROVED,
    /** A policy for the lookup role that is not the declared read-only shape. */
    LOOKUP_POLICY_NOT_APPROVED,
    /** An owner can alter, disable Row-Level Security on, or drop what it owns. */
    LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT,
    /** CREATE on a schema or the database, or TEMPORARY, lets the role add objects. */
    LOOKUP_ROLE_CAN_CREATE
  }

  /**
   * Every violation of the approved lookup model.
   *
   * @param lookupSchema schema that holds the lookup functions
   * @param dataSchema schema of the tables the lookups read
   * @param approved functions and reads that are approved; nothing else is accepted
   */
  public static List<Violation> violations(
      Connection connection, String lookupSchema, String dataSchema, ApprovedLookupAccess approved)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    checkLookupSchema(connection, lookupSchema, approved, violations);
    checkRelationsIn(connection, lookupSchema, violations);
    checkFunctions(connection, lookupSchema, approved, violations);
    checkReads(connection, dataSchema, approved, violations);
    checkPolicies(connection, dataSchema, approved, violations);
    checkOwnership(connection, List.of(lookupSchema, dataSchema), approved, violations);
    checkCreatePrivileges(connection, List.of(lookupSchema, dataSchema), violations);
    return violations;
  }

  private static void checkLookupSchema(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    // A NULL ACL means the defaults for a schema: the owner alone. acldefault makes that explicit
    // instead of reading NULL as "nothing granted" by accident.
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select pg_get_userbyid(n.nspowner),
                   array(select (case when a.grantee = 0 then 'public'
                                      else pg_get_userbyid(a.grantee) end)
                                || ' ' || a.privilege_type
                           from aclexplode(coalesce(n.nspacl, acldefault('n', n.nspowner))) a
                          where a.grantee <> n.nspowner
                          order by 1)
              from pg_namespace n
             where n.nspname = ?
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          violations.add(new Violation(schema, Rule.LOOKUP_SCHEMA_MISSING, ""));
          return;
        }
        if (!MIGRATION_ROLE.equals(row.getString(1))) {
          violations.add(
              new Violation(
                  schema, Rule.LOOKUP_SCHEMA_NOT_OWNED_BY_MIGRATION_ROLE, row.getString(1)));
        }
        for (String entry : strings(row.getArray(2))) {
          boolean usage = entry.endsWith(" USAGE");
          if (!usage || !approved.mayUseTheSchema(entry.substring(0, entry.indexOf(' ')))) {
            violations.add(new Violation(schema, Rule.LOOKUP_SCHEMA_PRIVILEGE_NOT_ALLOWED, entry));
          }
        }
      }
    }
  }

  private static void checkRelationsIn(
      Connection connection, String schema, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, c.relkind::text
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ?
             order by 1
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(row.getString(1), Rule.RELATION_IN_LOOKUP_SCHEMA, row.getString(2)));
        }
      }
    }
  }

  private static void checkFunctions(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    // A NULL proacl means the defaults for a function, which include EXECUTE for PUBLIC.
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname || '.' || p.proname || '(' || oidvectortypes(p.proargtypes) || ')',
                   coalesce(pg_get_function_result(p.oid), ''),
                   pg_get_userbyid(p.proowner),
                   p.prosecdef,
                   coalesce(p.proconfig, '{}'),
                   l.lanname,
                   p.prokind::text,
                   p.provolatile::text,
                   p.proisstrict,
                   array(select (case when a.grantee = 0 then 'public'
                                      else pg_get_userbyid(a.grantee) end)
                                || ' ' || a.privilege_type
                           from aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a
                          where a.grantee <> p.proowner
                          order by 1)
              from pg_proc p
              join pg_namespace n on n.oid = p.pronamespace
              join pg_language l on l.oid = p.prolang
             where n.nspname = ?
             order by 1
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          checkFunction(
              new Function(
                  row.getString(1),
                  row.getString(2),
                  row.getString(3),
                  row.getBoolean(4),
                  strings(row.getArray(5)),
                  row.getString(6),
                  row.getString(7),
                  row.getString(8),
                  row.getBoolean(9),
                  strings(row.getArray(10))),
              approved,
              violations);
        }
      }
    }
  }

  private record Function(
      String signature,
      String result,
      String owner,
      boolean securityDefiner,
      List<String> config,
      String language,
      String kind,
      String volatility,
      boolean strict,
      List<String> acl) {}

  /**
   * Every property is checked even for an unapproved function, so that a review of the report shows
   * everything wrong with it at once.
   */
  private static void checkFunction(
      Function function, ApprovedLookupAccess approved, List<Violation> violations) {
    String signature = function.signature();
    String approvedResult = approved.functions().get(signature);
    if (approvedResult == null) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_APPROVED, ""));
    } else if (!approvedResult.equals(function.result())) {
      violations.add(
          new Violation(signature, Rule.LOOKUP_FUNCTION_RESULT_NOT_APPROVED, function.result()));
    }
    if (!LOOKUP_ROLE.equals(function.owner())) {
      violations.add(
          new Violation(
              signature, Rule.LOOKUP_FUNCTION_NOT_OWNED_BY_LOOKUP_ROLE, function.owner()));
    }
    if (!function.securityDefiner()) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_SECURITY_DEFINER, ""));
    }
    if (!function.config().equals(List.of(PINNED_SEARCH_PATH))) {
      violations.add(
          new Violation(
              signature,
              Rule.LOOKUP_FUNCTION_SEARCH_PATH_NOT_PINNED,
              String.valueOf(function.config())));
    }
    if (!"sql".equals(function.language()) || !"f".equals(function.kind())) {
      violations.add(
          new Violation(
              signature,
              Rule.LOOKUP_FUNCTION_NOT_PLAIN_SQL,
              function.language() + " " + function.kind()));
    }
    if ("v".equals(function.volatility())) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_VOLATILE, ""));
    }
    if (!function.strict()) {
      violations.add(new Violation(signature, Rule.LOOKUP_FUNCTION_NOT_STRICT, ""));
    }
    if (!function.acl().equals(List.of(approved.executorOf(signature) + " EXECUTE"))) {
      violations.add(
          new Violation(
              signature, Rule.LOOKUP_FUNCTION_EXECUTE_NOT_ALLOWED, String.valueOf(function.acl())));
    }
  }

  /** Table-level and column-level grants to the lookup role, in every relation of the schema. */
  private static void checkReads(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, acl.privilege_type, ''
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace,
                   aclexplode(c.relacl) acl
             where n.nspname = ? and acl.grantee = to_regrole(?)
            union all
            select c.relname, acl.privilege_type, a.attname
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
              join pg_attribute a on a.attrelid = c.oid and not a.attisdropped,
                   aclexplode(a.attacl) acl
             where n.nspname = ? and acl.grantee = to_regrole(?)
             order by 1, 3, 2
            """)) {
      statement.setString(1, schema);
      statement.setString(2, LOOKUP_ROLE);
      statement.setString(3, schema);
      statement.setString(4, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          String table = row.getString(1);
          String privilege = row.getString(2);
          String column = row.getString(3);
          boolean approvedRead =
              "SELECT".equals(privilege) && !column.isEmpty() && approved.allowsRead(table, column);
          if (!approvedRead) {
            violations.add(
                new Violation(
                    table,
                    Rule.LOOKUP_READ_NOT_APPROVED,
                    privilege + (column.isEmpty() ? " (whole table)" : " (" + column + ")")));
          }
        }
      }
    }
  }

  /** Policies naming the lookup role. Policies for PUBLIC are the tenant isolation check's. */
  private static void checkPolicies(
      Connection connection,
      String schema,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.relname, p.polname, p.polcmd::text, p.polpermissive,
                   pg_get_expr(p.polqual, p.polrelid), pg_get_expr(p.polwithcheck, p.polrelid),
                   array(select (case when r = 0 then 'public' else pg_get_userbyid(r) end)
                           from unnest(p.polroles) r
                          order by 1)
              from pg_policy p
              join pg_class c on c.oid = p.polrelid
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and to_regrole(?) = any (p.polroles)
             order by 1, 2
            """)) {
      statement.setString(1, schema);
      statement.setString(2, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          boolean approvedPolicy =
              approved.isApprovedReadPolicy(
                  row.getString(1),
                  row.getString(3),
                  row.getBoolean(4),
                  strings(row.getArray(7)),
                  row.getString(5),
                  row.getString(6));
          if (!approvedPolicy) {
            violations.add(
                new Violation(
                    row.getString(1),
                    Rule.LOOKUP_POLICY_NOT_APPROVED,
                    "%s for %s using %s"
                        .formatted(row.getString(2), row.getString(3), row.getString(5))));
          }
        }
      }
    }
  }

  /**
   * Relations, functions, types and schemas owned by the lookup role. Only the approved functions
   * may be. Indexes, row types and array types always have the owner of the table or type they
   * belong to, so they are skipped: they are reported through that object.
   */
  private static void checkOwnership(
      Connection connection,
      List<String> schemas,
      ApprovedLookupAccess approved,
      List<Violation> violations)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname || '.' || c.relname, 'relation'
              from pg_class c join pg_namespace n on n.oid = c.relnamespace
             where c.relowner = to_regrole(?) and n.nspname = any (?)
               and c.relkind not in ('i', 'I')
            union all
            select n.nspname || '.' || p.proname || '(' || oidvectortypes(p.proargtypes) || ')',
                   'function'
              from pg_proc p join pg_namespace n on n.oid = p.pronamespace
             where p.proowner = to_regrole(?) and n.nspname = any (?)
            union all
            select n.nspname || '.' || t.typname, 'type'
              from pg_type t join pg_namespace n on n.oid = t.typnamespace
             where t.typowner = to_regrole(?) and n.nspname = any (?)
               and t.typrelid = 0 and t.typelem = 0
            union all
            select n.nspname, 'schema'
              from pg_namespace n
             where n.nspowner = to_regrole(?)
             order by 1
            """)) {
      Array schemaArray = connection.createArrayOf("text", schemas.toArray());
      for (int index = 0; index < 3; index++) {
        statement.setString(index * 2 + 1, LOOKUP_ROLE);
        statement.setArray(index * 2 + 2, schemaArray);
      }
      statement.setString(7, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          String object = row.getString(1);
          boolean approvedFunction =
              "function".equals(row.getString(2)) && approved.functions().containsKey(object);
          if (!approvedFunction) {
            violations.add(
                new Violation(object, Rule.LOOKUP_ROLE_OWNS_UNEXPECTED_OBJECT, row.getString(2)));
          }
        }
      }
    }
  }

  /**
   * {@code has_*_privilege} also counts privileges reached through role membership, so a grant to
   * any role the lookup role belongs to is caught as well.
   */
  private static void checkCreatePrivileges(
      Connection connection, List<String> schemas, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select n.nspname, 'CREATE'
              from pg_namespace n
             where n.nspname = any (?) and has_schema_privilege(?, n.oid, 'CREATE')
            union all
            select ?, privilege
              from unnest(array['CREATE', 'TEMPORARY']) privilege
             where has_database_privilege(?, current_database(), privilege)
             order by 1, 2
            """)) {
      statement.setArray(1, connection.createArrayOf("text", schemas.toArray()));
      statement.setString(2, LOOKUP_ROLE);
      statement.setString(3, DATABASE);
      statement.setString(4, LOOKUP_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(row.getString(1), Rule.LOOKUP_ROLE_CAN_CREATE, row.getString(2)));
        }
      }
    }
  }

  private static List<String> strings(Array array) throws SQLException {
    return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
  }
}
