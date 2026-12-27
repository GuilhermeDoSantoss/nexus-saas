package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Grant;
import com.guilhermedosantoss.nexus.testsupport.CatalogReader.Policy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Reads the PostgreSQL catalog of one schema and reports every relation that breaks the tenant
 * isolation baseline ({@code ISO-02}).
 *
 * <p>Why a catalog check: Row-Level Security protects only the tables it is applied to, and it is
 * applied table by table, in changesets written by people. A table created without {@code FORCE}, a
 * policy written without {@code WITH CHECK}, a {@code TRUNCATE} grant or a view that runs with its
 * owner's privileges each silently re-open cross-tenant access while every functional test keeps
 * passing. The integration test that runs this check against the migrated schema turns each of
 * those mistakes into a build failure, for tables that do not exist yet.
 *
 * <p>The rules, one per {@link Rule}, are the shape every tenant-scoped table must have:
 *
 * <pre>{@code
 * create table <name> (tenant_id uuid not null, id uuid not null, ..., primary key (tenant_id, id));
 * alter table <name> enable row level security;
 * alter table <name> force row level security;
 * create policy <name>_tenant_isolation on <name> for all to nexus_app
 *   using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
 *   with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
 * grant select, insert, update, delete on <name> to nexus_app;
 * }</pre>
 *
 * <p>A relation without a {@code tenant_id} column is global and must be declared as such by the
 * caller; global tables are the subject of {@code ISO-04}. The single exception is the tenant root
 * ({@link TenantRootDeclaration}, {@code ORG-01}): the table of organizations, isolated by the same
 * canonical policy applied to its own {@code id}, and checked by a rule of its own. The only other
 * role that may hold a privilege or a policy on a tenant-scoped table is the lookup role, and only
 * for what the caller declares in {@link ApprovedLookupAccess} ({@code ISO-03}): a column-level
 * {@code SELECT} on a declared column and a read-only policy on a declared table. Anything else for
 * another role is still reported. The lookup functions themselves, and lookup access to global
 * tables, are checked by {@link RestrictedLookupCatalog}.
 *
 * <p>Test support only; never used by production code. Catalog tables are readable by any role, so
 * the connection may be the migration role's.
 */
public final class TenantIsolationCatalog {

  public static final String RUNTIME_ROLE = PostgresTestDatabase.RUNTIME_ROLE;
  public static final String MIGRATION_ROLE = PostgresTestDatabase.MIGRATION_ROLE;

  /**
   * The policy expression as PostgreSQL 17 stores it for {@code tenant_id =
   * nullif(current_setting('app.tenant_id', true), '')::uuid}. Comparing the stored form, not the
   * source text, makes the check independent of how a changeset formats the expression.
   */
  public static final String CANONICAL_EXPRESSION =
      "(tenant_id = (NULLIF(current_setting('app.tenant_id'::text, true), ''::text))::uuid)";

  /** The same expression on the tenant root, whose isolation key is its own {@code id}. */
  public static final String TENANT_ROOT_EXPRESSION =
      "(id = (NULLIF(current_setting('app.tenant_id'::text, true), ''::text))::uuid)";

  /** The only privileges the runtime role may hold on a tenant-scoped table. */
  private static final Set<String> RUNTIME_PRIVILEGES =
      Set.of("SELECT", "INSERT", "UPDATE", "DELETE");

  private static final Set<String> INVOKER_OPTIONS =
      Set.of(
          "security_invoker=true",
          "security_invoker=on",
          "security_invoker=1",
          "security_invoker=yes");

  /** Liquibase bookkeeping: global by nature, and never readable by the runtime role. */
  public static final Set<String> MIGRATION_BOOKKEEPING =
      Set.of("databasechangelog", "databasechangeloglock");

  private TenantIsolationCatalog() {}

  /** One broken rule on one relation. */
  public record Violation(String relation, Rule rule, String detail) {

    @Override
    public String toString() {
      return relation + ": " + rule + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
  }

