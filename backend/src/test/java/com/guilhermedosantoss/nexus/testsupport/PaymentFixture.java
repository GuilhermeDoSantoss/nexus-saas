package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Payments that already happened, and oracles that read the stored ones back as the container
 * superuser, independently of the code under test (PAY-03).
 */
public final class PaymentFixture {

  private PaymentFixture() {}

  /**
   * A declined card payment asked by {@code owner}: finished, so it neither blocks nor answers the
   * next purchase of the organization.
   */
  public static UUID declined(TenantId tenant, IdentityId owner) throws SQLException {
    UUID id = UUID.randomUUID();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
                    + " amount_cents, currency, method, status, provider, idempotency_key,"
                    + " payload_hash) values (?, ?, ?, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD',"
                    + " 'DECLINED', 'SIMULATED', ?, repeat('0', 64))")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, id);
      statement.setObject(3, owner.value());
      statement.setString(4, "fixture-" + id);
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
    return id;
  }

  /**
   * A confirmed card payment of {@code tenant}, made by any of its members, whose period is still
   * to be written by the caller.
   */
  public static UUID confirmed(TenantId tenant, Instant confirmedAt) throws SQLException {
    UUID id = UUID.randomUUID();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
                    + " amount_cents, currency, method, status, provider, provider_reference,"
                    + " idempotency_key, payload_hash, confirmed_at)"
                    + " select tenant_id, ?, identity_id, 'PRO', 30, 4990, 'BRL', 'CREDIT_CARD',"
                    + " 'CONFIRMED', 'SIMULATED', ?, ?, repeat('0', 64), ?"
                    + " from public.memberships where tenant_id = ? limit 1")) {
      statement.setObject(1, id);
      statement.setString(2, "fixture-" + id);
      statement.setString(3, "fixture-" + id);
      statement.setTimestamp(4, Timestamp.from(confirmedAt));
      statement.setObject(5, tenant.value());
      assertThat(statement.executeUpdate()).as("an organization with a member").isEqualTo(1);
    }
    return id;
  }

  /**
   * A card payment of {@code tenant} made with PagBank, by any of its members, whose creation was
   * never answered: nobody knows its charge.
   */
  public static UUID withoutItsCharge(TenantId tenant) throws SQLException {
    UUID id = UUID.randomUUID();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
                    + " amount_cents, currency, method, status, provider, idempotency_key,"
                    + " payload_hash) select tenant_id, ?, identity_id, 'PRO', 30, 4990, 'BRL',"
                    + " 'CREDIT_CARD', 'PROCESSING', 'PAGBANK', ?, repeat('0', 64)"
                    + " from public.memberships where tenant_id = ? limit 1")) {
      statement.setObject(1, id);
      statement.setString(2, "fixture-" + id);
      statement.setObject(3, tenant.value());
      assertThat(statement.executeUpdate()).as("an organization with a member").isEqualTo(1);
    }
    return id;
  }

  /** Money that arrived for {@code payment} and that nobody dealt with yet; its identifier. */
  public static UUID diverged(TenantId tenant, UUID payment) throws SQLException {
    UUID id = UUID.randomUUID();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.payment_divergences (tenant_id, id, payment_id,"
                    + " provider_reference, amount_cents, currency, reason)"
                    + " values (?, ?, ?, ?, 4990, 'BRL', 'LATE_PAYMENT')")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, id);
      statement.setObject(3, payment);
      statement.setString(4, "fixture-" + id);
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
    return id;
  }

  /**
   * The payments of {@code tenant} in the order they were created, each as {@code method status
   * cents version}.
   */
  public static List<String> of(TenantId tenant) throws SQLException {
    return texts(
        "select concat_ws(' ', method, status, amount_cents, version) from public.payments"
            + " where tenant_id = ? order by created_at, id",
        tenant.value());
  }

  /** The audit events of the payments of {@code tenant}: {@code action resource actor}. */
  public static List<String> audited(TenantId tenant) throws SQLException {
    return texts(
        "select concat_ws(' ', action, resource_id, actor_identity_id) from public.audit_events"
            + " where tenant_id = ? and action like 'payment.%' order by occurred_at, action",
        tenant.value());
  }

  /** The first column of every row, as text. */
  public static List<String> texts(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        List<String> found = new ArrayList<>();
        while (rows.next()) {
          found.add(rows.getString(1));
        }
        return found;
      }
    }
  }
}
