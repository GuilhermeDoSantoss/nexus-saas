package com.guilhermedosantoss.nexus.bootstrap.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.ApprovedOperatorAccess;
import com.guilhermedosantoss.nexus.testsupport.ApprovedOperatorAccess.OwnerPolicy;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * A dona de cada grupo de funções do operador tem exatamente o que {@link ApprovedOperatorAccess}
 * declara, nos dois sentidos ({@code GOV-35}, {@code GOV-39}).
 *
 * <p>Os verificadores do catálogo aceitam as entradas declaradas para estas roles e apontam
 * qualquer outra coisa; este teste acrescenta o outro sentido (um privilégio ou uma política
 * declarados que a migration não cria mais) e os fatos em volta das funções que sustentam o
 * desenho: as roles não podem abrir sessão nem contornar o Row-Level Security, as funções são
 * SECURITY DEFINER com um {@code search_path} fixo, cada grupo é da dona dele, e só os próprios
 * operadores podem executá-lo.
 */
@IntegrationTest
class OperatorAccessCatalogIntegrationTest {

  static Stream<ApprovedOperatorAccess> groupsOfFunctions() {
    return ApprovedOperatorAccess.ALL.stream();
  }

  @ParameterizedTest
  @MethodSource("groupsOfFunctions")
  void theOwnerHoldsExactlyTheDeclaredColumnPrivileges(ApprovedOperatorAccess access)
      throws SQLException {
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
      statement.setString(1, access.owner());
      statement.setString(2, access.owner());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          granted.computeIfAbsent(row.getString(1), table -> new HashSet<>()).add(row.getString(2));
        }
      }
    }

    assertThat(granted).isEqualTo(access.grants());
  }

  @ParameterizedTest
  @MethodSource("groupsOfFunctions")
  void theOwnerHasExactlyTheDeclaredPolicies(ApprovedOperatorAccess access) throws SQLException {
    Map<String, Set<OwnerPolicy>> present = new HashMap<>();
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
      statement.setString(1, access.owner());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          assertThat(row.getBoolean(3)).as("permissive").isTrue();
          present
              .computeIfAbsent(row.getString(1), table -> new HashSet<>())
              .add(new OwnerPolicy(row.getString(2), row.getString(4), row.getString(5)));
        }
      }
    }

    assertThat(present).isEqualTo(access.policies());
  }

  @Test
  void theRolesOfTheOperatorFunctionsNeitherLogInNorBypassRowLevelSecurity() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select rolname || ' login=' || rolcanlogin || ' super=' || rolsuper
                       || ' bypassrls=' || rolbypassrls || ' createrole=' || rolcreaterole
                  from pg_roles
                 where rolname in ('nexus_lifecycle', 'nexus_platform_operator',
                                   'nexus_payment_operations', 'nexus_payment_operator')
                 order by rolname
                """);
        ResultSet rows = statement.executeQuery()) {
      List<String> roles = new ArrayList<>();
      while (rows.next()) {
        roles.add(rows.getString(1));
      }
      assertThat(roles)
          .containsExactly(
              "nexus_lifecycle login=false super=false bypassrls=false createrole=false",
              "nexus_payment_operations login=false super=false bypassrls=false createrole=false",
              "nexus_payment_operator login=false super=false bypassrls=false createrole=false",
              "nexus_platform_operator login=false super=false bypassrls=false createrole=false");
    }
  }

  /**
   * Cada função de uma dona no schema de dados: declarada, com o caminho fixado, e executável pelos
   * operadores do próprio grupo e por mais ninguém. Que um operador de organizações não trate um
   * pagamento, e o contrário, é para isso que há dois grupos.
   */
  @ParameterizedTest
  @MethodSource("groupsOfFunctions")
  void theFunctionsArePinnedAndOnlyTheirOwnOperatorsExecuteThem(ApprovedOperatorAccess access)
      throws SQLException {
    Set<String> functions = new HashSet<>();
    Set<String> helpers = new HashSet<>();
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                """
                select p.oid::regprocedure::text, p.prosecdef, array_to_string(p.proconfig, ','),
                       array(select (case when a.grantee = 0 then 'public'
                                          else pg_get_userbyid(a.grantee) end)
                                    || ' ' || a.privilege_type
                               from aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) a
                              where a.grantee <> p.proowner)
                  from pg_proc p
                  join pg_namespace n on n.oid = p.pronamespace
                 where n.nspname = 'public' and pg_get_userbyid(p.proowner) = ?
                """)) {
      statement.setString(1, access.owner());
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          String function = rows.getString(1).replace("public.", "").replace(" ", "");
          boolean helper = access.helpers().contains(function);
          (helper ? helpers : functions).add(function);
          assertThat(rows.getBoolean(2)).as(function + " security definer").isEqualTo(!helper);
          assertThat(rows.getString(3))
              .as(function + " search_path")
              .isEqualTo("search_path=pg_catalog, pg_temp");
          List<String> executors = List.of((String[]) rows.getArray(4).getArray());
          assertThat(executors)
              .as(function + " executed by")
              .isEqualTo(helper ? List.of() : List.of(access.operators() + " EXECUTE"));
        }
      }
    }
    assertThat(functions).isEqualTo(access.functions());
    assertThat(helpers).isEqualTo(access.helpers());
  }
}
