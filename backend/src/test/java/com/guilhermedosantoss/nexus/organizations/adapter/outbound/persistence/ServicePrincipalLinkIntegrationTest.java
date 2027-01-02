package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ServicePrincipalLinkRunbook;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Os vínculos de service principal ({@code IAM-05}, ADR-016) num PostgreSQL real: o próprio SQL do
 * runbook os grava, a consulta restrita os lê pelo caso de uso publicado, e a role de runtime não
 * pode tocar a tabela.
 *
 * <p>O que se prova: um vínculo só responde pela organização, pelo emissor e pelo subject dele; a
 * revogação e um novo vínculo valem na consulta seguinte; um principal tem no máximo um vínculo
 * ativo, e quem decide é o índice; uma organização suspensa é relatada como tal; as constraints
 * recusam linhas malformadas; a role de runtime não tem privilégio nenhum na tabela, nem dentro da
 * própria transação da organização.
 */
@IntegrationTest
class ServicePrincipalLinkIntegrationTest {

  private static final String ISSUER = TestIdentityProvider.ISSUER;
  private static final String UNIQUE_VIOLATION = "23505";
  private static final String CHECK_VIOLATION = "23514";
  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  @Autowired private FindServicePrincipalLinkUseCase findLink;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;

  private TenantId a;
  private TenantId b;
  private String subject;

