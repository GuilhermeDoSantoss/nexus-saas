package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The database side of audit security (AUD-04): as the runtime role, inside its own organization,
 * an identifier that could carry personal or secret data is refused by {@code
 * audit_events_resource_id_identifier} even when the application's catalog is bypassed; and every
 * event stored in the test database, written by whichever flows ran before, uses a catalog action,
 * its resource type and its identifier shape.
 */
@IntegrationTest
class AuditTrailSecurityIntegrationTest {

  private static final String CHECK_VIOLATION = "23514";
  private static final String CONSTRAINT = "audit_events_resource_id_identifier";

  @Autowired private TenantTransactionRunner transactions;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private DataSource dataSource;

  /**
   * Each value is a well-formed action and type with an identifier the old character-only
   * constraint accepted or that carries data: the new constraint refuses all of them by name.
   */
  @Test
  void theDatabaseRefusesIdentifiersThatCouldCarrySensitiveData() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantContext context =
        new TenantContext(
            scenario.organization("Trilha segura"), new IdentityId(UUID.randomUUID()));
    JdbcClient runtime = JdbcClient.create(dataSource);

    for (String identifier :
        List.of(
            "kq3J9vX2mN8pL5rT7wY1zB4cF6hD0gS2aE9uI3oQ8xV",
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhbmEifQ.c2ln",
            "4111111111111111",
            "123.456.789-09",
            "Ana_Souza",
            "3F2B8C1E-4D5A-4B6C-9E7F-0A1B2C3D4E5F",
            "3f2b8c1e-4d5a-4b6c-9e7f-0a1b2c3d4e5f:Ana")) {
      Throwable failure =
          catchThrowable(() ->
              transactions.run(
                  context,
                  () ->
                      runtime
                          .sql(
                              "insert into public.audit_events (tenant_id, id, actor_identity_id,"
                                  + " action, resource_type, resource_id)"
                                  + " values (:tenant, :id, :actor, 'project.created', 'project',"
                                  + " :resource)")
                          .param("tenant", context.tenantId().value())
                          .param("id", UUID.randomUUID())
                          .param("actor", context.identityId().value())
                          .param("resource", identifier)
                          .update()));
      assertThat(sqlState(failure)).as(identifier).isEqualTo(CHECK_VIOLATION);
      assertThat(failure).as(identifier).hasStackTraceContaining(CONSTRAINT);
    }
  }

  /**
   * Whatever the earlier tests recorded through the real use cases, every stored event is one of
   * the catalog's actions, with that action's resource type and identifier shape, and holds no
   * {@code @} anywhere: no e-mail reached the trail.
   */
  @Test
  void everyStoredEventFollowsTheCatalog() throws SQLException {
    List<String> deviations = new ArrayList<>();
    int checked = 0;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "select action, resource_type, resource_id, coalesce(correlation_id, '')"
                    + " from public.audit_events")) {
      while (rows.next()) {
        checked++;
        String action = rows.getString(1);
        String type = rows.getString(2);
        String resource = rows.getString(3);
        String row = action + " " + type + " " + resource + " " + rows.getString(4);
        boolean conforms =
            AuditAction.ofCode(action)
                .filter(entry -> entry.resourceType().equals(type))
                .filter(entry -> entry.identifierFormat().accepts(resource))
                .isPresent();
        if (!conforms || row.contains("@")) {
          deviations.add(row);
        }
      }
    }
    assertThat(deviations).as("events outside the catalog, of %d checked", checked).isEmpty();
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
