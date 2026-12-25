package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Project states that no production route can create yet, written as the superuser in tests only.
 *
 * <ul>
 *   <li>Assigning a member to a project is the administration of participants ({@code PRJ-05});
 *       until it exists, the visibility of MANAGER, MEMBER and VIEWER is tested on assignments
 *       written here.
 *   <li>Archiving is {@code PRJ-04}; the refusal of changes to an archived project is tested on a
 *       status written here.
 *   <li>Projects with a chosen creation time let the ordering and the keyset be tested on ties and
 *       on known positions, which the database clock never produces on demand.
 * </ul>
 *
 * <p>Only {@link #counted} touches the usage counter; the other projects are fixtures of
 * visibility, not of quota. None of these writes is reachable by the runtime role.
 */
public final class ProjectFixture {

  private ProjectFixture() {}

  /** A new active project of {@code tenant} created by {@code creator} at {@code createdAt}. */
  public static ProjectId project(
      TenantId tenant, IdentityId creator, String name, Instant createdAt) throws SQLException {
    ProjectId id = ProjectId.generate();
    update(
        "insert into public.projects (tenant_id, id, name, created_by, created_at, updated_at)"
            + " values (?, ?, ?, ?, ?, ?)",
        tenant.value(),
        id.value(),
        name,
        creator.value(),
        Timestamp.from(createdAt),
        Timestamp.from(createdAt));
    return id;
  }

  /**
   * A new active project that also holds its slot of the quota, as if it had been created through
   * the real creation: the usage counter goes up by one with it. For tests that release slots.
   */
  public static ProjectId counted(TenantId tenant, IdentityId creator, String name)
      throws SQLException {
    ProjectId id = project(tenant, creator, name, Instant.now());
    update(
        "update public.usage set active_projects = active_projects + 1 where tenant_id = ?",
        tenant.value());
    return id;
  }

  /** Records that {@code member} takes part in the project, as {@code PRJ-05} will. */
  public static void assign(TenantId tenant, ProjectId project, IdentityId member)
      throws SQLException {
    update(
        "insert into public.project_members (tenant_id, project_id, identity_id) values (?, ?, ?)",
        tenant.value(),
        project.value(),
        member.value());
  }

  /** Removes {@code member} from the project, as {@code PRJ-05} will. */
  public static void unassign(TenantId tenant, ProjectId project, IdentityId member)
      throws SQLException {
    update(
        "delete from public.project_members"
            + " where tenant_id = ? and project_id = ? and identity_id = ?",
        tenant.value(),
        project.value(),
        member.value());
  }

  /** Archives the project, as {@code PRJ-04} will (the counter is left alone here). */
  public static void archive(TenantId tenant, ProjectId project) throws SQLException {
    update(
        "update public.projects set status = 'ARCHIVED', archived_at = now()"
            + " where tenant_id = ? and id = ?",
        tenant.value(),
        project.value());
  }

  /** The stored version of the project. */
  public static long version(TenantId tenant, ProjectId project) throws SQLException {
    return number(
        "select version from public.projects where tenant_id = ? and id = ?",
        tenant.value(),
        project.value());
  }

  /** {@code name|description|version|status} as stored; description {@code -} when absent. */
  public static String stored(TenantId tenant, ProjectId project) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select name || '|' || coalesce(description, '-') || '|' || version || '|'"
                    + " || status from public.projects where tenant_id = ? and id = ?")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, project.value());
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as("project stored").isTrue();
        return rows.getString(1);
      }
    }
  }

  /** Audit events naming {@code project} with {@code action}. */
  public static long audited(TenantId tenant, ProjectId project, String action)
      throws SQLException {
    return number(
        "select count(*) from public.audit_events"
            + " where tenant_id = ? and action = ? and resource_id = ?",
        tenant.value(),
        action,
        project.toString());
  }

  /** A random identifier that names no project. */
  public static ProjectId unknown() {
    return new ProjectId(UUID.randomUUID());
  }

  private static void update(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
    }
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as(sql).isTrue();
        return rows.getLong(1);
      }
    }
  }
}