  /** The baseline, rule by rule. Each constant names the leak it prevents. */
  public enum Rule {
    /** Without it, policies are ignored and every row of every tenant is visible. */
    RLS_NOT_ENABLED,
    /** Without it, the table owner is exempt from the policies. */
    RLS_NOT_FORCED,
    /** The owner can drop or rewrite policies; only the migration role may be one. */
    OWNER_NOT_MIGRATION_ROLE,
    /** A row without tenant is invisible to every tenant and owned by none. */
    TENANT_ID_NULLABLE,
    /** The policy casts the setting to uuid; another type compares differently or fails. */
    TENANT_ID_NOT_UUID,
    /** Composite keys starting with the tenant make cross-tenant references impossible. */
    PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID,
    /** No policy for the runtime role means no access at all, or an unprotected table. */
    MISSING_TENANT_POLICY,
    /**
     * A permissive policy reaching the runtime role that is not exactly the canonical one.
     * Permissive policies are combined with OR, so a single extra one widens what every tenant can
     * see.
     */
    NON_CANONICAL_TENANT_POLICY,
    /**
     * A policy for a role other than the runtime role, unless it is a read policy of the lookup
     * role declared in {@link ApprovedLookupAccess}.
     */
    POLICY_FOR_UNEXPECTED_ROLE,
    /** TRUNCATE, TRIGGER, REFERENCES and MAINTAIN are not limited by Row-Level Security. */
    RUNTIME_PRIVILEGE_NOT_ALLOWED,
    /** Anything granted to PUBLIC is granted to every role of the cluster. */
    PRIVILEGE_GRANTED_TO_PUBLIC,
    /**
     * A privilege for a role other than the runtime role, unless it is a column read of the lookup
     * role declared in {@link ApprovedLookupAccess}.
     */
    PRIVILEGE_FOR_UNEXPECTED_ROLE,
    /** A child must reference its parent through (tenant_id, id), never through id alone. */
    FOREIGN_KEY_WITHOUT_TENANT_ID,
    /** Tables without tenant_id must be declared global and protected on their own terms. */
    UNDECLARED_GLOBAL_TABLE,
    /** Migration history and locks are not application data. */
    RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING,
    /** A view runs with its owner's privileges unless security_invoker is set: RLS is bypassed. */
    VIEW_WITHOUT_SECURITY_INVOKER,
    /** Materialized views and foreign tables cannot carry Row-Level Security. */
    UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME,
    /** A SECURITY DEFINER function runs as its owner and can read every tenant. */
    SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME,
    /** The declared tenant root does not exist: the declaration no longer describes the schema. */
    TENANT_ROOT_MISSING,
    /**
     * The tenant root is also declared global: global tables are held to their own declaration and
     * would never be required to carry the tenant policy.
     */
    TENANT_ROOT_DECLARED_GLOBAL,
    /** A tenant root with a tenant_id column carries its identifier twice; the two can differ. */
    TENANT_ROOT_WITH_TENANT_ID,
    /**
     * The tenant root's key is not exactly a non-null uuid {@code id}: the policy compares that
     * column, so anything else either fails or isolates by something that is not unique.
     */
    TENANT_ROOT_KEY_NOT_ID
  }

  /** Every violation in {@code schema}, with no lookup access approved. */
  public static List<Violation> violations(
      Connection connection, String schema, Set<String> globalTables) throws SQLException {
    return violations(connection, schema, globalTables, ApprovedLookupAccess.NONE);
  }

  /** Every violation in {@code schema}, for a schema without a tenant root. */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess)
      throws SQLException {
    return violations(connection, schema, globalTables, lookupAccess, TenantRootDeclaration.NONE);
  }

