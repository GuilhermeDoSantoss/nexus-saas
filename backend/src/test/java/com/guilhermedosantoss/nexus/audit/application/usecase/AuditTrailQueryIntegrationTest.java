package com.guilhermedosantoss.nexus.audit.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A consulta da trilha de auditoria (AUD-03) no PostgreSQL, com a role de runtime: ordem
 * determinística com empates no mesmo instante, páginas sem lacunas, todo filtro dentro da
 * instrução, a organização B nunca visível, o nome atual de um autor ativo e nenhum para quem saiu,
 * mudanças de papel com os dois papéis, e a trilha ainda imutável e ainda sem mostrar o seu
 * correlation id.
 */
@IntegrationTest
class AuditTrailQueryIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  @Autowired private ListAuditEventsUseCase list;
  @Autowired private RecordAuditEventUseCase record;
  @Autowired private RecordAuditEventsUseCase recordAll;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private DataSource dataSource;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity departing;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Trilha A");
    b = scenario.organization("Trilha B");
    owner = person(a, "owner", MembershipRole.OWNER, "Ana Souza");
    admin = person(a, "admin", MembershipRole.ADMIN, null);
    departing = person(a, "departing", MembershipRole.MEMBER, "Bruno Lima");
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER, "Carla Dias");
  }

  /**
   * Sete eventos gravados em uma transação têm o mesmo instante; páginas de três os seguem do mais
   * novo para o mais antigo, com o empate decidido pelo identificador decrescente, sem lacuna e sem
   * repetição.
   */
  @Test
  void pagesAreCompleteAndDeterministicWhenEventsShareAnInstant() {
    List<String> written = new ArrayList<>();
    transactions.execute(
        context(a, owner),
        () -> {
          for (int index = 0; index < 7; index++) {
            String resource = UUID.randomUUID().toString();
            written.add(resource);
            record.execute(
                new AuditRecord(context(a, owner), AuditAction.PROJECT_CREATED, resource));
          }
          return null;
        });

    List<AuditEntry> listed = new ArrayList<>();
    Optional<AuditCursor> after = Optional.empty();
    do {
      KeysetSlice<AuditEntry> page = page(owner, AuditFilter.none(), new PageRequest<>(after, 3));
      listed.addAll(page.items());
      after = page.continueAfter(entry -> new AuditCursor(entry.occurredAt(), entry.id()));
    } while (after.isPresent());

    assertThat(listed)
        .extracting(AuditEntry::resourceId)
        .containsExactlyInAnyOrderElementsOf(written);
    assertThat(listed)
        .extracting(AuditEntry::occurredAt)
        .containsOnly(listed.getFirst().occurredAt());
    assertThat(listed)
        .extracting(AuditEntry::id)
        .isSortedAccordingTo((x, y) -> y.toString().compareTo(x.toString()));
  }

  /**
   * Cada filtro restringe dentro da instrução; os eventos de B nunca aparecem em A, com filtro ou
   * sem.
   */
  @Test
  void filtersNarrowAndAnotherOrganizationIsNeverVisible() throws SQLException {
    String project = UUID.randomUUID().toString();
    write(a, owner, AuditAction.PROJECT_CREATED, project);
    write(a, owner, AuditAction.PROJECT_UPDATED, project);
    write(a, admin, AuditAction.TASK_CREATED, UUID.randomUUID().toString());
    write(b, ownerOfB, AuditAction.PROJECT_CREATED, project);
    Instant middle = databaseNow();
    write(a, owner, AuditAction.PROJECT_ARCHIVED, project);

    assertThat(actions(AuditFilter.none()))
        .contains("project.created", "task.created", "project.archived");
    assertThat(actions(filter("project.updated", null, null, null, null)))
        .containsExactly("project.updated");
    assertThat(actions(filter(null, "task", null, null, null))).containsExactly("task.created");
    assertThat(actions(filter(null, "project", project, null, null)))
        .containsExactly("project.archived", "project.updated", "project.created");
    assertThat(actions(filter(null, null, null, middle, null))).containsExactly("project.archived");
    assertThat(actions(filter(null, null, null, null, middle)))
        .doesNotContain("project.archived")
        .contains("project.created");
    assertThat(page(owner, AuditFilter.none(), PageRequest.first(100)).items())
        .extracting(AuditEntry::actor)
        .doesNotContain(Optional.of(ownerOfB.identityId()));
  }

  /**
   * O que acontece com um pagamento é registrado e não é mostrado aqui a ninguém: um ADMIN lê esta
   * trilha e não pode ler pagamentos ({@code GOV-25}). Pedir pelo nome não encontra nada, e uma
   * página vem tão cheia como se os pagamentos não existissem.
   */
  @Test
  void whatHappenedToPaymentsIsRecordedAndNotShown() throws SQLException {
    String payment = UUID.randomUUID().toString();
    write(a, owner, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());
    List<AuditAction> financial =
        Arrays.stream(AuditAction.values()).filter(AuditAction::financial).toList();
    financial.forEach(action -> write(a, owner, action, payment));
    write(a, owner, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());

    assertThat(PaymentFixture.audited(a)).as("recorded").hasSize(financial.size()).hasSize(12);
    for (AuthenticatedIdentity reader : List.of(owner, admin)) {
      KeysetSlice<AuditEntry> page = page(reader, AuditFilter.none(), PageRequest.first(2));
      assertThat(page.items())
          .extracting(AuditEntry::action)
          .containsExactly("project.created", "project.created");
      for (AuditFilter asked :
          List.of(
              filter("payment.created", null, null, null, null),
              filter(null, "payment", null, null, null),
              filter(null, null, payment, null, null))) {
        assertThat(page(reader, asked, PageRequest.first(100)).items()).isEmpty();
      }
    }
  }

  /**
   * O período é {@code [from, to)}: um evento exatamente em {@code from} entra, e um exatamente em
   * {@code to} não, então períodos seguidos não repetem nem perdem um evento.
   */
  @Test
  void thePeriodIncludesItsStartAndExcludesItsEnd() {
    write(a, owner, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());
    AuditEntry event =
        page(owner, filter("project.created", null, null, null, null), PageRequest.first(1))
            .items()
            .getFirst();
    Instant at = event.occurredAt();

    assertThat(
            page(owner, filter(null, null, null, at, at.plusMillis(1)), PageRequest.first(100))
                .items())
        .extracting(AuditEntry::id)
        .contains(event.id());
    assertThat(
            page(owner, filter(null, null, null, at.minusMillis(1), at), PageRequest.first(100))
                .items())
        .extracting(AuditEntry::id)
        .doesNotContain(event.id());
  }

  /**
   * D5: o nome atual do autor quando ele é um membro ativo que tem nome; nada para um membro sem
   * nome ou que saiu, e o identificador dele fica. Uma mudança de papel leva os dois papéis.
   */
  @Test
  void authorsShowTheirCurrentNameOrNothingAndRoleChangesBothRoles() throws SQLException {
    write(a, owner, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());
    write(a, admin, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());
    write(a, departing, AuditAction.TASK_CREATED, UUID.randomUUID().toString());
    transactions.execute(
        context(a, owner),
        () -> {
          record.execute(
              AuditRecord.roleChange(
                  context(a, owner),
                  AuditAction.MEMBERSHIP_ROLE_CHANGED,
                  departing.identityId().toString(),
                  TenantRole.MEMBER,
                  TenantRole.VIEWER));
          return null;
        });
    TenantAccessScenario.revoke(a, departing.identityId());

    List<AuditEntry> entries = page(owner, AuditFilter.none(), PageRequest.first(100)).items();

    assertThat(name(entries, owner.identityId())).contains("Ana Souza");
    assertThat(name(entries, admin.identityId())).isEmpty();
    assertThat(name(entries, departing.identityId())).as("left: identifier, no name").isEmpty();
    AuditEntry roleChange =
        entries.stream()
            .filter(entry -> entry.action().equals("membership.role_changed"))
            .findFirst()
            .orElseThrow();
    assertThat(roleChange.previousRole()).contains(TenantRole.MEMBER);
    assertThat(roleChange.newRole()).contains(TenantRole.VIEWER);
  }

  /**
   * A role de runtime lê a trilha e continua sem poder mudar ou remover um evento, e sem ler o
   * correlation id: a permissão acrescentada para a consulta é uma lista de colunas, só de leitura.
   */
  @Test
  void theTrailStaysImmutableAndItsCorrelationIdHidden() {
    write(a, owner, AuditAction.PROJECT_CREATED, UUID.randomUUID().toString());
    JdbcClient runtime = JdbcClient.create(dataSource);

    for (String forbidden :
        List.of(
            "update public.audit_events set action = 'project.deleted'",
            "delete from public.audit_events",
            "select correlation_id from public.audit_events")) {
      Throwable failure =
          catchThrowable(() ->
              transactions.execute(
                  context(a, owner), () -> runtime.sql(forbidden).query().listOfRows()));
      assertThat(sqlState(failure)).as(forbidden).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  // ----------------------------------------------------------------------------------------- apoio

  private KeysetSlice<AuditEntry> page(
      AuthenticatedIdentity reader, AuditFilter filter, PageRequest<AuditCursor> page) {
    return list.execute(new ListAuditEventsQuery(resolver.resolve(reader, a), filter, page));
  }

  private List<String> actions(AuditFilter filter) {
    return page(owner, filter, PageRequest.first(100)).items().stream()
        .map(AuditEntry::action)
        .filter(action -> !action.startsWith("organization."))
        .toList();
  }

  private static AuditFilter filter(
      String action, String resourceType, String resourceId, Instant from, Instant to) {
    return new AuditFilter(
        Optional.ofNullable(action),
        Optional.ofNullable(resourceType),
        Optional.ofNullable(resourceId),
        Optional.ofNullable(from),
        Optional.ofNullable(to));
  }

  private static Optional<String> name(List<AuditEntry> entries, IdentityId actor) {
    return entries.stream()
        .filter(entry -> entry.actor().equals(Optional.of(actor)))
        .findFirst()
        .orElseThrow()
        .actorCurrentName();
  }

  // Um evento na própria transação, para que gravações seguidas tenham instantes crescentes.
  private void write(
      TenantId tenant, AuthenticatedIdentity actor, AuditAction action, String resource) {
    transactions.execute(
        context(tenant, actor),
        () -> {
          record.execute(new AuditRecord(context(tenant, actor), action, resource));
          return null;
        });
  }

  private static TenantContext context(TenantId tenant, AuthenticatedIdentity actor) {
    return new TenantContext(tenant, actor.identityId());
  }

  private AuthenticatedIdentity person(
      TenantId tenant, String label, MembershipRole role, String displayName) throws SQLException {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    if (displayName != null) {
      try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
          PreparedStatement statement =
              connection.prepareStatement(
                  "update public.identities set display_name = ? where id = ?")) {
        statement.setString(1, displayName);
        statement.setObject(2, identity.value());
        statement.executeUpdate();
      }
    }
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static Instant databaseNow() throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "select to_char(clock_timestamp() at time zone 'UTC',"
                    + " 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')");
        ResultSet rows = statement.executeQuery()) {
      rows.next();
      return Instant.parse(rows.getString(1));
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