  @BeforeEach
  void twoOrganizationsAndOneClient() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Integra A");
    b = scenario.organization("Integra B");
    subject = "service-account-" + UUID.randomUUID();
  }

  @Test
  void aLinkAnswersOnlyForItsOrganizationIssuerAndSubject() throws SQLException {
    assertThat(ServicePrincipalLinkRunbook.run("link", variables(a))).isEqualTo(1);

    assertThat(find(ISSUER, subject, a)).contains(new ServicePrincipalLink(a, false));
    assertThat(find(ISSUER, subject, b)).isEmpty();
    assertThat(find(ISSUER, subject + "x", a)).isEmpty();
    assertThat(find(ISSUER + "/other", subject, a)).isEmpty();
    assertThat(find(ISSUER, subject.toUpperCase(), a)).isEmpty();
  }

  @Test
  void revocationAndRelinkingTakeEffectOnTheNextLookup() throws SQLException {
    ServicePrincipalLinkRunbook.run("link", variables(a));

    assertThat(ServicePrincipalLinkRunbook.run("revoke", variables(a))).isEqualTo(1);
    assertThat(find(ISSUER, subject, a)).isEmpty();
    assertThat(ServicePrincipalLinkRunbook.run("revoke", variables(a)))
        .as("revoking twice changes nothing")
        .isZero();

    assertThat(ServicePrincipalLinkRunbook.run("relink", variables(a))).isEqualTo(1);
    assertThat(find(ISSUER, subject, a)).contains(new ServicePrincipalLink(a, false));
  }

  /** ADR-016: uma organização por principal; quem decide é o índice, e não uma leitura anterior. */
  @Test
  void aPrincipalHasAtMostOneActiveLink() throws SQLException {
    ServicePrincipalLinkRunbook.run("link", variables(a));

    Throwable second = catchThrowable(() -> ServicePrincipalLinkRunbook.run("link", variables(b)));
    assertThat(sqlState(second)).isEqualTo(UNIQUE_VIOLATION);
    assertThat(second).hasMessageContaining("service_principal_links_one_active");

    ServicePrincipalLinkRunbook.run("revoke", variables(a));
    ServicePrincipalLinkRunbook.run("link", variables(b));

    assertThat(find(ISSUER, subject, a)).isEmpty();
    assertThat(find(ISSUER, subject, b)).contains(new ServicePrincipalLink(b, false));
    List<String> history = ServicePrincipalLinkRunbook.query("list", variables(a));
    assertThat(history).hasSize(2);
    assertThat(history).filteredOn(row -> row.contains(" ACTIVE ")).hasSize(1);
  }

  /**
   * Dois operadores vinculam o mesmo cliente a A e a B no mesmo instante, cada um numa transação da
   * própria conexão: o índice deixa exatamente um confirmar; o outro falha com uma violação de
   * unicidade quando o primeiro confirma. Nada lê antes, nesse meio-tempo.
   */
  @Test
  void twoConcurrentLinksOfOnePrincipalEndInExactlyOne() throws Exception {
    String insert =
        "insert into public.service_principal_links (tenant_id, issuer, subject) values (?, ?, ?)";
    java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(2);
    java.util.concurrent.ExecutorService pool =
        java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      List<java.util.concurrent.Future<Throwable>> outcomes = new java.util.ArrayList<>();
      for (TenantId tenant : List.of(a, b)) {
        outcomes.add(
            pool.submit(() ->
                catchThrowable(() -> {
                  try (var connection =
                          com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase.shared()
                              .connectAsSuperuser();
                      var statement = connection.prepareStatement(insert)) {
                    connection.setAutoCommit(false);
                    statement.setObject(1, tenant.value());
                    statement.setString(2, ISSUER);
                    statement.setString(3, subject);
                    start.await(20, java.util.concurrent.TimeUnit.SECONDS);
                    statement.executeUpdate();
                    connection.commit();
                  }
                })));
      }
      List<Throwable> failures = new java.util.ArrayList<>();
      for (java.util.concurrent.Future<Throwable> outcome : outcomes) {
        failures.add(outcome.get(30, java.util.concurrent.TimeUnit.SECONDS));
      }

      assertThat(failures).filteredOn(failure -> failure == null).hasSize(1);
      assertThat(failures)
          .filteredOn(failure -> failure != null)
          .singleElement()
          .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(UNIQUE_VIOLATION));
    } finally {
      pool.shutdownNow();
    }
    assertThat(
            ServicePrincipalLinkRunbook.query("list", variables(a)).stream()
                .filter(row -> row.contains(" ACTIVE "))
                .count())
        .isEqualTo(1);
  }

  @Test
  void aSuspendedOrganizationIsReportedAsSuspended() throws SQLException {
    ServicePrincipalLinkRunbook.run("link", variables(a));
    TenantAccessScenario.suspend(a);

    assertThat(find(ISSUER, subject, a)).contains(new ServicePrincipalLink(a, true));
  }

  @Test
  void theConstraintsRefuseMalformedLinks() {
    for (String bad :
        List.of(
            "insert into public.service_principal_links (tenant_id, issuer, subject, status)"
                + " values (?, ?, ?, 'REVOKED')",
            "insert into public.service_principal_links (tenant_id, issuer, subject, revoked_at)"
                + " values (?, ?, ?, now())",
            "insert into public.service_principal_links (tenant_id, issuer, subject, status)"
                + " values (?, ?, ?, 'PAUSED')")) {
      assertThat(sqlState(catchThrowable(() -> superuser(bad, a.value(), ISSUER, subject))))
          .as(bad)
          .isEqualTo(CHECK_VIOLATION);
    }
    String insert =
        "insert into public.service_principal_links (tenant_id, issuer, subject) values (?, ?, ?)";
    assertThat(sqlState(catchThrowable(() -> superuser(insert, a.value(), ISSUER, "with space"))))
        .isEqualTo(CHECK_VIOLATION);
    assertThat(sqlState(catchThrowable(() -> superuser(insert, a.value(), "", subject))))
        .isEqualTo(CHECK_VIOLATION);
  }

  /** A role de runtime só chega aos vínculos pela consulta, mesmo no contexto da organização. */
  @Test
  void theRuntimeRoleHasNoPrivilegeOnTheTable() throws SQLException {
    ServicePrincipalLinkRunbook.run("link", variables(a));
    TenantContext context = new TenantContext(a, new IdentityId(UUID.randomUUID()));

    for (String statement :
        List.of(
            "select count(*) from public.service_principal_links",
            "insert into public.service_principal_links (tenant_id, issuer, subject) values ('"
                + a
                + "', 'https://x', 'y')",
            "update public.service_principal_links set status = 'REVOKED'",
            "delete from public.service_principal_links")) {
      Throwable failure =
          catchThrowable(() -> transactions.run(context, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(find(ISSUER, subject, a)).isPresent();
  }

  private Optional<ServicePrincipalLink> find(
      String issuer, String subjectOfToken, TenantId tenant) {
    return findLink.execute(
        new ServicePrincipalLinkQuery(new ServicePrincipal(issuer, subjectOfToken), tenant));
  }

  private Map<String, Object> variables(TenantId tenant) {
    return Map.of("tenant_id", tenant.value(), "issuer", ISSUER, "subject", subject);
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (var connection =
            com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase.shared()
                .connectAsSuperuser();
        var statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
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