  /**
   * Every violation in {@code schema}.
   *
   * @param globalTables relations of the schema without {@code tenant_id} that are global on
   *     purpose; the migration bookkeeping tables are always accepted as such
   * @param lookupAccess the lookup role's column reads and read policies that are approved; nothing
   *     else for that role is accepted
   * @param tenantRoot the one table isolated by its own {@code id}, or {@link
   *     TenantRootDeclaration#NONE}
   */
  public static List<Violation> violations(
      Connection connection,
      String schema,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      TenantRootDeclaration tenantRoot)
      throws SQLException {
    List<Violation> violations = new ArrayList<>();
    boolean rootFound = false;
    for (Relation relation : relations(connection, schema)) {
      if (tenantRoot.declares(relation.name()) && isTable(relation)) {
        rootFound = true;
        checkTenantRoot(connection, relation, globalTables, lookupAccess, tenantRoot, violations);
        continue;
      }
      switch (relation.kind()) {
        case "r", "p" -> checkTable(connection, relation, globalTables, lookupAccess, violations);
        case "v" -> checkView(connection, relation, violations);
        default -> checkUnprotectable(connection, relation, violations);
      }
    }
    if (tenantRoot.isDeclared() && !rootFound) {
      violations.add(new Violation(tenantRoot.table(), Rule.TENANT_ROOT_MISSING, ""));
    }
    checkFunctions(connection, schema, violations);
    return violations;
  }

  private static boolean isTable(Relation relation) {
    return relation.kind().equals("r") || relation.kind().equals("p");
  }

  private record Relation(
      long oid,
      String name,
      String kind,
      boolean rlsEnabled,
      boolean rlsForced,
      String owner,
      List<String> options) {}

  private static void checkTable(
      Connection connection,
      Relation table,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    List<Grant> grants = CatalogReader.grants(connection, table.oid());
    if (!hasColumn(connection, table.oid(), "tenant_id")) {
      if (MIGRATION_BOOKKEEPING.contains(table.name())) {
        // The approved reads: the lookup role's columns behind lookup.missing_changesets (GOV-36)
        // and lookup.migration_lock_held (OBS-07). Never the runtime role, never anything else.
        grants.stream()
            .filter(grant -> !grant.grantee().equals(table.owner()))
            .filter(grant -> !isApprovedLookupRead(table, grant, lookupAccess))
            .forEach(grant ->
                add(violations, table, Rule.RUNTIME_ACCESS_TO_MIGRATION_BOOKKEEPING, grant));
      } else if (!globalTables.contains(table.name())) {
        add(violations, table, Rule.UNDECLARED_GLOBAL_TABLE, "");
      }
      return;
    }

    if (!table.rlsEnabled()) {
      add(violations, table, Rule.RLS_NOT_ENABLED, "");
    }
    if (!table.rlsForced()) {
      add(violations, table, Rule.RLS_NOT_FORCED, "");
    }
    if (!MIGRATION_ROLE.equals(table.owner())) {
      add(violations, table, Rule.OWNER_NOT_MIGRATION_ROLE, table.owner());
    }
    checkTenantColumn(connection, table, violations);
    checkPrimaryKey(connection, table, violations);
    checkPolicies(connection, table, CANONICAL_EXPRESSION, lookupAccess, violations);
    checkGrants(
        table,
        grants,
        grant -> RUNTIME_PRIVILEGES.contains(grant.privilege()),
        lookupAccess,
        violations);
    checkForeignKeys(connection, table, violations);
  }

