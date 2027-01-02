package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O teto de duração dos comandos no pool de runtime (R-17), como a aplicação em execução o
 * configura.
 *
 * <ul>
 *   <li>Toda conexão de runtime começa com o teto, dentro e fora de transações de tenant e nas
 *       transações só de leitura da API de integração; a role de migrations e o administrador do
 *       banco, que executa os roteiros operacionais, não o recebem.
 *   <li>Um comando que passa dele é cancelado, a transação é desfeita inteira, e a falha é uma
 *       falha passageira de acesso a dados, que a borda HTTP responde com 503.
 *   <li>Uma espera por lock num adaptador que a limita com {@code lock_timeout} continua falhando
 *       como espera por lock (55P03), e não como comando cancelado.
 *   <li>A conexão que levou o comando cancelado volta ao pool limpa: a transação seguinte nela tem
 *       o mesmo teto e nenhuma organização.
 *   <li>Comandos descontrolados em todas as conexões do pool ao mesmo tempo são todos cancelados, e
 *       o pool atende a requisição seguinte sem esperar.
 * </ul>
 *
 * <p>Os comandos lentos dormem só um pouco além do valor configurado, então a prova usa a
 * configuração de produção, e não uma cópia encurtada dela.
 */
@IntegrationTest
class StatementTimeoutIntegrationTest {

  private static final String CEILING = "8s";
  private static final double PAST_THE_CEILING_SECONDS = 8.5;

  private final TenantTransactionRunner runner;
  private final IntegrationTransactionRunner integration;
  private final JdbcClient jdbc;
  private final DataSource dataSource;

  @Autowired
  StatementTimeoutIntegrationTest(
      TenantTransactionRunner runner,
      IntegrationTransactionRunner integration,
      JdbcClient jdbc,
      DataSource dataSource) {
    this.runner = runner;
    this.integration = integration;
    this.jdbc = jdbc;
    this.dataSource = dataSource;
  }

  @BeforeAll
  static void createProbe() throws Exception {
    TenantIsolationProbe.createTable();
  }

