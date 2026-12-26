package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators.Operator;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Suspension and reactivation of an organization ({@code ORG-04}, {@code GOV-21}, {@code GOV-35})
 * through the operator runbook, executed verbatim against PostgreSQL: the administrator registers
 * operators, each operator acts connected with their own login.
 *
 * <p>What it proves: each change writes state, history and audit in one transaction, with the
 * operator identified by the session's login; nobody can act as another operator or without being a
 * registered, active one; an operator cannot touch the tables directly; a repetition, an unknown
 * organization, a wrong reason or a failing audit insert changes nothing; no other row of the
 * organization is touched; the runtime role has no power over any of it; another organization is
 * unaffected; concurrent changes, a disable during a change and a business transaction holding the
 * organization row all serialize instead of deadlocking.
 */
@IntegrationTest
class OrganizationSuspensionIntegrationTest {

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId a;
  private TenantId b;
  private Operator operator;
  // Reads state and history with the runbook's blocks; never disabled by a test.
  private Operator reader;

  @BeforeEach
  void twoOrganizationsAndAnOperator() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Suspensão A");
    b = scenario.organization("Suspensão B");
    operator = PlatformOperators.register();
    reader = PlatformOperators.register();
  }

  @Test
  void suspensionAndReactivationWriteStateHistoryAndAuditTogether() throws SQLException {
    assertThat(suspend(a, "SECURITY_INCIDENT").getFirst()).contains("SUSPENDED 1");
    assertThat(status(a)).startsWith("SUSPENDED SECURITY_INCIDENT ").endsWith(" 1");
    assertThat(history(a)).hasSize(1);
    assertThat(history(a).getFirst())
        .contains("ACTIVE SUSPENDED SECURITY_INCIDENT " + operator.handle() + " OPS-TEST-0001");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001");

    assertThat(reactivate(a, "ISSUE_RESOLVED").getFirst()).contains("ACTIVE 2");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
    assertThat(history(a)).hasSize(2);
    assertThat(history(a).getLast()).contains("SUSPENDED ACTIVE ISSUE_RESOLVED");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001",
            "organization.reactivated PLATFORM_OPERATOR "
                + operator.id()
                + " "
                + a
                + " OPS-TEST-0001");
  }

  /**
   * The history cannot be rewritten, even by the administrator, and an active organization cannot
   * keep a leftover suspension date or reason: each column is tied to the status on its own.
   */
  @Test
  void theHistoryIsAppendOnlyAndAnActiveOrganizationKeepsNoSuspension() throws SQLException {
    suspend(a, "TERMS_VIOLATION");
    reactivate(a, "SUSPENDED_IN_ERROR");

    for (String sql :
        List.of(
            "update public.organization_status_changes set reason = 'LEGAL_REQUEST'"
                + " where tenant_id = ?",
            "delete from public.organization_status_changes where tenant_id = ?")) {
      assertRefused(() -> asAdministrator(sql, a.value()), "42501");
    }
    assertRefused(() -> asAdministrator("truncate public.organization_status_changes"), "42501");
    assertThat(history(a)).hasSize(2);

    assertRefused(
        () ->
            asAdministrator(
                "update public.tenants set suspension_reason = 'TERMS_VIOLATION' where id = ?",
                a.value()),
        "23514");
    assertRefused(
        () ->
            asAdministrator(
                "update public.tenants set suspended_at = now() where id = ?", a.value()),
        "23514");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
  }

  /** A target that is not a status is a wrong argument, not a repetition. */
  @Test
  void aTargetOtherThanActiveOrSuspendedIsRefusedAsAWrongArgument() throws SQLException {
    assertRefused(
        () ->
            asOperator(
                operator,
                "select * from public.change_organization_status(?, 'DELETED',"
                    + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
                a.value()),
        "NXO04");
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
  }

  /** The domain rule: changing to the state it already has is a conflict, not a no-op. */
  @Test
  void aRepetitionIsRefusedAndChangesNothing() throws SQLException {
    suspend(a, "CUSTOMER_REQUEST");

    assertRefused(() -> suspend(a, "CUSTOMER_REQUEST"), "NXO03");
    assertThat(status(a)).endsWith(" 1");
    assertThat(history(a)).hasSize(1);

    reactivate(a, "CUSTOMER_REQUEST");
    assertRefused(() -> reactivate(a, "CUSTOMER_REQUEST"), "NXO03");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
    assertThat(history(a)).hasSize(2);
    assertThat(audit(a)).hasSize(2);
  }

  @Test
  void anUnknownOrganizationReasonOrReferenceChangesNothing() throws SQLException {
    TenantId unknown = new TenantId(UUID.randomUUID());
    assertRefused(() -> suspend(unknown, "TERMS_VIOLATION"), "NXO02");
    // A reactivation reason for a suspension, and an unknown reason.
    assertRefused(() -> suspend(a, "ISSUE_RESOLVED"), "NXO04");
    assertRefused(() -> suspend(a, "BECAUSE"), "NXO04");
    assertRefused(() -> operator.suspend(a.value(), "LEGAL_REQUEST", "x"), "23514");

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
    assertThat(audit(a)).isEmpty();
  }

  /**
   * The operator is the session's login, never an argument: a member of the operators' group that
   * is not registered, a registered operator marked disabled, and a login disabled by the runbook
   * cannot act. Nor can the administrator borrow an operator's role with SET ROLE: that changes
   * {@code current_user}, not {@code session_user}, and the administrator is no operator.
   */
  @Test
  void onlyTheSessionLoginOfAnActiveRegisteredOperatorActs() throws SQLException {
    Operator unregistered = PlatformOperators.register();
    asAdministrator("delete from public.platform_operators where id = ?", unregistered.id());
    assertRefused(
        () -> unregistered.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"), "NXO01");
    assertRefused(() -> unregistered.run("status", Map.of("tenant_id", a.value())), "NXO01");

    Operator marked = PlatformOperators.register();
    asAdministrator(
        "update public.platform_operators set status = 'DISABLED' where id = ?", marked.id());
    assertRefused(() -> marked.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"), "NXO01");

    Operator disabled = PlatformOperators.register();
    PlatformOperators.disable(disabled);
    assertThatThrownBy(() -> disabled.suspend(a.value(), "TERMS_VIOLATION", "OPS-TEST-0001"))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("not permitted to log in");

    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser()) {
      admin.setAutoCommit(false);
      try (PreparedStatement borrow =
          admin.prepareStatement("select set_config('role', ?, true)")) {
        borrow.setString(1, operator.login());
        borrow.execute();
      }
      try (PreparedStatement change =
          admin.prepareStatement(
              "select * from public.change_organization_status(?, 'SUSPENDED',"
                  + " 'TERMS_VIOLATION', 'OPS-TEST-0001')")) {
        change.setObject(1, a.value());
        assertThatThrownBy(change::executeQuery)
            .isInstanceOf(SQLException.class)
            .satisfies(
                failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("NXO01"));
      }
      admin.rollback();
    }

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
  }

  /**
   * An operator holds nothing but EXECUTE on the lifecycle functions: no table can be read or
   * changed directly, and no temporary object can be created to stand in for one.
   */
  @Test
  void anOperatorCannotTouchTheTablesDirectly() throws SQLException {
    for (String sql :
        List.of(
            "select count(*) from public.tenants",
            "update public.tenants set status = 'SUSPENDED' where id = ?",
            "select count(*) from public.platform_operators",
            "select count(*) from public.organization_status_changes",
            "select count(*) from public.audit_events",
            "create temporary table tenants (id uuid)")) {
      Object[] values = sql.contains("?") ? new Object[] {a.value()} : new Object[0];
      assertThatThrownBy(() -> asOperator(operator, sql, values))
          .as(sql)
          .isInstanceOf(SQLException.class)
          .satisfies(
              failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("42501"));
    }
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
  }

  /**
   * Two operators suspending the same organization at once: the second waits for the first, then
   * sees the suspension and is refused as a repetition. One change, one history row, one event.
   */
  @Test
  void concurrentChangesOfTwoOperatorsSerialize() throws Exception {
    Operator other = PlatformOperators.register();
    try (Connection first = connectAs(operator)) {
      first.setAutoCommit(false);
      change(first, a.value(), "SUSPENDED", "TERMS_VIOLATION");

      CompletableFuture<Void> second =
          CompletableFuture.runAsync(() -> {
            try {
              other.suspend(a.value(), "LEGAL_REQUEST", "OPS-TEST-0002");
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(second).as("waits for the first change").isNotDone();

      first.commit();
      assertThatThrownBy(() -> second.get(10, TimeUnit.SECONDS))
          .hasRootCauseInstanceOf(SQLException.class)
          .rootCause()
          .satisfies(
              failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo("NXO03"));
    }
    assertThat(status(a)).startsWith("SUSPENDED TERMS_VIOLATION").endsWith(" 1");
    assertThat(history(a)).hasSize(1);
    assertThat(audit(a)).hasSize(1);
  }

  /**
   * Disabling an operator while their change is in flight: the disable waits for the change (the
   * operator row is locked FOR SHARE), the change commits, and the operator can act no more.
   */
  @Test
  void aDisableDuringAChangeWaitsForItAndThenStopsTheOperator() throws Exception {
    try (Connection inFlight = connectAs(operator)) {
      inFlight.setAutoCommit(false);
      change(inFlight, a.value(), "SUSPENDED", "SECURITY_INCIDENT");

      CompletableFuture<Void> disable =
          CompletableFuture.runAsync(() -> {
            try {
              PlatformOperators.disable(operator);
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(disable).as("waits for the change in flight").isNotDone();

      inFlight.commit();
      disable.get(10, TimeUnit.SECONDS);
    }
    assertThat(status(a)).startsWith("SUSPENDED SECURITY_INCIDENT").endsWith(" 1");
    assertThatThrownBy(() -> operator.reactivate(a.value(), "ISSUE_RESOLVED", "OPS-TEST-0003"))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("not permitted to log in");
  }

  /** No state change without its audit event: a failing audit insert undoes everything. */
  @Test
  void aFailingAuditInsertRollsBackTheWholeChange() throws SQLException {
    // A fault injected for this organization only: the audit insert of the procedure fails. The
    // trigger and its function are fixed text; the organization is named in a control table and
    // bound as a parameter, so no statement is built from a value.
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      statement.execute("create table public.test_audit_fault (tenant_id uuid primary key)");
      statement.execute(
          // SECURITY DEFINER: the audit insert runs as the owner of the lifecycle functions, which
          // must not need any privilege on this test table.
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
        fault.setObject(1, a.value());
        fault.executeUpdate();
      }
    }
    try {
      assertThatThrownBy(() -> suspend(a, "TERMS_VIOLATION"))
          .hasMessageContaining("audit unavailable");
    } finally {
      try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
          Statement statement = admin.createStatement()) {
        statement.execute("drop trigger test_audit_fault on public.audit_events");
        statement.execute("drop function public.test_audit_fault()");
        statement.execute("drop table public.test_audit_fault");
      }
    }

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
    assertThat(audit(a)).isEmpty();
  }

  /** Nothing of the organization is deleted or changed by a suspension and a reactivation. */
  @Test
  void suspensionAndReactivationTouchNothingElse() throws SQLException {
    Map<String, Long> before = footprint(a);

    suspend(a, "TERMS_VIOLATION");
    assertThat(footprint(a)).isEqualTo(before);
    reactivate(a, "SUSPENDED_IN_ERROR");

    assertThat(footprint(a)).isEqualTo(before);
  }

  @Test
  void anotherOrganizationIsUnaffected() throws SQLException {
    suspend(a, "TERMS_VIOLATION");

    assertThat(status(b)).isEqualTo("ACTIVE null null 0");
    assertThat(history(b)).isEmpty();
    assertThat(audit(b)).isEmpty();
  }

  /** The application can neither run the procedure nor read or write what it changes. */
  @Test
  void theRuntimeRoleHasNoPowerOverTheLifecycle() throws SQLException {
    try (Connection runtime =
        DriverManager.getConnection(
            PostgresTestDatabase.shared().jdbcUrl(),
            PostgresTestDatabase.RUNTIME_ROLE,
            PostgresTestDatabase.shared().runtimePassword())) {
      // Every value is a bound parameter; the statements themselves are fixed text.
      Map<String, List<Object>> statements =
          Map.of(
              "select * from public.change_organization_status(?, 'SUSPENDED',"
                  + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
              List.of(a.value()),
              "select * from public.organization_lifecycle_status(?)",
              List.of(a.value()),
              "select * from public.organization_lifecycle_history(?)",
              List.of(a.value()),
              "select count(*) from public.platform_operators",
              List.of(),
              "select count(*) from public.organization_status_changes",
              List.of(),
              "update public.tenants set status = 'SUSPENDED' where id = ?",
              List.of(a.value()));
      for (Map.Entry<String, List<Object>> entry : statements.entrySet()) {
        try (PreparedStatement statement = runtime.prepareStatement(entry.getKey())) {
          for (int index = 0; index < entry.getValue().size(); index++) {
            statement.setObject(index + 1, entry.getValue().get(index));
          }
          assertThatThrownBy(statement::execute)
              .as(entry.getKey())
              .hasMessageContaining("permission denied");
        }
      }
    }
    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
  }

  /**
   * A business transaction that holds the organization row (the settings change locks it) makes the
   * suspension wait, then the suspension applies: serialized, no deadlock, no lost change.
   */
  @Test
  void aTransactionHoldingTheOrganizationRowSerializesWithTheSuspension() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("update public.tenants set version = version + 1 where id = ?")) {
        lock.setObject(1, a.value());
        lock.executeUpdate();
      }

      CompletableFuture<List<String>> suspension =
          CompletableFuture.supplyAsync(() -> {
            try {
              return suspend(a, "TERMS_VIOLATION");
            } catch (SQLException failure) {
              throw new IllegalStateException(failure);
            }
          });
      Thread.sleep(500);
      assertThat(suspension).as("waits for the row lock").isNotDone();

      holder.commit();
      assertThat(suspension.get(10, TimeUnit.SECONDS).getFirst()).contains("SUSPENDED 2");
    }
    assertThat(status(a)).startsWith("SUSPENDED TERMS_VIOLATION").endsWith(" 2");
  }

  private List<String> suspend(TenantId tenant, String reason) throws SQLException {
    return operator.suspend(tenant.value(), reason, "OPS-TEST-0001");
  }

  private List<String> reactivate(TenantId tenant, String reason) throws SQLException {
    return operator.reactivate(tenant.value(), reason, "OPS-TEST-0001");
  }

  private static Connection connectAs(Operator operator) throws SQLException {
    return DriverManager.getConnection(
        PostgresTestDatabase.shared().jdbcUrl(), operator.login(), operator.password());
  }

  // One change in the caller's open transaction, so a test can hold its locks.
  private static void change(Connection connection, UUID tenant, String target, String reason)
      throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "select * from public.change_organization_status(?, ?, ?, 'OPS-TEST-0001')")) {
      statement.setObject(1, tenant);
      statement.setString(2, target);
      statement.setString(3, reason);
      statement.executeQuery().close();
    }
  }

  // A fixed statement run with an operator's own login, every value bound as a parameter.
  private static void asOperator(Operator operator, String sql, Object... values)
      throws SQLException {
    try (Connection connection = connectAs(operator);
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setObject(index + 1, values[index]);
      }
      statement.execute();
    }
  }

  // status reason suspended-at-present version, read with the runbook's own status block. The row
  // is "id status reason suspended_at version"; a present instant prints as a date and a time.
  private String status(TenantId tenant) throws SQLException {
    String row = reader.run("status", Map.of("tenant_id", tenant.value())).getFirst();
    String[] parts = row.split(" ");
    String suspendedAt = parts.length > 5 ? "present" : parts[3];
    return parts[1] + " " + parts[2] + " " + suspendedAt + " " + parts[parts.length - 1];
  }

  private List<String> history(TenantId tenant) throws SQLException {
    return reader.run("history", Map.of("tenant_id", tenant.value()));
  }

  private static List<String> audit(TenantId tenant) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement(
                "select action, actor_kind, actor_identity_id, resource_id, correlation_id"
                    + " from public.audit_events where tenant_id = ?"
                    + " and action in ('organization.suspended', 'organization.reactivated')"
                    + " order by occurred_at, id")) {
      statement.setObject(1, tenant.value());
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          rows.add(
              row.getString(1)
                  + " "
                  + row.getString(2)
                  + " "
                  + row.getString(3)
                  + " "
                  + row.getString(4)
                  + " "
                  + row.getString(5));
        }
      }
    }
    return rows;
  }

  // One fixed statement over every table of the organization: row count and a checksum of the
  // content per table, the organization bound once per table as a parameter.
  private static final String FOOTPRINT =
      "select 'memberships', count(*), coalesce(sum(hashtext(t::text)), 0) from public.memberships t where t.tenant_id = ?"
          + " union all select 'invitations', count(*), coalesce(sum(hashtext(t::text)), 0) from public.invitations t where t.tenant_id = ?"
          + " union all select 'projects', count(*), coalesce(sum(hashtext(t::text)), 0) from public.projects t where t.tenant_id = ?"
          + " union all select 'project_members', count(*), coalesce(sum(hashtext(t::text)), 0) from public.project_members t where t.tenant_id = ?"
          + " union all select 'tasks', count(*), coalesce(sum(hashtext(t::text)), 0) from public.tasks t where t.tenant_id = ?"
          + " union all select 'subscriptions', count(*), coalesce(sum(hashtext(t::text)), 0) from public.subscriptions t where t.tenant_id = ?"
          + " union all select 'usage', count(*), coalesce(sum(hashtext(t::text)), 0) from public.usage t where t.tenant_id = ?"
          + " union all select 'service_principal_links', count(*), coalesce(sum(hashtext(t::text)), 0) from public.service_principal_links t where t.tenant_id = ?";

  private static Map<String, Long> footprint(TenantId tenant) throws SQLException {
    Map<String, Long> counts = new TreeMap<>();
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(FOOTPRINT)) {
      for (int index = 1; index <= 8; index++) {
        statement.setObject(index, tenant.value());
      }
      try (ResultSet row = statement.executeQuery()) {
        while (row.next()) {
          counts.put(row.getString(1) + ".rows", row.getLong(2));
          counts.put(row.getString(1) + ".content", row.getLong(3));
        }
      }
    }
    return counts;
  }

  // A fixed statement run by the administrator, every value bound as a parameter.
  private static void asAdministrator(String sql, Object... values) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = admin.prepareStatement(sql)) {
      for (int index = 0; index < values.length; index++) {
        statement.setObject(index + 1, values[index]);
      }
      statement.execute();
    }
  }

  private static void assertRefused(ThrowingCall call, String sqlState) {
    assertThatThrownBy(call::run)
        .isInstanceOf(SQLException.class)
        .satisfies(
            failure -> assertThat(((SQLException) failure).getSQLState()).isEqualTo(sqlState));
  }

  @FunctionalInterface
  private interface ThrowingCall {
    void run() throws Exception;
  }
}