  /**
   * The tenant root rule: every protection of a tenant-scoped table, with the canonical expression
   * applied to {@code id}, a key that is exactly {@code (id uuid not null)}, no {@code tenant_id},
   * and the declared runtime privileges, nothing more.
   */
  private static void checkTenantRoot(
      Connection connection,
      Relation table,
      Set<String> globalTables,
      ApprovedLookupAccess lookupAccess,
      TenantRootDeclaration tenantRoot,
      List<Violation> violations)
      throws SQLException {
    if (globalTables.contains(table.name())) {
      add(violations, table, Rule.TENANT_ROOT_DECLARED_GLOBAL, "");
    }
    if (!table.rlsEnabled()) {
      add(violations, table, Rule.RLS_NOT_ENABLED, "");
    }
    if (!table.rlsForced()) {
      add(violations, table, Rule.RLS_NOT_FORCED, "");
    }
    if (!MIGRATION_ROLE.equals(table.owner())) {
      add(violations, table, Rule.OWNER_NOT_MIGRATION_ROLE, table.owner());
    }
    if (hasColumn(connection, table.oid(), "tenant_id")) {
      add(violations, table, Rule.TENANT_ROOT_WITH_TENANT_ID, "");
    }
    String keyProblem = rootKeyProblem(connection, table);
    if (!keyProblem.isEmpty()) {
      add(violations, table, Rule.TENANT_ROOT_KEY_NOT_ID, keyProblem);
    }
    checkPolicies(connection, table, TENANT_ROOT_EXPRESSION, lookupAccess, violations);
    checkGrants(
        table,
        CatalogReader.grants(connection, table.oid()),
        grant -> tenantRoot.runtimeGrants().contains(runtimeGrant(grant)),
        lookupAccess,
        violations);
  }

