package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.insert;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.newTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.policyTenant;
import static com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.TenantIsolationProbe.visibleNotes;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The tenant transaction boundary as the running application wires it.
 *
 * <p>The other integration tests build the runner by hand over pools of their own. This class
 * checks the beans a module will actually receive: one runner, the same object acting as the guard,
 * bound to the runtime connection pool and to the application's single transaction manager.
 */
@IntegrationTest
class TenantTransactionWiringIntegrationTest {

  private final ApplicationContext applicationContext;
  private final TenantTransactionRunner runner;
  private final TenantTransactionGuard guard;
  private final JdbcClient applicationJdbcClient;

  @Autowired
  TenantTransactionWiringIntegrationTest(
      ApplicationContext applicationContext,
      TenantTransactionRunner runner,
      TenantTransactionGuard guard,
      JdbcClient applicationJdbcClient) {
    this.applicationContext = applicationContext;
    this.runner = runner;
    this.guard = guard;
    this.applicationJdbcClient = applicationJdbcClient;
  }

  @BeforeAll
  static void createProbe() throws SQLException {
    TenantIsolationProbe.createTable();
  }

  /** A second implementation of either port would be a second place able to bind a tenant. */
  @Test
  void theApplicationHasExactlyOneRunnerAndItIsAlsoTheGuard() {
    assertThat(applicationContext.getBeansOfType(TenantTransactionRunner.class)).hasSize(1);
    assertThat(applicationContext.getBeansOfType(TenantTransactionGuard.class)).hasSize(1);
    assertThat(guard).isSameAs(runner);
    assertThat(runner).isInstanceOf(JdbcTenantTransactionRunner.class);
  }

  /** With two transaction managers, "the active transaction" would stop being a single thing. */
  @Test
  void theApplicationHasASingleTransactionManager() {
    assertThat(applicationContext.getBeansOfType(PlatformTransactionManager.class)).hasSize(1);
  }

  /**
   * Statements issued through the {@code JdbcClient} bean that repositories inject run inside the
   * runner's transaction, as the runtime role, and are filtered by the bound tenant.
   */
  @Test
  void theApplicationJdbcClientRunsInsideTheTenantTransactionAsTheRuntimeRole() {
    TenantContext tenant = newTenant();
    TenantContext other = newTenant();
    runner.run(other, () -> insert(applicationJdbcClient, other.tenantId(), "row of another"));

    Map<String, Object> observed =
        runner.execute(
            tenant,
            () -> {
              guard.requireActive(tenant.tenantId());
              insert(applicationJdbcClient, tenant.tenantId(), "row of the tenant");
              return Map.of(
                  "tenant", policyTenant(applicationJdbcClient),
                  "role",
                      applicationJdbcClient.sql("select current_user").query(String.class).single(),
                  "notes", visibleNotes(applicationJdbcClient));
            });

    assertThat(observed)
        .containsEntry("tenant", tenant.tenantId().value())
        .containsEntry("role", PostgresTestDatabase.RUNTIME_ROLE)
        .containsEntry("notes", List.of("row of the tenant"));
    assertThat(policyTenant(applicationJdbcClient)).isNull();
    assertThat(visibleNotes(applicationJdbcClient)).isEmpty();
  }
}
