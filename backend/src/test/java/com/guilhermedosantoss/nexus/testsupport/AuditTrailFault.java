package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * An audit trail that refuses every event of one organization while a test runs its body: what
 * proves that an operator procedure writes everything or nothing. The other organizations of the
 * shared database are not affected.
 *
 * <p>The trigger and its function are fixed text. The organization is named in a control table and
 * bound as a parameter, so no statement is built from a value. The function is {@code SECURITY
 * DEFINER} because the insert runs as the owner of the procedure, which must not need any privilege
 * on this test table.
 */
public final class AuditTrailFault {

  /** What the refused insert says. */
  public static final String MESSAGE = "audit unavailable";

  private AuditTrailFault() {}

  /** What a test does, and asserts, while the trail refuses. */
  @FunctionalInterface
  public interface Body {
    void run() throws SQLException;
  }

  public static void during(TenantId tenant, Body body) throws SQLException {
    install(tenant);
    try {
      body.run();
    } finally {
      remove();
    }
  }

  private static void install(TenantId tenant) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute("create table public.test_audit_fault (tenant_id uuid primary key)");
      statement.execute(
          "create function public.test_audit_fault() returns trigger language plpgsql"
              + " security definer set search_path = pg_catalog as $$"
              + " begin if exists (select 1 from public.test_audit_fault f"
              + " where f.tenant_id = new.tenant_id) then raise exception 'audit unavailable';"
              + " end if; return new; end $$");
      statement.execute(
          "create trigger test_audit_fault before insert on public.audit_events"
              + " for each row execute function public.test_audit_fault()");
      try (PreparedStatement fault =
          admin.prepareStatement("insert into public.test_audit_fault (tenant_id) values (?)")) {
        fault.setObject(1, tenant.value());
        fault.executeUpdate();
      }
    }
  }

  private static void remove() throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute("drop trigger test_audit_fault on public.audit_events");
      statement.execute("drop function public.test_audit_fault()");
      statement.execute("drop table public.test_audit_fault");
    }
  }
}
