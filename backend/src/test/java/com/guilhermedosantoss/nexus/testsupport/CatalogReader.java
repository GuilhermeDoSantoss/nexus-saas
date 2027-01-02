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
 * Lê do catálogo do PostgreSQL os privilégios e as políticas de Row-Level Security de uma relação,
 * para as conferências do catálogo ({@link TenantIsolationCatalog}, {@link GlobalTableCatalog}).
 *
 * <p>Um leitor só para todas as conferências, para todas verem os privilégios do mesmo jeito: com
 * as concessões por coluna incluídas, PUBLIC escrito {@code public} e os privilégios implícitos do
 * dono (que não fazem parte de ACL nenhuma) de fora. Só apoio de teste.
 */
final class CatalogReader {

  private CatalogReader() {}

  /**
   * Uma concessão explícita. {@code column} fica vazio numa concessão na tabela inteira. As
   * concessões por coluna também são lidas: elas ficam guardadas à parte ({@code
   * pg_attribute.attacl}) e, sem isso, um privilégio de uma role inesperada passaria despercebido.
   */
  record Grant(String grantee, String privilege, String column) {

    @Override
    public String toString() {
      return grantee + " " + privilege + (column.isEmpty() ? "" : "(" + column + ")");
    }
  }

  /**
   * Uma política como o PostgreSQL a guarda: {@code command} é {@code r}, {@code a}, {@code w},
   * {@code d} ou {@code *}; {@code using} e {@code check} são as expressões reescritas pelo banco,
   * ou nulas.
   */
  record Policy(
      String name,
      String command,
      boolean permissive,
      String using,
      String check,
      List<String> roles) {}

  /**
   * As concessões explícitas na tabela e por coluna; os privilégios implícitos do dono não fazem
   * parte de nenhuma das duas ACLs.
   */
  static List<Grant> grants(Connection connection, long relationOid) throws SQLException {
    List<Grant> grants = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select case when acl.grantee = 0 then 'public' else pg_get_userbyid(acl.grantee) end,
                   acl.privilege_type, ''
              from pg_class c, aclexplode(c.relacl) acl
             where c.oid = ?
            union all
            select case when acl.grantee = 0 then 'public' else pg_get_userbyid(acl.grantee) end,
                   acl.privilege_type, a.attname
              from pg_attribute a, aclexplode(a.attacl) acl
             where a.attrelid = ? and not a.attisdropped
            """)) {
      statement.setLong(1, relationOid);
      statement.setLong(2, relationOid);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          grants.add(new Grant(row.getString(1), row.getString(2), row.getString(3)));
        }
      }
    }
    return grants;
  }

  static List<Policy> policies(Connection connection, long tableOid) throws SQLException {
    List<Policy> policies = new ArrayList<>();
    try (PreparedStatement statement =
        connection.prepareStatement(
            """
            select p.polname, p.polcmd::text, p.polpermissive,
                   pg_get_expr(p.polqual, p.polrelid), pg_get_expr(p.polwithcheck, p.polrelid),
                   array(select case when r = 0 then 'public' else pg_get_userbyid(r) end
                           from unnest(p.polroles) r order by 1)
              from pg_policy p
             where p.polrelid = ?
             order by p.polname
            """)) {
      statement.setLong(1, tableOid);
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          policies.add(
              new Policy(
                  row.getString(1),
                  row.getString(2),
                  row.getBoolean(3),
                  row.getString(4),
                  row.getString(5),
                  strings(row.getArray(6))));
        }
      }
    }
    return policies;
  }

  static List<String> strings(Array array) throws SQLException {
    return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
  }
}
