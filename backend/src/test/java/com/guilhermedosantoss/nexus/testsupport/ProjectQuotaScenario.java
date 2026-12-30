package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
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
 * Organizations prepared for project quota tests (ENT-02, ENT-03, PRJ-01), and oracles that read
 * the stored result back as the container superuser, independently of the code under test.
 *
 * <p>An organization on FREE is opened through the real {@link StartFreePlanUseCase}, as
 * provisioning does. What would take a whole flow of another module to reach, such as a PRO period
 * with the dates that a test needs, or projects that already exist, is written as the superuser
 * here, in tests only: at runtime only a confirmed payment starts a PRO period (PAY-04).
 */
public final class ProjectQuotaScenario {

  private final TenantAccessScenario organizations;
  private final StartFreePlanUseCase startFreePlan;

  public ProjectQuotaScenario(
      TenantAccessScenario organizations, StartFreePlanUseCase startFreePlan) {
    this.organizations = organizations;
    this.startFreePlan = startFreePlan;
  }

  /** A new active organization with its FREE baseline and its usage counter at zero. */
  public TenantId organizationOnFree(String label) {
    TenantId tenant = organizations.organization(label);
    startFreePlan.execute(new TenantContext(tenant, new IdentityId(UUID.randomUUID())));
    return tenant;
  }

  /**
   * {@code count} active projects created by {@code creator} (a member of the organization) and the
   * counter advanced to match, as if they had been created one by one.
   */
  public static void occupy(TenantId tenant, IdentityId creator, int count) throws SQLException {
    update(
        "insert into public.projects (tenant_id, id, name, created_by)"
            + " select ?, gen_random_uuid(), 'Existente ' || g, ? from generate_series(1, ?) g",
        count,
        tenant.value(),
        creator.value(),
        count);
    update(
        "update public.usage set active_projects = active_projects + ? where tenant_id = ?",
        1,
        count,
        tenant.value());
  }

  /**
   * A PRO period of the organization with the payment that bought it, which some member of the
   * organization made: the database accepts no period without one. Tests only.
   *
   * @return the identifier of the period
   */
  public static UUID paidPeriod(TenantId tenant, String status, Instant startsAt, Instant endsAt)
      throws SQLException {
    UUID payment = PaymentFixture.confirmed(tenant, startsAt);
    UUID period = UUID.randomUUID();
    update(
        "insert into public.subscriptions"
            + " (tenant_id, id, plan_code, status, starts_at, ends_at, payment_id)"
            + " values (?, ?, 'PRO', ?, ?, ?, ?)",
        1,
        tenant.value(),
        period,
        status,
        Timestamp.from(startsAt),
        Timestamp.from(endsAt),
        payment);
    return period;
  }

  /** Removes the usage counter: a broken provisioning the reservation must fail closed on. */
  public static void dropCounter(TenantId tenant) throws SQLException {
    update("delete from public.usage where tenant_id = ?", 1, tenant.value());
  }

  /** Removes the FREE baseline: a broken provisioning the reservation must fail closed on. */
  public static void dropBaseline(TenantId tenant) throws SQLException {
    update(
        "delete from public.subscriptions where tenant_id = ? and plan_code = 'FREE'",
        1,
        tenant.value());
  }

  /** The usage counter as stored. */
  public static int counter(TenantId tenant) throws SQLException {
    return number("select active_projects from public.usage where tenant_id = ?", tenant.value());
  }

  /** Active projects as stored, counted independently of the counter. */
  public static int activeProjects(TenantId tenant) throws SQLException {
    return number(
        "select count(*) from public.projects where tenant_id = ? and status = 'ACTIVE'",
        tenant.value());
  }

  /** Creator assignments as stored. */
  public static int assignments(TenantId tenant) throws SQLException {
    return number(
        "select count(*) from public.project_members where tenant_id = ?", tenant.value());
  }

  /** Audit events of {@code action} in the organization. */
  public static int audited(TenantId tenant, String action) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ? and action = ?",
        tenant.value(),
        action);
  }

  private static void update(String sql, int expectedRows, Object... parameters)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(expectedRows);
    }
  }

  private static int number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        assertThat(rows.next()).as(sql).isTrue();
        return rows.getInt(1);
      }
    }
  }
}
