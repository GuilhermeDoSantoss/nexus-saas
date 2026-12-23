package com.guilhermedosantoss.nexus.testsupport;

import java.util.Set;

/**
 * The one table of the application schema whose Row-Level Security key is its own {@code id}: the
 * table of organizations, which are the tenants ({@code ORG-01}).
 *
 * <p>Why a nominal declaration: the tenant root cannot have a {@code tenant_id} column (a row would
 * then carry its own identifier twice, and the two could differ), so the general rule of {@link
 * TenantIsolationCatalog} would call it an undeclared global table. Declaring it global would be
 * wrong and dangerous: global tables are checked against their own declaration, and the canonical
 * tenant policy would never be required. Instead, exactly one table, named here, is held to the
 * tenant root rule: the canonical policy applied to {@code id}, a primary key that is exactly
 * {@code (id uuid)}, and precisely the runtime privileges listed. Any other table shaped like it is
 * still reported as an undeclared global table, so the exception cannot be reused by accident.
 *
 * @param table name of the tenant root table
 * @param runtimeGrants every privilege the runtime role may hold, as {@code PRIVILEGE} for a
 *     table-level grant or {@code PRIVILEGE(column)} for a column-level one; anything else is
 *     reported
 */
public record TenantRootDeclaration(String table, Set<String> runtimeGrants) {

  /**
   * The application's tenant root. Widening the runtime grants is a security decision reviewed with
   * the change that needs it. The organization settings change ({@code ORG-03}) added {@code
   * UPDATE(name)} and {@code UPDATE(version)}: the name is the only setting and the version moves
   * with every change; slug, status and creation time stay unwritable.
   */
  public static final TenantRootDeclaration APPLICATION =
      new TenantRootDeclaration(
          "tenants",
          Set.of(
              "SELECT",
              "INSERT(id)",
              "INSERT(slug)",
              "INSERT(name)",
              "UPDATE(name)",
              "UPDATE(version)"));

  /** For schemas that have no tenant root, such as most fixtures. */
  public static final TenantRootDeclaration NONE = new TenantRootDeclaration("", Set.of());

  public TenantRootDeclaration {
    runtimeGrants = Set.copyOf(runtimeGrants);
  }

  boolean declares(String relation) {
    return !table.isEmpty() && table.equals(relation);
  }

  boolean isDeclared() {
    return !table.isEmpty();
  }
}
