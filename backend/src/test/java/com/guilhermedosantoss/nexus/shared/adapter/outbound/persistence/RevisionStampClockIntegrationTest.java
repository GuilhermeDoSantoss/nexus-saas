package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The change stamps of tasks, projects and memberships are taken when the row changes, not when the
 * changing transaction began, so a transaction that waited for a lock can change a row created
 * after it began.
 *
 * <p>The defect this guards: the four stamping triggers used {@code now()}, the start of the
 * transaction. A member removal that began, waited for the member's row while a task was created
 * for that member, and then unassigned the task stamped {@code updated_at} before {@code
 * created_at}; {@code tasks_updated_after_created} refused the whole removal and the task stayed
 * assigned to the person leaving. {@code TaskCreationConcurrencyIntegrationTest} showed it
 * intermittently; this test shows it every time, without threads: the older transaction runs one
 * statement (fixing its {@code now()}), the newer one creates and commits the row, and the older
 * one then changes it. Before the correction each case failed with the table's constraint.
 */
@IntegrationTest
class RevisionStampClockIntegrationTest {

  private UUID tenant;
  private UUID owner;
  private UUID project;

  @BeforeEach
  void anOrganizationWithAnOwnerAndAProject() throws SQLException {
    tenant = UUID.randomUUID();
    owner = UUID.randomUUID();
    project = UUID.randomUUID();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          admin,
          "insert into public.tenants (id, slug, name) values (?::uuid, ?, 'Relógio')",
          tenant,
          "relogio-" + tenant.toString().substring(0, 8));
      identity(admin, owner);
      execute(
          admin,
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " values (?::uuid, ?::uuid, 'OWNER')",
          tenant,
          owner);
      execute(
          admin,
          "insert into public.projects (tenant_id, id, name, created_by)"
              + " values (?::uuid, ?::uuid, 'Projeto do relógio', ?::uuid)",
          tenant,
          project,
          owner);
      execute(
          admin,
          "insert into public.project_members (tenant_id, project_id, identity_id)"
              + " values (?::uuid, ?::uuid, ?::uuid)",
          tenant,
          project,
          owner);
    }
  }

  /** A task created after the changing transaction began: its change is stamped after creation. */
  @Test
  void aTaskCreatedAfterTheChangingTransactionBeganCanBeChanged() throws Exception {
    UUID task = UUID.randomUUID();
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.tasks (tenant_id, id, project_id, title, assignee_identity_id,"
              + " created_by) values (?::uuid, ?::uuid, ?::uuid, 'Tarefa nova', ?::uuid, ?::uuid)",
          tenant,
          task,
          project,
          owner,
          owner);

      execute(
          older,
          "update public.tasks set assignee_identity_id = null"
              + " where tenant_id = ?::uuid and id = ?::uuid",
          tenant,
          task);
      older.commit();
    }
    assertThat(stampedAfterCreation("tasks", "updated_at", "id", task)).isTrue();
  }

  /**
   * A project created after the changing transaction began: change and archive stamped after it.
   */
  @Test
  void aProjectCreatedAfterTheChangingTransactionBeganCanBeChangedAndArchived() throws Exception {
    UUID late = UUID.randomUUID();
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.projects (tenant_id, id, name, created_by)"
              + " values (?::uuid, ?::uuid, 'Projeto novo', ?::uuid)",
          tenant,
          late,
          owner);

      execute(
          older,
          "update public.projects set name = 'Projeto renomeado', status = 'ARCHIVED'"
              + " where tenant_id = ?::uuid and id = ?::uuid",
          tenant,
          late);
      older.commit();
    }
    assertThat(stampedAfterCreation("projects", "updated_at", "id", late)).isTrue();
    assertThat(stampedAfterCreation("projects", "archived_at", "id", late)).isTrue();
  }

  /** A membership created after the revoking transaction began: its end is stamped after it. */
  @Test
  void aMembershipCreatedAfterTheRevokingTransactionBeganCanBeRevoked() throws Exception {
    UUID member = UUID.randomUUID();
    try (Connection setup = PostgresTestDatabase.shared().connectAsSuperuser()) {
      identity(setup, member);
    }
    try (Connection older = olderTransaction();
        Connection newer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      execute(
          newer,
          "insert into public.memberships (tenant_id, identity_id, role)"
              + " values (?::uuid, ?::uuid, 'MEMBER')",
          tenant,
          member);

      execute(
          older,
          "update public.memberships set status = 'REVOKED'"
              + " where tenant_id = ?::uuid and identity_id = ?::uuid",
          tenant,
          member);
      older.commit();
    }
    assertThat(stampedAfterCreation("memberships", "revoked_at", "identity_id", member)).isTrue();
  }

  // A transaction whose now() is fixed by a first statement, then held open while the newer one
  // runs; the pause makes the newer transaction's start strictly later.
  private static Connection olderTransaction() throws SQLException, InterruptedException {
    Connection older = PostgresTestDatabase.shared().connectAsSuperuser();
    older.setAutoCommit(false);
    try (Statement statement = older.createStatement()) {
      statement.execute("select now()");
    }
    Thread.sleep(20);
    return older;
  }

  // Table, stamp and key are constants of this class; only the identifiers are bound.
  private boolean stampedAfterCreation(String table, String stamp, String key, UUID id)
      throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select "
                    + stamp
                    + " >= created_at from public."
                    + table
                    + " where tenant_id = ?::uuid and "
                    + key
                    + " = ?::uuid")) {
      statement.setString(1, tenant.toString());
      statement.setString(2, id.toString());
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).as(table + " row").isTrue();
        return result.getBoolean(1);
      }
    }
  }

  private static void identity(Connection admin, UUID id) throws SQLException {
    execute(
        admin,
        "insert into public.identities (id, issuer, subject)"
            + " values (?::uuid, 'https://id.example.test/realms/nexus', ?)",
        id,
        "clock-" + id);
  }

  private static void execute(Connection connection, String sql, Object... values)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setString(index + 1, values[index].toString());
      }
      statement.executeUpdate();
    }
  }
}
