package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PaidTerms;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PlanCatalog} over the {@code plans} table.
 *
 * <p>Selects exactly the catalog columns the runtime role was granted (ADR-014); selecting any
 * other column would fail with a permission error, which is the point of the column grant. No
 * tenant transaction is required: the catalog is the same for every organization and holds no
 * customer data, so reading it inside or outside a tenant transaction reveals nothing about any
 * tenant.
 */
@Component
final class JdbcPlanCatalog implements PlanCatalog {

  private static final String FIND =
      """
      select code, active_project_limit, requires_payment, price_cents, currency, period_days
        from public.plans
       where code = :code
      """;

  private final JdbcClient jdbc;

  JdbcPlanCatalog(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public Optional<Plan> find(PlanCode code) {
    Objects.requireNonNull(code, "code");
    return jdbc.sql(FIND)
        .param("code", code.name())
        .query((row, rowNumber) ->
            new Plan(
                PlanCode.valueOf(row.getString("code")),
                row.getInt("active_project_limit"),
                paidTerms(row)))
        .optional();
  }

  /**
   * The terms of a plan that requires a payment. The database refuses such a plan without a price
   * (constraint {@code plans_paid_terms_complete}); if one ever got here, building the terms would
   * fail, because no missing value makes a valid {@link Money} or period, so a paid plan is never
   * offered for nothing.
   */
  private static Optional<PaidTerms> paidTerms(ResultSet row) throws SQLException {
    if (!row.getBoolean("requires_payment")) {
      return Optional.empty();
    }
    Money price =
        new Money(row.getLong("price_cents"), Currency.getInstance(row.getString("currency")));
    return Optional.of(new PaidTerms(price, row.getInt("period_days")));
  }
}
