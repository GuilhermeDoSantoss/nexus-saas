package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.IntegrationTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The integration transaction ({@code API-07}) as the application wires it: bound to the linked
 * organization like a tenant transaction, and read-only in PostgreSQL itself, so the integration
 * API cannot write even if a future handler tried.
 */
@IntegrationTest
class IntegrationTransactionIntegrationTest {

  private final IntegrationTransactionRunner integration;
  private final TenantTransactionRunner tenants;
  private final JdbcClient jdbc;

  @Autowired
  IntegrationTransactionIntegrationTest(
      IntegrationTransactionRunner integration, TenantTransactionRunner tenants, JdbcClient jdbc) {
    this.integration = integration;
    this.tenants = tenants;
    this.jdbc = jdbc;
  }

  @BeforeAll
  static void createProbe() throws Exception {
    TenantIsolationProbe.createTable();
  }

  @Test
  void theIntegrationRunnerIsTheSameObjectThatBindsTenants() {
    assertThat(integration).isSameAs(tenants);
  }

  @Test
  void readsOnlyTheRowsOfTheLinkedOrganization() {
    TenantContext a = TenantIsolationProbe.newTenant();
    TenantContext b = TenantIsolationProbe.newTenant();
    tenants.run(a, () -> TenantIsolationProbe.insert(jdbc, a.tenantId(), "row of A"));
    tenants.run(b, () -> TenantIsolationProbe.insert(jdbc, b.tenantId(), "row of B"));

    assertThat(integration.read(access(a), () -> TenantIsolationProbe.visibleNotes(jdbc)))
        .containsExactly("row of A");
    assertThat(integration.read(access(a), () -> TenantIsolationProbe.policyTenant(jdbc)))
        .isEqualTo(a.tenantId().value());
  }

  /** The database refuses the write; the rule does not depend on the absence of a route. */
  @Test
  void aWriteInsideAnIntegrationTransactionIsRefusedByTheDatabase() {
    TenantContext a = TenantIsolationProbe.newTenant();

    assertThatThrownBy(() ->
            integration.read(
                access(a),
                () -> {
                  TenantIsolationProbe.insert(jdbc, a.tenantId(), "written by a machine");
                  return null;
                }))
        .rootCause()
        .hasMessageContaining("read-only transaction");
    assertThat(tenants.read(a, () -> TenantIsolationProbe.visibleNotes(jdbc))).isEmpty();
  }

  @Test
  void withoutAnAccessNothingRuns() {
    AtomicBoolean ran = new AtomicBoolean();

    assertThatThrownBy(() -> integration.read(null, () -> ran.getAndSet(true)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(ran).isFalse();
  }

  @Test
  void aNestedReadOfAnotherOrganizationIsRefused() {
    TenantContext a = TenantIsolationProbe.newTenant();
    TenantContext b = TenantIsolationProbe.newTenant();

    assertThatThrownBy(
            () -> integration.read(access(a), () -> integration.read(access(b), () -> "never")))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  private static IntegrationAccess access(TenantContext tenant) {
    return new IntegrationAccess(
        tenant.tenantId(), new ServicePrincipal("https://id.example.test/realms/nexus", "client"));
  }
}
