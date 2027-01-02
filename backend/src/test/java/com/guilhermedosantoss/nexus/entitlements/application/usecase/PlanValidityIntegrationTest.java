package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.ArchiveProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.application.usecase.UpdateProjectUseCase;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O plano em vigor ao longo do tempo ({@code ENT-04}, ADR-012, decisão D1), pela criação, mudança e
 * arquivamento reais de projetos, no PostgreSQL. Todo instante vem do relógio do banco, aquele com
 * que a reserva decide, então o teste nunca depende de o relógio da JVM concordar com ele.
 *
 * <ul>
 *   <li>Um período PRO que ainda não começou deixa o FREE.
 *   <li>Depois do fim de um período PRO, uma organização acima do FREE mantém todos os projetos,
 *       ainda pode mudá-los e arquivá-los, e só volta a criar quando o arquivamento a traz para
 *       baixo do limite; cada arquivamento devolve exatamente uma vaga.
 *   <li>Uma criação cuja transação começou antes do fim do PRO, mas que só obteve o lock da quota
 *       depois dele, decide pelo FREE: o instante é lido depois do lock, e não no começo da
 *       transação.
 *   <li>Suspender e reativar a organização não para o relógio do período.
 * </ul>
 */
@IntegrationTest
class PlanValidityIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);

  @Autowired private CreateProjectUseCase create;
  @Autowired private UpdateProjectUseCase update;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;

  @BeforeEach
  void anOrganizationOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Vigência");
    owner = person("owner", MembershipRole.OWNER);
  }

  /**
   * Um período pago que começa daqui a uma hora não está em vigor: cinco projetos ativos enchem o
   * FREE.
   */
  @Test
  void aPaidPeriodThatHasNotStartedLeavesFree() throws SQLException {
    Instant now = databaseNow();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.plus(Duration.ofHours(1)), now.plus(Duration.ofDays(30)));
    ProjectQuotaScenario.occupy(a, owner.identityId(), 5);

    assertThatThrownBy(() -> createProject("Cedo demais"))
        .isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(5);
  }

  /**
   * GOV-14, ADR-012: um período PRO que terminou deixa oito projetos ativos, três acima do FREE.
   * Todos ficam, um é renomeado, cada arquivamento devolve uma vaga, a criação é recusada com cinco
   * ou mais e permitida de novo com quatro, e o contador é sempre igual aos projetos ativos.
   */
  @Test
  void afterProEndsProjectsStayUsableAndCreationWaitsForAFreeSlot() throws SQLException {
    Instant now = databaseNow();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minus(Duration.ofSeconds(1)));
    ProjectQuotaScenario.occupy(a, owner.identityId(), 8);
    List<ProjectId> projects = activeProjectIds();
    assertThat(projects).hasSize(8);

    update.execute(
        new UpdateProjectCommand(
            resolver.resolve(owner, a),
            projects.getFirst(),
            FieldChange.to("Renomeado depois do PRO"),
            FieldChange.keep(),
            VersionCondition.anyOf(Set.of(0L))));
    assertThatThrownBy(() -> createProject("Ainda acima"))
        .isInstanceOf(ProjectQuotaExceededException.class);

    for (int index = 0; index < 3; index++) {
      archiveProject(projects.get(index));
    }
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(5);
    assertThatThrownBy(() -> createProject("No limite"))
        .isInstanceOf(ProjectQuotaExceededException.class);

    archiveProject(projects.get(3));
    createProject("Cabe de novo");
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(5);
    assertThatThrownBy(() -> createProject("De novo cheio"))
        .isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(ProjectQuotaScenario.activeProjects(a));
    assertThat(text("select name from public.projects where id = ?", projects.getFirst().value()))
        .containsExactly("Renomeado depois do PRO");
  }

  /**
   * O caso obrigatório da decisão D1. Cinco projetos ativos e um período PRO que termina daqui a
   * três segundos. A linha de uso está presa; uma criação começa a transação dela (o PRO ainda em
   * vigor: conferido em {@code pg_stat_activity}) e espera a linha; o período termina; a linha é
   * solta. A criação decide pelo relógio que lê depois do lock, passado o fim, pelo FREE: é
   * recusada, e o contador não muda.
   */
  @RepeatedTest(2)
  void aCreationThatObtainsTheLockAfterProEndsDecidesUnderFree() throws Exception {
    Instant endsAt = databaseNow().plus(Duration.ofSeconds(3));
    ProjectQuotaScenario.paidPeriod(a, "ACTIVE", endsAt.minus(Duration.ofDays(30)), endsAt);
    ProjectQuotaScenario.occupy(a, owner.identityId(), 5);

    Throwable outcome = createWhileTheCounterIsHeldUntil(endsAt.plus(Duration.ofMillis(300)));

    assertThat(outcome).isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(5);
  }

  /**
   * O controle do caso anterior: a mesma espera com um período PRO que não termina durante ela. A
   * criação dá certo, então o que a recusou acima é o fim do período, e não a espera.
   */
  @Test
  void waitingForTheLockAloneChangesNothing() throws Exception {
    Instant now = databaseNow();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    ProjectQuotaScenario.occupy(a, owner.identityId(), 5);

    Throwable outcome = createWhileTheCounterIsHeldUntil(now.plus(Duration.ofSeconds(1)));

    assertThat(outcome).isNull();
    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(6);
  }

  /** GOV-14: o período contratado continua correndo enquanto a organização está suspensa. */
  @Test
  void aSuspensionDoesNotStopThePeriodsClock() throws SQLException {
    Instant now = databaseNow();
    Instant endsAt = now.plus(Duration.ofDays(10));
    ProjectQuotaScenario.paidPeriod(a, "ACTIVE", now.minus(Duration.ofDays(20)), endsAt);

    TenantAccessScenario.suspend(a);
    TenantAccessScenario.reactivate(a);

    assertThat(
            text(
                "select (ends_at = ?)::text from public.subscriptions"
                    + " where tenant_id = ? and plan_code = 'PRO'",
                Timestamp.from(endsAt),
                a.value()))
        .containsExactly("true");
  }

  // -------------------------------------------------------------------------------------- a espera

  // Segura a linha de uso, começa uma criação e confere que ela espera com uma transação iniciada
  // antes de "until"; solta a linha quando o relógio do banco passa de "until". Devolve a falha da
  // criação, ou null quando deu certo.
  private Throwable createWhileTheCounterIsHeldUntil(Instant until) throws Exception {
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.usage where tenant_id = ? for update")) {
        lock.setObject(1, a.value());
        lock.executeQuery().close();
      }
      Future<Throwable> creation =
          pool.submit(() -> {
            try {
              createProject("Disputado no vencimento");
              return null;
            } catch (RuntimeException failure) {
              return failure;
            }
          });
      Instant began = waitingTransactionStart();
      assertThat(began).as("the creation's transaction began before the instant").isBefore(until);
      while (databaseNow().isBefore(until)) {
        LockSupport.parkNanos(Duration.ofMillis(50).toNanos());
      }
      holder.rollback();
      return creation.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
  }

  // O começo da transação que espera a linha de uso, quando o PostgreSQL a mostra esperando.
  private static Instant waitingTransactionStart() throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (true) {
      List<String> started =
          text(
              "select to_char(xact_start at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')"
                  + " from pg_stat_activity where wait_event_type = 'Lock'"
                  + " and query like '%from public.usage%'");
      if (!started.isEmpty()) {
        return Instant.parse(started.getFirst());
      }
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The creation never waited for the usage counter");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private void createProject(String name) {
    create.execute(new CreateProjectCommand(resolver.resolve(owner, a), name, null));
  }

  private void archiveProject(ProjectId project) {
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(owner, a), project, VersionCondition.anyOf(Set.of(0L, 1L))));
  }

  private List<ProjectId> activeProjectIds() throws SQLException {
    return text(
            "select id::text from public.projects where tenant_id = ? and status = 'ACTIVE'"
                + " order by id",
            a.value())
        .stream()
        .map(id -> ProjectId.parse(id).orElseThrow())
        .toList();
  }

  private static Instant databaseNow() throws SQLException {
    return Instant.parse(
        text("select to_char(clock_timestamp() at time zone 'UTC',"
                + " 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')")
            .getFirst());
  }

  private AuthenticatedIdentity person(String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(a, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      List<String> values = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
      return values;
    }
  }
}
