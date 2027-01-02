package com.guilhermedosantoss.nexus.audit.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A trilha de auditoria no banco real ({@code AUD-01}): um evento existe exatamente quando a
 * mudança que descreve foi confirmada, pertence a uma organização e nunca pode ser mudado ou
 * apagado, nem pela dona da tabela. As linhas gravadas são lidas como o superusuário do contêiner,
 * fora do Row-Level Security.
 */
@IntegrationTest
class AuditTrailIntegrationTest {

  // Identificadores de recurso com a forma que o catálogo exige (AUD-04): UUIDs gerados.
  private static final String R1 = "00000000-0000-4000-8000-000000000001";
  private static final String R2 = "00000000-0000-4000-8000-000000000002";
  private static final String R3 = "00000000-0000-4000-8000-000000000003";
  private static final String R4 = "00000000-0000-4000-8000-000000000004";

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String CHECK_VIOLATION = "23514";

  @Autowired private RecordAuditEventUseCase record;
  @Autowired private RecordAuditEventsUseCase recordAll;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;

  private TenantContext organizationA;
  private TenantContext organizationB;

  @BeforeEach
  void twoOrganizations() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = context(scenario.organization("Audit A"));
    organizationB = context(scenario.organization("Audit B"));
  }

  @AfterEach
  void clearLoggingContext() {
    MDC.remove(JdbcAuditTrail.CORRELATION_ID_LOGGING_KEY);
  }

  @Test
  void anEventRecordedInTheOrganizationsTransactionIsStoredWithTheDatabaseTime()
      throws SQLException {
    MDC.put(JdbcAuditTrail.CORRELATION_ID_LOGGING_KEY, "test-correlation-id");

    transactions.run(
        organizationA,
        () ->
            record.execute(
                new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R1)));

    assertThat(events(organizationA.tenantId()))
        .containsExactly(
            organizationA.identityId().value()
                + " organization.provisioned organization "
                + R1
                + " test-correlation-id stamped");
    assertThat(events(organizationB.tenantId())).isEmpty();
  }

  /**
   * O motivo de registrar dentro da transação de negócio: um rollback não deixa evento de sucesso.
   */
  @Test
  void aRolledBackChangeLeavesNoEvent() throws SQLException {
    Throwable failure =
        catchThrowable(() ->
            transactions.run(
                organizationA,
                () -> {
                  record.execute(
                      new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R2));
                  throw new IllegalStateException("the business change failed afterwards");
                }));

    assertThat(failure).isInstanceOf(IllegalStateException.class);
    assertThat(events(organizationA.tenantId())).isEmpty();
  }

  /** A trilha nunca abre uma transação própria, então um evento não pode ser confirmado sozinho. */
  @Test
  void recordingOutsideTheOrganizationsTransactionIsRefused() throws SQLException {
    assertThatThrownBy(() ->
            record.execute(
                new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R1)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() ->
            transactions.run(
                organizationB,
                () ->
                    record.execute(
                        new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R1))))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(events(organizationA.tenantId())).isEmpty();
  }

  @Test
  void theRuntimeRoleOnlyAppendsToItsOwnOrganization() throws SQLException {
    UUID a = organizationA.tenantId().value();
    UUID b = organizationB.tenantId().value();
    String actor = UUID.randomUUID().toString();
    for (String statement :
        List.of(
            "insert into public.audit_events"
                + " (tenant_id, id, actor_identity_id, action, resource_type, resource_id)"
                + " values ('"
                + b
                + "', gen_random_uuid(), '"
                + actor
                + "', 'organization.provisioned', 'organization', 'x')",
            "insert into public.audit_events"
                + " (tenant_id, id, actor_identity_id, action, resource_type, resource_id,"
                + " occurred_at) values ('"
                + a
                + "', gen_random_uuid(), '"
                + actor
                + "', 'organization.provisioned', 'organization', 'x', now() - interval '1 day')",
            "insert into public.audit_events"
                + " (tenant_id, id, actor_kind, action, resource_type, resource_id)"
                + " values ('"
                + a
                + "', gen_random_uuid(), 'SYSTEM', 'payment.confirmed', 'payment', 'x')",
            "select * from public.audit_events",
            "update public.audit_events set action = 'organization.deleted'",
            "delete from public.audit_events",
            "truncate public.audit_events")) {
      Throwable failure =
          catchThrowable(
              () -> transactions.run(organizationA, () -> runtime.sql(statement).update()));
      assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
    assertThat(events(organizationA.tenantId())).isEmpty();
    assertThat(events(organizationB.tenantId())).isEmpty();
  }

  /**
   * Ninguém o fez: o evento não tem identidade, e o tipo do autor dele é gravado pelo banco, porque
   * a role de runtime não pode gravá-lo (PAY-04).
   */
  @Test
  void anEventOfThePlatformHasNoIdentityAndIsMarkedByTheDatabase() throws SQLException {
    transactions.run(
        organizationA,
        () -> {
          record.execute(AuditRecord.bySystem(organizationA, AuditAction.PAYMENT_CONFIRMED, R1));
          record.execute(new AuditRecord(organizationA, AuditAction.PAYMENT_CREATED, R1));
        });

    assertThat(
            query(
                "select action || ' ' || actor_kind || ' ' || coalesce(actor_identity_id::text, '-')"
                    + " from public.audit_events where tenant_id = ? order by action",
                organizationA.tenantId()))
        .containsExactly(
            "payment.confirmed SYSTEM -",
            "payment.created IDENTITY " + organizationA.identityId().value());
  }

  /**
   * Para quem pode gravar o tipo, como o procedimento do operador faz ({@code ORG-04}): a
   * plataforma nunca é uma identidade, e um operador sem uma é recusado, e não registrado como a
   * plataforma.
   */
  @Test
  void theKindOfTheAuthorAndTheIdentityAlwaysAgree() throws SQLException {
    for (String author : List.of("'SYSTEM', gen_random_uuid()", "'PLATFORM_OPERATOR', null")) {
      try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
          PreparedStatement insert =
              superuser.prepareStatement(
                  "insert into public.audit_events (tenant_id, id, actor_kind, actor_identity_id,"
                      + " action, resource_type, resource_id) values (?, gen_random_uuid(), "
                      + author
                      + ", 'organization.suspended', 'organization', '"
                      + R1
                      + "')")) {
        insert.setObject(1, organizationA.tenantId().value());
        Throwable failure = catchThrowable(insert::executeUpdate);
        assertThat(sqlState(failure)).as(author).isEqualTo(CHECK_VIOLATION);
        assertThat(failure).hasMessageContaining("audit_events_only_the_system_has_no_identity");
      }
    }
    assertThat(events(organizationA.tenantId())).isEmpty();
  }

  /** Defesa em profundidade: a dona tem todos os privilégios, e o trigger ainda recusa. */
  @Test
  void eventsCannotBeChangedOrRemovedEvenByTheTableOwner() throws SQLException {
    transactions.run(
        organizationA,
        () ->
            record.execute(
                new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R3)));

    for (String statement :
        List.of(
            "update public.audit_events set action = 'organization.deleted'",
            "delete from public.audit_events",
            "truncate public.audit_events")) {
      try (Connection owner = PostgresTestDatabase.shared().connectAsMigrationRole();
          Statement sql = owner.createStatement()) {
        sql.execute("alter table public.audit_events no force row level security");
        Throwable failure = catchThrowable(() -> sql.execute(statement));
        sql.execute("alter table public.audit_events force row level security");
        assertThat(sqlState(failure)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
        assertThat(failure).hasMessageContaining("append-only");
      }
    }
    assertThat(events(organizationA.tenantId())).hasSize(1);
  }

  /** O banco é a última barreira do vocabulário, seja o que for que a aplicação envie. */
  @Test
  void freeTextIsRefusedByTheDatabaseToo() {
    Throwable failure =
        catchThrowable(() ->
            transactions.run(
                organizationA,
                () ->
                    runtime
                        .sql(
                            "insert into public.audit_events (tenant_id, id,"
                                + " actor_identity_id, action, resource_type, resource_id)"
                                + " values (:tenant, :id, :actor, 'login by alice@example.com',"
                                + " 'organization', 'x')")
                        .param("tenant", organizationA.tenantId().value())
                        .param("id", UUID.randomUUID())
                        .param("actor", UUID.randomUUID())
                        .update()));

    assertThat(sqlState(failure)).isEqualTo(CHECK_VIOLATION);
  }

  /**
   * Um valor do contexto de log com outra forma não é gravado: a coluna só recebe identificadores
   * de verdade.
   */
  @Test
  void aMalformedCorrelationIdIsNotStored() throws SQLException {
    MDC.put(JdbcAuditTrail.CORRELATION_ID_LOGGING_KEY, "not a valid id; drop table");

    transactions.run(
        organizationA,
        () ->
            record.execute(
                new AuditRecord(organizationA, AuditAction.ORGANIZATION_PROVISIONED, R4)));

    assertThat(events(organizationA.tenantId()))
        .containsExactly(
            organizationA.identityId().value()
                + " organization.provisioned organization "
                + R4
                + " - stamped");
  }

  /**
   * Um lote ({@code GOV-33}) é uma linha por recurso, cada uma com o autor, a ação, o identificador
   * de correlação e a hora da transação, gravadas por um comando só.
   */
  @Test
  void aBatchIsOneStampedEventPerResource() throws SQLException {
    MDC.put(JdbcAuditTrail.CORRELATION_ID_LOGGING_KEY, "batch-correlation-id");

    transactions.run(
        organizationA,
        () ->
            recordAll.execute(
                new AuditRecords(
                    organizationA,
                    AuditAction.INVITATION_REVOKED_ON_AUTHORITY_LOSS,
                    List.of(R1, R2, R3))));

    assertThat(events(organizationA.tenantId()))
        .containsExactlyInAnyOrder(
            organizationA.identityId().value()
                + " invitation.revoked_on_authority_loss invitation "
                + R1
                + " batch-correlation-id stamped",
            organizationA.identityId().value()
                + " invitation.revoked_on_authority_loss invitation "
                + R2
                + " batch-correlation-id stamped",
            organizationA.identityId().value()
                + " invitation.revoked_on_authority_loss invitation "
                + R3
                + " batch-correlation-id stamped");
    assertThat(events(organizationB.tenantId())).isEmpty();
  }

  /** Um lote fora da transação da organização é recusado antes de qualquer coisa ser gravada. */
  @Test
  void aBatchOutsideTheOrganizationsTransactionIsRefused() throws SQLException {
    AuditRecords batch =
        new AuditRecords(organizationA, AuditAction.INVITATION_REVOKED, List.of(R1));

    assertThatThrownBy(() -> recordAll.execute(batch))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.run(organizationB, () -> recordAll.execute(batch)))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(events(organizationA.tenantId())).isEmpty();
  }

  private static TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private static List<String> events(TenantId tenant) throws SQLException {
    return query(
        "select actor_identity_id || ' ' || action || ' ' || resource_type || ' '"
            + " || resource_id || ' ' || coalesce(correlation_id, '-') || ' '"
            + " || case when occurred_at is not null then 'stamped' else 'unstamped' end"
            + " from public.audit_events where tenant_id = ? order by occurred_at, id",
        tenant);
  }

  private static List<String> query(String sql, TenantId tenant) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, tenant.value());
      try (ResultSet rows = statement.executeQuery()) {
        List<String> values = new ArrayList<>();
        while (rows.next()) {
          values.add(rows.getString(1));
        }
        return values;
      }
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
