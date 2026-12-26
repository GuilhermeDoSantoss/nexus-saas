package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedLifecycleAccess;
import com.guilhermedosantoss.nexus.testsupport.ApprovedLifecycleAccess.LifecyclePolicy;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The owner of the organization lifecycle functions holds exactly what {@link
 * ApprovedLifecycleAccess} declares, in both directions ({@code GOV-35}).
 *
 * <p>The catalog verifiers accept the declared entries for this role and report anything else; this
 * test adds the other direction (a declared privilege or policy the migration no longer creates)
 * and the facts around the functions that make the design hold: the two roles cannot log in or
 * bypass Row-Level Security, the functions are SECURITY DEFINER with a fixed {@code search_path},
 * owned by {@code nexus_lifecycle}, and only {@code nexus_platform_operator} may execute them.
 */
@IntegrationTest
class LifecycleAccessCatalogIntegrationTest {

  private static final List<String> FUNCTIONS =
      List.of(
          "change_organization_status(uuid,text,text,text)",
          "organization_lifecycle_status(uuid)",
          "organization_lifecycle_history(uuid)");

  @Test
  void theLifecycleOwnerHoldsExactlyTheDeclaredColumnPrivileges() throws SQLException {
    Map<String, Set<String>> granted = new HashMap<>();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select table_name, privilege_type || '(' || column_name || ')'
                  from information_schema.column_privileges
                 where grantee = ? and table_schema = 'public'
                union
                select table_name, privilege_type
                  from information_schema.table_privileges
                 where grantee = ? and table_schema = 'public'
                """)) {
      statement.setString(1, ApprovedLifecycleAccess.ROLE);
      statement.setString(2, ApprovedLifecycleAccess.ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          granted.computeIfAbsent(row.getString(1), table -> new HashSet<>()).add(row.getString(2));
        }
      }
    }

    assertThat(granted).isEqualTo(ApprovedLifecycleAccess.GRANTS);
  }

  @Test
  void theLifecycleOwnerHasExactlyTheDeclaredPolicies() throws SQLException {
    Map<String, Set<LifecyclePolicy>> present = new HashMap<>();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select c.relname, p.polcmd::text, p.polpermissive,
                       pg_get_expr(p.polqual, p.polrelid), pg_get_expr(p.polwithcheck, p.polrelid)
                  from pg_policy p
                  join pg_class c on c.oid = p.polrelid
                 where ? = any (select rolname from pg_roles where oid = any (p.polroles))
                """)) {
      statement.setString(1, ApprovedLifecycleAccess.ROLE);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          assertThat(row.getBoolean(3)).as("permissive").isTrue();
          present
              .computeIfAbsent(row.getString(1), table -> new HashSet<>())
              .add(new LifecyclePolicy(row.getString(2), row.getString(4), row.getString(5)));
        }
      }
    }

    assertThat(present).isEqualTo(ApprovedLifecycleAccess.POLICIES);
  }

  @Test
  void theLifecycleRolesNeitherLogInNorBypassRowLevelSecurity() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select rolname || ' login=' || rolcanlogin || ' super=' || rolsuper
                       || ' bypassrls=' || rolbypassrls || ' createrole=' || rolcreaterole
                  from pg_roles
                 where rolname in ('nexus_lifecycle', 'nexus_platform_operator')
                 order by rolname
                """);
        ResultSet rows = statement.executeQuery()) {
      List<String> roles = new java.util.ArrayList<>();
      while (rows.next()) {
        roles.add(rows.getString(1));
      }
      assertThat(roles)
          .containsExactly(
              "nexus_lifecycle login=false super=false bypassrls=false createrole=false",
              "nexus_platform_operator login=false super=false bypassrls=false createrole=false");
    }
  }

  @Test
  void theFunctionsAreDefinerOwnedWithFixedSearchPathAndOnlyOperatorsExecuteThem()
      throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select p.oid::regprocedure::text, p.prosecdef, pg_get_userbyid(p.proowner),
                       array_to_string(p.proconfig, ','),
                       has_function_privilege('nexus_platform_operator', p.oid, 'EXECUTE'),
                       has_function_privilege('nexus_app', p.oid, 'EXECUTE'),
                       has_function_privilege('nexus_lookup', p.oid, 'EXECUTE'),
                       has_function_privilege('nexus_migrator', p.oid, 'EXECUTE'),
                       coalesce((select bool_or(a.grantee = 0)
                                   from aclexplode(p.proacl) a
                                  where a.privilege_type = 'EXECUTE'), false)
                  from pg_proc p
                  join pg_namespace n on n.oid = p.pronamespace
                 where n.nspname = 'public'
                   and p.proname in ('change_organization_status', 'organization_lifecycle_status',
                                     'organization_lifecycle_history')
                 order by 1
                """);
        ResultSet rows = statement.executeQuery()) {
      List<String> seen = new java.util.ArrayList<>();
      while (rows.next()) {
        String function = rows.getString(1).replace("public.", "").replace(" ", "");
        seen.add(function);
        assertThat(rows.getBoolean(2)).as(function + " security definer").isTrue();
        assertThat(rows.getString(3))
            .as(function + " owner")
            .isEqualTo(ApprovedLifecycleAccess.ROLE);
        assertThat(rows.getString(4))
            .as(function + " search_path")
            .isEqualTo("search_path=pg_catalog, pg_temp");
        assertThat(rows.getBoolean(5)).as(function + " operators execute").isTrue();
        assertThat(rows.getBoolean(6)).as(function + " runtime executes").isFalse();
        assertThat(rows.getBoolean(7)).as(function + " lookup executes").isFalse();
        assertThat(rows.getBoolean(8)).as(function + " migrator executes").isFalse();
        assertThat(rows.getBoolean(9)).as(function + " PUBLIC executes").isFalse();
      }
      assertThat(seen).containsExactlyInAnyOrderElementsOf(FUNCTIONS);
    }
  }
}
