package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.OperatorRunbook;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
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
 * Suspension and reactivation of an organization ({@code ORG-04}, {@code GOV-21}) through the
 * operator runbook, executed verbatim against PostgreSQL as the database administrator.
 *
 * <p>What it proves: each change writes state, history and audit in one transaction; a repetition,
 * an unknown organization or operator, a wrong reason or a failing audit insert changes nothing; no
 * other row of the organization is touched; the runtime role has no power over any of it; another
 * organization is unaffected; a business transaction holding the organization row serializes with
 * the suspension instead of deadlocking.
 */
@IntegrationTest
class OrganizationSuspensionIntegrationTest {

  private static final OperatorRunbook RUNBOOK =
      new OperatorRunbook("docs/operations/runbooks/organization-suspension.md");

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId a;
  private TenantId b;
  private UUID operator;

  @BeforeEach
  void twoOrganizationsAndAnOperator() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Suspensão A");
    b = scenario.organization("Suspensão B");
    operator = register("op-" + UUID.randomUUID().toString().substring(0, 8));
  }

  @Test
  void suspensionAndReactivationWriteStateHistoryAndAuditTogether() throws SQLException {
    assertThat(suspend(a, "SECURITY_INCIDENT").getFirst()).contains("SUSPENDED 1");
    assertThat(status(a)).startsWith("SUSPENDED SECURITY_INCIDENT ").endsWith(" 1");
    assertThat(history(a)).hasSize(1);
    assertThat(history(a).getFirst())
        .contains("ACTIVE SUSPENDED SECURITY_INCIDENT", "OPS-TEST-0001");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR " + operator + " " + a + " OPS-TEST-0001");

    assertThat(reactivate(a, "ISSUE_RESOLVED").getFirst()).contains("ACTIVE 2");
    assertThat(status(a)).isEqualTo("ACTIVE null null 2");
    assertThat(history(a)).hasSize(2);
    assertThat(history(a).getLast()).contains("SUSPENDED ACTIVE ISSUE_RESOLVED");
    assertThat(audit(a))
        .containsExactly(
            "organization.suspended PLATFORM_OPERATOR " + operator + " " + a + " OPS-TEST-0001",
            "organization.reactivated PLATFORM_OPERATOR " + operator + " " + a + " OPS-TEST-0001");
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
            asAdministrator(
                "select * from public.change_organization_status(?, ?, 'DELETED',"
                    + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
                operator,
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
  void anUnknownOrganizationOperatorReasonOrReferenceChangesNothing() throws SQLException {
    TenantId unknown = new TenantId(UUID.randomUUID());
    assertRefused(() -> suspend(unknown, "TERMS_VIOLATION"), "NXO02");

    assertRefused(
        () -> RUNBOOK.query("suspend", variables(UUID.randomUUID(), a, "TERMS_VIOLATION")),
        "NXO01");
    RUNBOOK.run("disable-operator", Map.of("handle", handleOf(operator)));
    assertRefused(() -> suspend(a, "TERMS_VIOLATION"), "NXO01");

    UUID active = register("op-" + UUID.randomUUID().toString().substring(0, 8));
    // A reactivation reason for a suspension, and an unknown reason.
    assertRefused(() -> RUNBOOK.query("suspend", variables(active, a, "ISSUE_RESOLVED")), "NXO04");
    assertRefused(() -> RUNBOOK.query("suspend", variables(active, a, "BECAUSE")), "NXO04");
    Map<String, Object> badReference = new HashMap<>(variables(active, a, "LEGAL_REQUEST"));
    badReference.put("reference", "x");
    assertRefused(() -> RUNBOOK.query("suspend", badReference), "23514");

    assertThat(status(a)).isEqualTo("ACTIVE null null 0");
    assertThat(history(a)).isEmpty();
    assertThat(audit(a)).isEmpty();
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
          "create function public.test_audit_fault() returns trigger language plpgsql as $$"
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
              "select * from public.change_organization_status(?, ?, 'SUSPENDED',"
                  + " 'TERMS_VIOLATION', 'OPS-TEST-0001')",
              List.of(operator, a.value()),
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

  private UUID register(String handle) throws SQLException {
    String row = RUNBOOK.query("register-operator", Map.of("handle", handle)).getFirst();
    return UUID.fromString(row.substring(0, row.indexOf(' ')));
  }

  private String handleOf(UUID id) throws SQLException {
    try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            admin.prepareStatement("select handle from public.platform_operators where id = ?")) {
      statement.setObject(1, id);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getString(1);
      }
    }
  }

  private List<String> suspend(TenantId tenant, String reason) throws SQLException {
    return RUNBOOK.query("suspend", variables(operator, tenant, reason));
  }

  private List<String> reactivate(TenantId tenant, String reason) throws SQLException {
    return RUNBOOK.query("reactivate", variables(operator, tenant, reason));
  }

  private static Map<String, Object> variables(UUID operatorId, TenantId tenant, String reason) {
    return Map.of(
        "operator_id",
        operatorId,
        "tenant_id",
        tenant.value(),
        "reason",
        reason,
        "reference",
        "OPS-TEST-0001");
  }

  // status reason suspended-at-present version
  private static String status(TenantId tenant) throws SQLException {
    String row = RUNBOOK.query("status", Map.of("tenant_id", tenant.value())).getFirst();
    String[] parts = row.split(" ");
    String suspendedAt = parts.length > 4 ? "present" : parts[2];
    return parts[0] + " " + parts[1] + " " + suspendedAt + " " + parts[parts.length - 1];
  }

  private static List<String> history(TenantId tenant) throws SQLException {
    return RUNBOOK.query("history", Map.of("tenant_id", tenant.value()));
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