  @Test
  void everyRuntimeConnectionStartsWithTheCeilingAndTheMigrationRoleDoesNot() throws Exception {
    TenantContext tenant = TenantIsolationProbe.newTenant();

    assertThat(runner.read(tenant, this::statementTimeout)).isEqualTo(CEILING);
    assertThat(statementTimeout()).as("outside a tenant transaction").isEqualTo(CEILING);
    // A conexão do próprio job de migração, fora do pool de runtime (GOV-36).
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement();
        ResultSet result = statement.executeQuery("show statement_timeout")) {
      result.next();
      assertThat(result.getString(1)).as("migration role").isEqualTo("0");
    }
    // Os roteiros operacionais (vínculos de service principals, suspensão de organizações) rodam
    // como o administrador do banco, fora do pool de runtime: teto nenhum corta um procedimento
    // administrativo.
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = administrator.createStatement();
        ResultSet result = statement.executeQuery("show statement_timeout")) {
      result.next();
      assertThat(result.getString(1)).as("database administrator").isEqualTo("0");
    }
  }

  /**
   * As transações só de leitura da API de integração (API-07) rodam no mesmo pool e sob o mesmo
   * teto.
   */
  @Test
  void aRunawayStatementOfAnIntegrationReadIsCancelledToo() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    IntegrationAccess access =
        new IntegrationAccess(
            tenant.tenantId(),
            new ServicePrincipal("https://id.example.test/realms/nexus", "client"));

    assertThat(integration.read(access, this::statementTimeout)).isEqualTo(CEILING);
    assertThatThrownBy(() -> integration.read(access, () -> sleep(PAST_THE_CEILING_SECONDS)))
        .isInstanceOf(TransientDataAccessException.class)
        .rootCause()
        .hasMessageContaining("canceling statement due to statement timeout");
  }

  @Test
  void aStatementPastTheCeilingIsCancelledAndItsTransactionRollsBackWhole() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    long started = System.nanoTime();

    assertThatThrownBy(() ->
            runner.execute(
                tenant,
                () -> {
                  TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "written before");
                  return sleep(PAST_THE_CEILING_SECONDS);
                }))
        .isInstanceOf(TransientDataAccessException.class)
        .rootCause()
        .hasMessageContaining("canceling statement due to statement timeout");

    // O cancelamento em si é provado pela mensagem acima; a duração prova que o comando rodou até o
    // teto. O limite superior é folgado para um executor lento do CI não conseguir reprová-lo.
    Duration took = Duration.ofNanos(System.nanoTime() - started);
    assertThat(took).isBetween(Duration.ofSeconds(8), Duration.ofSeconds(12));
    assertThat(runner.read(tenant, () -> TenantIsolationProbe.visibleNotes(jdbc)))
        .as("the insert before the cancelled statement rolled back with it")
        .isEmpty();
  }

  @Test
  void aBoundedLockWaitStillFailsAsALockWaitBelowTheCeiling() throws Exception {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    runner.run(tenant, () -> TenantIsolationProbe.insert(jdbc, tenant.tenantId(), "contended"));

    try (Connection holder = dataSource.getConnection()) {
      holder.setAutoCommit(false);
      try (PreparedStatement bind =
          holder.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, tenant.tenantId().toString());
        bind.execute();
      }
      try (Statement lock = holder.createStatement()) {
        lock.execute("select 1 from tenant_isolation_probe for update");
      }

      assertThatThrownBy(() ->
              runner.execute(
                  tenant,
                  () -> {
                    jdbc.sql("set local lock_timeout = '1s'").update();
                    return jdbc.sql("select 1 from tenant_isolation_probe for update")
                        .query(Integer.class)
                        .list();
                  }))
          .rootCause()
          .hasMessageContaining("lock timeout");
      holder.rollback();
    }
  }

  @Test
  void theConnectionOfACancelledStatementReturnsToThePoolClean() {
    TenantContext tenant = TenantIsolationProbe.newTenant();
    TenantContext next = TenantIsolationProbe.newTenant();
    assertThatThrownBy(() -> runner.execute(tenant, () -> sleep(PAST_THE_CEILING_SECONDS)))
        .isInstanceOf(TransientDataAccessException.class);

    // O pool de teste é pequeno (4); mais quatro transações com certeza reaproveitam aquela
    // conexão.
    for (int i = 0; i < 4; i++) {
      Map<String, Object> state =
          runner.read(
              next,
              () ->
                  Map.of(
                      "timeout", statementTimeout(),
                      "tenant", TenantIsolationProbe.policyTenant(jdbc)));
      assertThat(state).containsEntry("timeout", CEILING);
      assertThat(state).containsEntry("tenant", next.tenantId().value());
    }
    assertThat(statementTimeout()).isEqualTo(CEILING);
    assertThat(
            jdbc.sql("select current_setting('app.tenant_id', true)").query(String.class).single())
        .as("no tenant left on a pooled connection")
        .isNullOrEmpty();
  }

  /**
   * Um pool saturado se libera sozinho: tantos comandos descontrolados quantas são as conexões do
   * pool são todos cancelados no teto, e a aplicação atende a transação seguinte logo depois. Sem o
   * teto, toda requisição posterior esperaria por uma conexão livre até o próprio limite de tempo.
   */
  @Test
  void runawayStatementsOnEveryPooledConnectionAreAllCancelledAndThePoolRecovers()
      throws Exception {
    int poolSize = 4;
    TenantContext tenant = TenantIsolationProbe.newTenant();
    ExecutorService threads = Executors.newFixedThreadPool(poolSize);
    try {
      List<Future<Throwable>> runaways = new ArrayList<>();
      for (int i = 0; i < poolSize; i++) {
        runaways.add(
            threads.submit(() -> {
              try {
                runner.read(tenant, () -> sleep(PAST_THE_CEILING_SECONDS));
                return null;
              } catch (RuntimeException failure) {
                return failure;
              }
            }));
      }
      for (Future<Throwable> runaway : runaways) {
        assertThat(runaway.get(20, TimeUnit.SECONDS))
            .isInstanceOf(TransientDataAccessException.class);
      }
    } finally {
      threads.shutdownNow();
    }

    long started = System.nanoTime();
    assertThat(runner.read(tenant, this::statementTimeout)).isEqualTo(CEILING);
    assertThat(Duration.ofNanos(System.nanoTime() - started))
        .as("served without waiting for a connection")
        .isLessThan(Duration.ofSeconds(1));
  }

  private String statementTimeout() {
    return jdbc.sql("show statement_timeout").query(String.class).single();
  }

  private Object sleep(double seconds) {
    return jdbc.sql("select pg_sleep(?)").param(seconds).query(Object.class).single();
  }
}
