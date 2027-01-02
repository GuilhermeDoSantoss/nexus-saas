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
 * O {@link PlanCatalog} sobre a tabela {@code plans}.
 *
 * <p>Seleciona exatamente as colunas do catálogo que a role de runtime recebeu (ADR-014);
 * selecionar qualquer outra falharia com erro de permissão, que é a razão da concessão por coluna.
 * Não exige transação de tenant: o catálogo é o mesmo para todas as organizações e não tem dados de
 * clientes, então lê-lo dentro ou fora de uma não revela nada sobre nenhuma.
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
   * As condições de um plano que exige pagamento. O banco recusa um plano desses sem preço
   * (constraint {@code plans_paid_terms_complete}); se um chegasse aqui, montar as condições
   * falharia, porque nenhum valor ausente forma um {@link Money} ou um período válido. Assim, um
   * plano pago nunca é oferecido de graça.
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
