package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Test-only table protected by the same Row-Level Security shape that business tables will use, and
 * the statements the tenant transaction tests run against it.
 *
 * <p>The application has no tenant-scoped table yet, so the transaction boundary would otherwise be
 * tested only through the value of a session setting. This table makes the tests observe what
 * actually matters: which rows the database lets a transaction see and write. It is created by the
 * migration role, exactly as a changeset would, with {@code ENABLE} and {@code FORCE} row security,
 * a policy restricted to the runtime role, and explicit grants.
 *
 * <p>It never ships: it exists only in the test database. Tests isolate themselves by using a new
 * tenant each time, never by deleting rows.
 */
final class TenantIsolationProbe {

  /**
   * The unique constraint is deferred on purpose: a duplicate is only detected at commit, which
   * lets a test make the commit itself fail.
   */
  private static final List<String> SETUP_STATEMENTS =
      List.of(
          """
          create table if not exists tenant_isolation_probe (
            tenant_id uuid not null,
            id        uuid not null default gen_random_uuid(),
            note      text not null,
            primary key (tenant_id, id),
            constraint tenant_isolation_probe_note_unique
              unique (tenant_id, note) deferrable initially deferred
          )
          """,
          "alter table tenant_isolation_probe enable row level security",
          "alter table tenant_isolation_probe force row level security",
          "drop policy if exists tenant_isolation_probe_isolation on tenant_isolation_probe",
          """
          create policy tenant_isolation_probe_isolation on tenant_isolation_probe
            for all to nexus_app
            using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
            with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
          """,
          "grant select, insert, update, delete on tenant_isolation_probe to nexus_app");

  private TenantIsolationProbe() {}

  /** Creates the table as the migration role. Safe to call from several test classes. */
  static void createTable() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = connection.createStatement()) {
      for (String sql : SETUP_STATEMENTS) {
        statement.execute(sql);
      }
    }
  }

  /**
   * Opens a pool that connects as the runtime role, like the application does.
   *
   * <p>A pool of one connection forces every transaction of a test onto the same physical
   * connection, which is what makes "nothing leaks through the pool" observable. It also makes any
   * attempt to use a second connection fail fast instead of passing unnoticed.
   */
  static HikariDataSource runtimePool(String name, int size) {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    HikariConfig config = new HikariConfig();
    config.setPoolName(name);
    config.setJdbcUrl(database.jdbcUrl());
    config.setUsername(PostgresTestDatabase.RUNTIME_ROLE);
    config.setPassword(database.runtimePassword());
    config.setMaximumPoolSize(size);
    config.setMinimumIdle(size);
    // Short on purpose: a test that needs a connection it cannot have must fail, not hang.
    config.setConnectionTimeout(2_000);
    return new HikariDataSource(config);
  }

  /** A tenant and an actor that no other test has used. */
  static TenantContext newTenant() {
    return new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  }

  static void insert(JdbcClient jdbc, TenantId tenantId, String note) {
    jdbc.sql("insert into tenant_isolation_probe (tenant_id, note) values (?, ?)")
        .param(tenantId.value())
        .param(note)
        .update();
  }

  /**
   * Notes the database lets the current transaction see. There is deliberately no tenant filter in
   * the statement: the result shows what Row-Level Security alone lets through.
   */
  static List<String> visibleNotes(JdbcClient jdbc) {
    return jdbc.sql("select note from tenant_isolation_probe order by note")
        .query(String.class)
        .list();
  }

  /** Tenants owning the rows the current transaction can see, again without any filter. */
  static List<UUID> visibleTenants(JdbcClient jdbc) {
    return jdbc.sql("select distinct tenant_id from tenant_isolation_probe")
        .query(UUID.class)
        .list();
  }

  /**
   * The tenant the policy expression evaluates to on the current connection, or {@code null} when
   * no tenant is bound. This is the value Row-Level Security compares rows with.
   */
  static UUID policyTenant(JdbcClient jdbc) {
    return (UUID)
        jdbc.sql("select nullif(current_setting('app.tenant_id', true), '')::uuid as tenant")
            .query()
            .singleRow()
            .get("tenant");
  }

  /** Identifier of the server process behind the current connection: one per physical session. */
  static int backendPid(JdbcClient jdbc) {
    return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
  }
}
