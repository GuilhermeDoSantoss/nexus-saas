package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PaidTerms;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O catálogo de planos no banco real ({@code ENT-01}, {@code PAY-01}): uma fonte só para os
 * números, que a role de runtime lê sem poder mudar.
 *
 * <p>O catálogo esperado abaixo é o documentado, escrito à mão: os limites do Blueprint (FREE, 5
 * projetos ativos; PRO, 50) e o preço e o período da decisão do responsável pelo produto (PRO, R$
 * 49,90 por 30 dias, {@code GOV-38}). É a ponte entre a documentação e o banco: se uma migration
 * muda um número sem que a documentação e este teste mudem junto, o build é reprovado.
 *
 * <p>A interface apresenta o que cada plano oferece a partir de um arquivo próprio, porque nenhuma
 * rota responde o catálogo. O limite, o preço e o período dele também são comparados aqui: uma
 * pessoa não pode ler uma oferta que a aplicação não cumpriria, nem um preço que não é o cobrado.
 */
@IntegrationTest
class PlanCatalogIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String CHECK_VIOLATION = "23514";

  private static final Map<PlanCode, Plan> DOCUMENTED_CATALOG =
      Map.of(
          PlanCode.FREE, new Plan(PlanCode.FREE, 5, Optional.empty()),
          PlanCode.PRO,
              new Plan(PlanCode.PRO, 50, Optional.of(new PaidTerms(Money.brl(4990), 30))));

  /** O que as páginas apresentam como a oferta de cada plano. */
  private static final String INTERFACE_OFFER_FILE = "frontend/src/shared/utils/plans.js";

  /** Um plano desse arquivo, numa linha: o código, o limite, o preço em centavos e os dias. */
  private static final Pattern INTERFACE_OFFER =
      Pattern.compile(
          "(\\w+): Object\\.freeze\\(\\{ activeProjectLimit: (\\d+), priceInCents: (\\d+),"
              + " periodInDays: (\\d+|null) \\}\\)");

  @Autowired private PlanCatalog catalog;
  @Autowired private JdbcClient runtime;

  @Test
  void theRuntimeRoleReadsExactlyTheDocumentedCatalog() {
    for (PlanCode code : PlanCode.values()) {
      assertThat(catalog.find(code)).as(code.name()).contains(DOCUMENTED_CATALOG.get(code));
    }
  }

  @Test
  void theStoredCatalogHasNoPlanBeyondTheDocumentedOnes() throws SQLException {
    Map<PlanCode, Plan> stored = new HashMap<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select code, active_project_limit, requires_payment, price_cents, currency,"
                    + " period_days from public.plans")) {
      while (row.next()) {
        PlanCode code = PlanCode.valueOf(row.getString(1));
        Optional<PaidTerms> terms =
            row.getBoolean(3)
                ? Optional.of(
                    new PaidTerms(
                        new Money(row.getLong(4), Currency.getInstance(row.getString(5))),
                        row.getInt(6)))
                : Optional.empty();
        stored.put(code, new Plan(code, row.getInt(2), terms));
      }
    }
    assertThat(stored).isEqualTo(DOCUMENTED_CATALOG);
  }

  /**
   * É comparado com o que a role de runtime lê, e não com a lista de cima, para o arquivo das
   * páginas acompanhar o banco. Todo plano do domínio tem de ser encontrado: um arquivo escrito de
   * outro jeito falha aqui, em vez de não deixar nada para comparar. O arquivo escreve um plano que
   * não custa nada como zero centavos e sem período; o catálogo, como um plano sem condições de
   * pagamento.
   */
  @Test
  void theInterfacePresentsTheOfferOfTheStoredCatalog() {
    Map<PlanCode, Plan> presented = new HashMap<>();
    Matcher offer = INTERFACE_OFFER.matcher(RepositoryFiles.read(INTERFACE_OFFER_FILE));
    while (offer.find()) {
      PlanCode code = PlanCode.valueOf(offer.group(1));
      boolean free = offer.group(3).equals("0") && offer.group(4).equals("null");
      Optional<PaidTerms> terms =
          free
              ? Optional.empty()
              : Optional.of(
                  new PaidTerms(
                      Money.brl(Long.parseLong(offer.group(3))), Integer.parseInt(offer.group(4))));
      presented.put(code, new Plan(code, Integer.parseInt(offer.group(2)), terms));
    }

    assertThat(presented).containsOnlyKeys(PlanCode.values());
    presented.forEach((code, plan) ->
        assertThat(catalog.find(code))
            .as("%s presented by %s", code, INTERFACE_OFFER_FILE)
            .contains(plan));
  }

  /**
   * O próprio banco recusa um catálogo que poderia cobrar a coisa errada, seja quem for que escreva
   * a migration: um plano pago sem alguma das três condições, um plano gratuito com preço, um valor
   * que não é positivo, um período de zero dias ou outra moeda. Toda tentativa roda como o
   * superusuário, que nenhum privilégio ou política para, e é desfeita.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "update public.plans set price_cents = null where code = 'PRO'",
        "update public.plans set currency = null where code = 'PRO'",
        "update public.plans set period_days = null where code = 'PRO'",
        "update public.plans set price_cents = 0 where code = 'PRO'",
        "update public.plans set price_cents = -4990 where code = 'PRO'",
        "update public.plans set period_days = 0 where code = 'PRO'",
        "update public.plans set currency = 'USD' where code = 'PRO'",
        "update public.plans set price_cents = 4990 where code = 'FREE'",
        "update public.plans set requires_payment = false where code = 'PRO'",
        "update public.plans set requires_payment = true where code = 'FREE'"
      })
  void theDatabaseRefusesAnIncoherentPrice(String statement) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement attempt = superuser.createStatement()) {
      superuser.setAutoCommit(false);
      Throwable failure = catchThrowable(() -> attempt.executeUpdate(statement));
      superuser.rollback();
      assertThat(sqlState(failure)).isEqualTo(CHECK_VIOLATION);
    }
  }

  /** A lista de códigos do banco e o enum do domínio são o mesmo conjunto, nos dois sentidos. */
  @Test
  void theCodesTheDatabaseAcceptsAreTheCodesTheDomainKnows() throws SQLException {
    String definition;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select pg_get_constraintdef(oid) from pg_constraint"
                    + " where conname = 'plans_code_valid'")) {
      assertThat(row.next()).isTrue();
      definition = row.getString(1);
    }
    Matcher literal = Pattern.compile("'([A-Z_]+)'").matcher(definition);
    Set<String> accepted = new java.util.HashSet<>();
    while (literal.find()) {
      accepted.add(literal.group(1));
    }
    assertThat(accepted)
        .isEqualTo(Arrays.stream(PlanCode.values()).map(Enum::name).collect(Collectors.toSet()));
  }

  /**
   * O catálogo só muda por migration: a role de runtime não pode acrescentar um plano, mudar um
   * limite ou um preço, retirar um plano ou esvaziar a tabela, então nenhuma organização aumenta o
   * próprio limite ou diminui o que paga pela aplicação.
   */
  @Test
  void theRuntimeRoleCannotChangeTheCatalog() {
    for (String statement :
        List.of(
            "insert into public.plans (code, active_project_limit, requires_payment)"
                + " values ('FREE', 500, false)",
            "update public.plans set active_project_limit = 500 where code = 'FREE'",
            "update public.plans set requires_payment = false where code = 'PRO'",
            "update public.plans set price_cents = 1 where code = 'PRO'",
            "update public.plans set period_days = 3650 where code = 'PRO'",
            "delete from public.plans where code = 'PRO'",
            "truncate public.plans")) {
      Throwable failure = catchThrowable(() -> runtime.sql(statement).update());
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(catalog.find(PlanCode.FREE)).contains(DOCUMENTED_CATALOG.get(PlanCode.FREE));
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }
}
