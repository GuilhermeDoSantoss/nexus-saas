package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;

/**
 * Transforma uma linha de {@code subscriptions} com a de {@code plans} num {@link PlanPeriod}: o
 * único mapeamento, comum à reserva (ENT-02) e à consulta do plano (ENT-05), para as duas lerem do
 * mesmo jeito o período gravado. A linha tem de trazer {@code plan_code}, {@code status}, {@code
 * starts_at}, {@code ends_at} e {@code active_project_limit}.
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
