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
 * Reads the privileges and the Row-Level Security policies of one relation from the PostgreSQL
 * catalog, for the catalog checks ({@link TenantIsolationCatalog}, {@link GlobalTableCatalog}).
 *
 * <p>One reader for every check, so that all of them see privileges the same way: column-level
 * grants included, PUBLIC spelled {@code public}, and the owner's implicit privileges (part of no
 * ACL) left out. Test support only.
 */
final class CatalogReader {

  private CatalogReader() {}

  /**
   * One explicit grant. {@code column} is empty for a table-level grant. Column-level grants are
   * read too: they are stored apart ({@code pg_attribute.attacl}) and would otherwise let a
   * privilege for an unexpected role go unnoticed.
   */
  record Grant(String grantee, String privilege, String column) {

    @Override
    public String toString() {
      return grantee + " " + privilege + (column.isEmpty() ? "" : "(" + column + ")");
    }
  }

  /**
   * One policy as PostgreSQL stores it: {@code command} is {@code r}, {@code a}, {@code w}, {@code
   * d} or {@code *}; {@code using} and {@code check} are the deparsed expressions, or null.
   */
  record Policy(
      String name,
      String command,
      boolean permissive,
      String using,
      String check,
      List<String> roles) {}

  /**
   * Explicit table-level and column-level grants; the owner's implicit privileges are part of
   * neither ACL.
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
