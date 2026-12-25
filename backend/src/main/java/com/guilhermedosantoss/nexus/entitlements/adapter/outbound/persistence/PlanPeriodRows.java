package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;

/**
 * Turns a row of {@code subscriptions} joined with {@code plans} into a {@link PlanPeriod}: the one
 * mapping the reservation (ENT-02) and the plan query (ENT-05) share, so both read the stored
 * period the same way. The row must carry {@code plan_code}, {@code status}, {@code starts_at},
 * {@code ends_at} and {@code active_project_limit}.
 */
final class PlanPeriodRows {

  private PlanPeriodRows() {}

  static PlanPeriod period(ResultSet row) throws SQLException {
    OffsetDateTime endsAt = row.getObject("ends_at", OffsetDateTime.class);
    return new PlanPeriod(
        PlanCode.valueOf(row.getString("plan_code")),
        "SUSPENDED".equals(row.getString("status")),
        row.getObject("starts_at", OffsetDateTime.class).toInstant(),
        endsAt == null ? null : endsAt.toInstant(),
        row.getInt("active_project_limit"));
  }
}