  /** Empty when the primary key is exactly {@code (id)}, a non-null uuid; otherwise the problem. */
  private static String rootKeyProblem(Connection connection, Relation table) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select array_to_string(array(
                     select a.attname
                       from unnest(i.indkey) with ordinality as k(attnum, position)
                       join pg_attribute a on a.attrelid = i.indrelid and a.attnum = k.attnum
                      order by k.position), ','),
                   (select format_type(a.atttypid, a.atttypmod)
                      from pg_attribute a
                     where a.attrelid = i.indrelid and a.attname = 'id' and not a.attisdropped)
              from pg_index i
             where i.indrelid = ? and i.indisprimary
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        if (!row.next()) {
          return "no primary key";
        }
        if (!"id".equals(row.getString(1))) {
          return "primary key (" + row.getString(1) + ")";
        }
        // A primary key column is NOT NULL by definition, so only the type is left to check.
        return "uuid".equals(row.getString(2)) ? "" : "id is " + row.getString(2);
      }
    }
  }

  /** {@code PRIVILEGE} or {@code PRIVILEGE(column)}, the notation of the declarations. */
  private static String runtimeGrant(Grant grant) {
    return grant.privilege() + (grant.column().isEmpty() ? "" : "(" + grant.column() + ")");
  }

  private static void checkTenantColumn(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select a.attnotnull, format_type(a.atttypid, a.atttypmod)
              from pg_attribute a
             where a.attrelid = ? and a.attname = 'tenant_id' and not a.attisdropped
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        if (!row.getBoolean(1)) {
          add(violations, table, Rule.TENANT_ID_NULLABLE, "");
        }
        if (!"uuid".equals(row.getString(2))) {
          add(violations, table, Rule.TENANT_ID_NOT_UUID, row.getString(2));
        }
      }
    }
  }

  private static void checkPrimaryKey(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select a.attname
              from pg_index i
              join pg_attribute a on a.attrelid = i.indrelid and a.attnum = i.indkey[0]
             where i.indrelid = ? and i.indisprimary
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        String leading = row.next() ? row.getString(1) : null;
        if (!"tenant_id".equals(leading)) {
          add(
              violations,
              table,
              Rule.PRIMARY_KEY_WITHOUT_LEADING_TENANT_ID,
              leading == null ? "no primary key" : "leads with " + leading);
        }
      }
    }
  }

  /**
   * Every permissive policy reaching the runtime role must be the canonical one, for every command,
   * and at least one must exist. Restrictive policies only narrow access and are accepted. A policy
   * that reaches only other roles is reported unless it is a declared read policy of the lookup
   * role; such a policy never reaches the runtime role, so it cannot widen what a tenant sees.
   */
  private static void checkPolicies(
      Connection connection,
      Relation table,
      String expectedExpression,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations)
      throws SQLException {
    List<Policy> policies = CatalogReader.policies(connection, table.oid());
    boolean canonicalFound = false;
    boolean nonCanonicalFound = false;
    for (Policy policy : policies) {
      boolean reachesRuntime =
          policy.roles().contains(RUNTIME_ROLE) || policy.roles().contains("public");
      boolean approvedLookupRead =
          lookupAccess.isApprovedReadPolicy(
              table.name(),
              policy.command(),
              policy.permissive(),
              policy.roles(),
              policy.using(),
              policy.check());
      if (approvedLookupRead) {
        continue;
      }
      // The owner of the lifecycle functions (GOV-35): only its declared policies, each bound to
      // the organization of the transaction.
      if (ApprovedLifecycleAccess.allowsPolicy(
          table.name(),
          policy.command(),
          policy.permissive(),
          policy.roles(),
          policy.using(),
          policy.check())) {
        continue;
      }
      if (!reachesRuntime) {
        add(violations, table, Rule.POLICY_FOR_UNEXPECTED_ROLE, policy.name());
        continue;
      }
      if (!policy.permissive()) {
        continue;
      }
      boolean canonical =
          policy.roles().equals(List.of(RUNTIME_ROLE))
              && "*".equals(policy.command())
              && expectedExpression.equals(policy.using())
              && expectedExpression.equals(policy.check());
      if (canonical) {
        canonicalFound = true;
      } else {
        nonCanonicalFound = true;
        add(violations, table, Rule.NON_CANONICAL_TENANT_POLICY, describe(policy));
      }
    }
    // Restrictive policies alone deny everything: safe, but not the baseline, so still reported.
    if (!canonicalFound && !nonCanonicalFound) {
      add(violations, table, Rule.MISSING_TENANT_POLICY, "");
    }
  }

  private static void checkGrants(
      Relation table,
      List<Grant> grants,
      Predicate<Grant> allowedForRuntime,
      ApprovedLookupAccess lookupAccess,
      List<Violation> violations) {
    for (Grant grant : grants) {
      if (grant.grantee().equals(table.owner())
          || isApprovedLookupRead(table, grant, lookupAccess)
          || (grant.grantee().equals(ApprovedLifecycleAccess.ROLE)
              && ApprovedLifecycleAccess.allowsGrant(table.name(), runtimeGrant(grant)))) {
        continue;
      }
      if (grant.grantee().equals("public")) {
        add(violations, table, Rule.PRIVILEGE_GRANTED_TO_PUBLIC, grant.privilege());
      } else if (!grant.grantee().equals(RUNTIME_ROLE)) {
        add(violations, table, Rule.PRIVILEGE_FOR_UNEXPECTED_ROLE, grant.toString());
      } else if (!allowedForRuntime.test(grant)) {
        add(violations, table, Rule.RUNTIME_PRIVILEGE_NOT_ALLOWED, runtimeGrant(grant));
      }
    }
  }

  /**
   * Only a column-level SELECT on a declared column; a table-level grant is never a lookup read.
   */
  private static boolean isApprovedLookupRead(
      Relation table, Grant grant, ApprovedLookupAccess lookupAccess) {
    return grant.grantee().equals(PostgresTestDatabase.LOOKUP_ROLE)
        && grant.privilege().equals("SELECT")
        && !grant.column().isEmpty()
        && lookupAccess.allowsRead(table.name(), grant.column());
  }

  /**
   * A foreign key towards another tenant-scoped table must pair {@code tenant_id} with {@code
   * tenant_id}. Referential checks run with the owner's rights and ignore Row-Level Security, so a
   * key on {@code id} alone would let a child of tenant A point at a parent of tenant B.
   */
  private static void checkForeignKeys(
      Connection connection, Relation table, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.conname,
                   c.confrelid,
                   exists (
                     select 1
                       from unnest(c.conkey, c.confkey) as pair(child_column, parent_column)
                       join pg_attribute child_attribute
                         on child_attribute.attrelid = c.conrelid
                        and child_attribute.attnum = pair.child_column
                       join pg_attribute parent_attribute
                         on parent_attribute.attrelid = c.confrelid
                        and parent_attribute.attnum = pair.parent_column
                      where child_attribute.attname = 'tenant_id'
                        and parent_attribute.attname = 'tenant_id') as pairs_tenant
              from pg_constraint c
             where c.conrelid = ? and c.contype = 'f'
            """)) {
      statement.setLong(1, table.oid());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          if (hasColumn(connection, row.getLong(2), "tenant_id") && !row.getBoolean(3)) {
            add(violations, table, Rule.FOREIGN_KEY_WITHOUT_TENANT_ID, row.getString(1));
          }
        }
      }
    }
  }

  private static void checkView(Connection connection, Relation view, List<Violation> violations)
      throws SQLException {
    if (readableByRuntime(connection, view) && !runsAsInvoker(view)) {
      add(violations, view, Rule.VIEW_WITHOUT_SECURITY_INVOKER, "");
    }
  }

  /** PostgreSQL stores the option as written; every spelling of "true" it accepts counts. */
  private static boolean runsAsInvoker(Relation view) {
    return view.options().stream()
        .map(option -> option.toLowerCase(Locale.ROOT))
        .anyMatch(INVOKER_OPTIONS::contains);
  }

  private static void checkUnprotectable(
      Connection connection, Relation relation, List<Violation> violations) throws SQLException {
    if (readableByRuntime(connection, relation)) {
      add(violations, relation, Rule.UNPROTECTABLE_RELATION_READABLE_BY_RUNTIME, relation.kind());
    }
  }

  private static void checkFunctions(
      Connection connection, String schema, List<Violation> violations) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select p.oid::regprocedure::text
              from pg_proc p
              join pg_namespace n on n.oid = p.pronamespace
             where n.nspname = ?
               and p.prosecdef
               and has_function_privilege(?, p.oid, 'EXECUTE')
            """)) {
      statement.setString(1, schema);
      statement.setString(2, RUNTIME_ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          violations.add(
              new Violation(
                  row.getString(1), Rule.SECURITY_DEFINER_FUNCTION_EXECUTABLE_BY_RUNTIME, ""));
        }
      }
    }
  }

  private static boolean readableByRuntime(Connection connection, Relation relation)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select has_table_privilege(?, ?::oid, 'SELECT,INSERT,UPDATE,DELETE,TRUNCATE')")) {
      statement.setString(1, RUNTIME_ROLE);
      statement.setLong(2, relation.oid());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getBoolean(1);
      }
    }
  }

  private static List<Relation> relations(Connection connection, String schema)
      throws SQLException {
    List<Relation> relations = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select c.oid, c.relname, c.relkind::text, c.relrowsecurity, c.relforcerowsecurity,
                   pg_get_userbyid(c.relowner), coalesce(c.reloptions, '{}')
              from pg_class c
              join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = ? and c.relkind in ('r', 'p', 'v', 'm', 'f')
             order by c.relname
            """)) {
      statement.setString(1, schema);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          relations.add(
              new Relation(
                  row.getLong(1),
                  row.getString(2),
                  row.getString(3),
                  row.getBoolean(4),
                  row.getBoolean(5),
                  row.getString(6),
                  CatalogReader.strings(row.getArray(7))));
        }
      }
    }
    return relations;
  }

  private static boolean hasColumn(Connection connection, long relationOid, String column)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select 1 from pg_attribute where attrelid = ? and attname = ? and not attisdropped")) {
      statement.setLong(1, relationOid);
      statement.setString(2, column);
      try (ResultSet row = statement.executeQuery()) {
        return row.next();
      }
    }
  }

  private static String describe(Policy policy) {
    return "%s for %s to %s".formatted(policy.name(), policy.command(), policy.roles());
  }

  private static void add(List<Violation> violations, Relation relation, Rule rule, Object detail) {
    violations.add(new Violation(relation.name(), rule, String.valueOf(detail)));
  }
}
