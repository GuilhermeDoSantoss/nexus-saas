package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.assignments;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.audited;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;

/**
 * A criação de projetos com a quota dela (PRJ-01, ENT-02) no PostgreSQL, como a role de runtime,
 * pelo resolvedor, pela matriz de permissões, pela reserva da quota, pelo lock da membership, pelo
 * armazenamento e pela trilha de auditoria reais. Toda conferência do resultado lê as tabelas de
 * volta como o superusuário.
 *
 * <p>A organização A tem um membro de cada papel; a B tem o próprio OWNER. As duas partem do FREE
 * com zero projetos ativos, como a criação da organização as deixa.
 */
@IntegrationTest
class ProjectCreationIntegrationTest {

  private static final String CREATED = AuditAction.PROJECT_CREATED.code();
  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

  @Autowired private CreateProjectUseCase create;
  @Autowired private ReserveProjectSlotUseCase reserve;
  @Autowired private ProjectQuotaRepository quotaStore;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private ProjectRepository projects;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario quota;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity viewer;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizationsOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Projetos A");
    b = quota.organizationOnFree("Projetos B");
    owner = member(a, "owner", MembershipRole.OWNER);
    admin = member(a, "admin", MembershipRole.ADMIN);
    manager = member(a, "manager", MembershipRole.MANAGER);
    member = member(a, "member", MembershipRole.MEMBER);
    viewer = member(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = member(b, "owner-b", MembershipRole.OWNER);
  }

  // ------------------------------------------------------------------------------------- quem cria

  /**
   * Cenários 1 a 3, 16 a 19: OWNER, ADMIN e MANAGER criam um projeto cada. Cada um é gravado ACTIVE
   * na versão 0 com o autor dele, o autor passa a participar, o contador avança em um, e um evento
   * {@code project.created} o nomeia, com quem o criou como autor.
   */
  @Test
  void ownerAdminAndManagerCreateAndEverythingIsStoredOnce() throws SQLException {
    int created = 0;
    for (AuthenticatedIdentity creator : List.of(owner, admin, manager)) {
      CreatedProject project =
          create.execute(command(creator, a, "  Projeto  de " + creator.subject()));
      created++;

      assertThat(project.version()).isZero();
      assertThat(
              text(
                  "select status || ' ' || version || ' ' || created_by || ' ' || name"
                      + " from public.projects where tenant_id = ? and id = ?",
                  a.value(),
                  project.id().value()))
          .containsExactly("ACTIVE 0 " + creator.identityId() + " Projeto de " + creator.subject());
      assertThat(
              text(
                  "select identity_id::text from public.project_members"
                      + " where tenant_id = ? and project_id = ?",
                  a.value(),
                  project.id().value()))
          .containsExactly(creator.identityId().toString());
      assertThat(
              text(
                  "select actor_identity_id || ' ' || resource_type from public.audit_events"
                      + " where tenant_id = ? and action = ? and resource_id = ?",
                  a.value(),
                  CREATED,
                  project.id().toString()))
          .containsExactly(creator.identityId() + " project");
      assertThat(counter(a)).isEqualTo(created);
    }
    assertThat(activeProjects(a)).isEqualTo(3);
    assertThat(assignments(a)).isEqualTo(3);
    assertThat(counter(b)).isZero();
  }

  /** Cenários 4 e 5: MEMBER e VIEWER são recusados, e nada é gravado. */
  @Test
  void memberAndViewerCreateNothing() throws SQLException {
    for (AuthenticatedIdentity refused : List.of(member, viewer)) {
      assertThatThrownBy(() -> create.execute(command(refused, a, "Tentativa")))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertNothingCreated(a);
  }

  // --------------------------------------------------------------------------------------- a quota

  /** FREE com zero, depois quatro, depois cinco projetos ativos: a sexta criação é recusada. */
  @Test
  void freeAllowsFiveActiveProjectsAndRefusesTheSixth() throws SQLException {
    ProjectQuotaScenario.occupy(a, owner.identityId(), 4);

    create.execute(command(owner, a, "Quinto"));
    assertThat(counter(a)).isEqualTo(5);

    assertThatThrownBy(() -> create.execute(command(owner, a, "Sexto")))
        .isInstanceOfSatisfying(
            ProjectQuotaExceededException.class,
            refused -> assertThat(refused.code().value()).isEqualTo("entitlements.quota_exceeded"));
    assertThat(counter(a)).isEqualTo(5);
    assertThat(activeProjects(a)).isEqualTo(5);
    assertThat(audited(a, CREATED)).isEqualTo(1);
    // Restrito à organização: outros testes do banco compartilhado criam o próprio "Sexto".
    assertThat(
            text(
                "select count(*)::text from public.projects where tenant_id = ? and name = 'Sexto'",
                a.value()))
        .containsExactly("0");
  }

  /** PRO em vigor: 49 projetos ativos deixam uma vaga de 50; o 51º é recusado. */
  @Test
  void proInForceAllowsFiftyActiveProjects() throws SQLException {
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    ProjectQuotaScenario.occupy(a, owner.identityId(), 49);

    create.execute(command(admin, a, "Quinquagésimo"));
    assertThat(counter(a)).isEqualTo(50);

    assertThatThrownBy(() -> create.execute(command(admin, a, "Excedente")))
        .isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(counter(a)).isEqualTo(50);
    assertThat(activeProjects(a)).isEqualTo(50);
  }

  /**
   * GOV-15 e FR-ENT-07: um período do PRO que terminou, ou um suspenso depois de uma reversão,
   * deixa o limite do FREE. Uma organização com doze projetos ativos é recusada, e nenhum deles é
   * tocado.
   */
  @Test
  void anEndedOrSuspendedPaidPeriodLeavesTheFreeLimitAndTouchesNothing() throws SQLException {
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(31)), now.minus(Duration.ofDays(1)));
    ProjectQuotaScenario.paidPeriod(
        a, "SUSPENDED", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    ProjectQuotaScenario.occupy(a, owner.identityId(), 12);

    assertThatThrownBy(() -> create.execute(command(owner, a, "Acima do FREE")))
        .isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(counter(a)).isEqualTo(12);
    assertThat(activeProjects(a)).isEqualTo(12);
  }

  // ----------------------------------------------------------------------------------- atomicidade

  /** O projeto é inserido, e o passo seguinte falha: projeto e vaga são desfeitos. */
  @Test
  void aFailureAfterTheProjectInsertRollsBackTheProjectAndTheSlot() throws SQLException {
    ProjectRepository failingAfterInsert =
        new ProjectRepository() {
          @Override
          public Stored add(Project project) {
            Stored stored = projects.add(project);
            throw new IllegalStateException("persistence failure injected after the insert");
          }

          @Override
          public void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member) {
            throw new AssertionError("never reached");
          }
        };

    assertThatThrownBy(
            () -> withProjects(failingAfterInsert).execute(command(owner, a, "Persistência")))
        .isInstanceOf(IllegalStateException.class);
    assertNothingCreated(a);
  }

  /** A atualização do contador falha depois do lock e da decisão: nada é criado. */
  @Test
  void aFailureWhileAdvancingTheCounterCreatesNothing() throws SQLException {
    ProjectQuotaRepository failingCounter =
        new ProjectQuotaRepository() {
          @Override
          public Optional<LockedUsage> lockUsage(TenantId tenantId) {
            return quotaStore.lockUsage(tenantId);
          }

          @Override
          public List<PlanPeriod> planPeriods(TenantId tenantId) {
            return quotaStore.planPeriods(tenantId);
          }

          @Override
          public void addActiveProject(TenantId tenantId) {
            quotaStore.addActiveProject(tenantId);
            throw new IllegalStateException("counter failure injected after the update");
          }

          @Override
          public boolean removeActiveProject(TenantId tenantId) {
            throw new AssertionError("A creation never releases a slot");
          }
        };
    CreateProjectUseCase failing =
        new DefaultCreateProjectUseCase(
            guard,
            transactions,
            new DefaultReserveProjectSlotUseCase(failingCounter),
            membershipRole,
            projects,
            audit);

    assertThatThrownBy(() -> failing.execute(command(owner, a, "Contador")))
        .isInstanceOf(IllegalStateException.class);
    assertNothingCreated(a);
  }

  /**
   * Cenário 21: a inserção da auditoria acontece e depois falha. Projeto, participação, vaga e
   * evento são todos desfeitos; repetir depois dá certo e ocupa exatamente uma vaga.
   */
  @Test
  void aFailingAuditRollsEverythingBackAndARetrySucceeds() throws SQLException {
    CreateProjectUseCase failing =
        new DefaultCreateProjectUseCase(
            guard,
            transactions,
            reserve,
            membershipRole,
            projects,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit failure injected after the insert");
            });

    assertThatThrownBy(() -> failing.execute(command(owner, a, "Auditoria")))
        .isInstanceOf(IllegalStateException.class);
    assertNothingCreated(a);

    create.execute(command(owner, a, "Auditoria"));
    assertThat(counter(a)).isEqualTo(1);
    assertThat(activeProjects(a)).isEqualTo(1);
    assertThat(audited(a, CREATED)).isEqualTo(1);
  }

  /** Uma falha logo depois de a vaga ser ocupada, antes do projeto: a vaga é devolvida. */
  @Test
  void aFailureRightAfterTheReservationGivesTheSlotBack() throws SQLException {
    CreateProjectUseCase failing =
        new DefaultCreateProjectUseCase(
            guard,
            transactions,
            reserve,
            context -> {
              throw new IllegalStateException("failure injected after the reservation");
            },
            projects,
            audit);

    assertThatThrownBy(() -> failing.execute(command(owner, a, "Reserva")))
        .isInstanceOf(IllegalStateException.class);
    assertNothingCreated(a);
  }

  // --------------------------------------------------------------------- a requisição em andamento

  /** Cenário 11: a membership é revogada depois de a requisição ser resolvida. */
  @Test
  void aMembershipRevokedAfterResolutionCreatesNothing() throws SQLException {
    TenantAccess resolved = resolver.resolve(manager, a);
    TenantAccessScenario.revoke(a, manager.identityId());

    assertThatThrownBy(() -> create.execute(new CreateProjectCommand(resolved, "Revogado", null)))
        .isInstanceOf(TenantNotFoundException.class);
    assertNothingCreated(a);
  }

  /**
   * Um MANAGER rebaixado para MEMBER depois de a requisição ser resolvida: decide o papel que ele
   * tem agora.
   */
  @Test
  void aRoleLostAfterResolutionCreatesNothing() throws SQLException {
    TenantAccess resolved = resolver.resolve(manager, a);
    TenantAccessScenario.changeRole(a, manager.identityId(), "MEMBER");

    assertThatThrownBy(() -> create.execute(new CreateProjectCommand(resolved, "Rebaixado", null)))
        .isInstanceOf(PermissionDeniedException.class);
    assertNothingCreated(a);
  }

  /**
   * É o lock compartilhado que faz a nova conferência valer na confirmação. A criação para logo
   * depois de conferir de novo o papel e antes da inserção dela, a única janela que nenhum lock de
   * foreign key cobre ainda; um OWNER que rebaixa esse MANAGER então espera (o PostgreSQL mostra a
   * espera) até a criação confirmar, e só depois se aplica. O projeto existe, criado por um
   * MANAGER, e o membro é MEMBER depois disso; o rebaixamento nunca entra entre a decisão e a
   * escrita.
   */
  @Test
  void aDemotionWaitsForACreationInFlight(@Autowired ChangeMemberRoleUseCase changeRole)
      throws Exception {
    CountDownLatch rechecked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ProjectRepository pausing =
        new ProjectRepository() {
          @Override
          public Stored add(Project project) {
            rechecked.countDown();
            await(release);
            return projects.add(project);
          }

          @Override
          public void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member) {
            projects.assignMember(tenantId, projectId, member);
          }
        };
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<CreatedProject> creation =
          workers.submit(() -> withProjects(pausing).execute(command(manager, a, "Em voo")));
      assertThat(rechecked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      TenantAccess ownerAccess = resolver.resolve(owner, a);
      Future<?> demotion =
          workers.submit(() ->
              changeRole.execute(
                  new ChangeMemberRoleCommand(
                      ownerAccess, manager.identityId(), MembershipRole.MEMBER)));
      awaitALockWaiter();
      assertThat(demotion).isNotDone();
      release.countDown();

      assertThat(creation.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS).version()).isZero();
      demotion.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      release.countDown();
      workers.shutdownNow();
    }
    assertThat(counter(a)).isEqualTo(1);
    assertThat(
            text(
                "select role from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                manager.identityId().value()))
        .containsExactly("MEMBER");
  }

  /** Cenário 10: uma organização suspensa é recusada quando a requisição é resolvida. */
  @Test
  void aSuspendedOrganizationIsRefusedBeforeAnyCreation() throws SQLException {
    TenantAccessScenario.suspend(a);

    assertThatThrownBy(() -> resolver.resolve(owner, a))
        .isInstanceOf(TenantSuspendedException.class);
    assertNothingCreated(a);
  }

  // ------------------------------------------------------------------- dados quebrados, uso errado

  /**
   * Um contador ausente ou a falta do FREE de base é recusada por segurança: nunca uma criação sem
   * limite.
   */
  @Test
  void aBrokenProvisioningFailsClosed() throws SQLException {
    ProjectQuotaScenario.dropCounter(a);
    assertThatThrownBy(() -> create.execute(command(owner, a, "Sem contador")))
        .isInstanceOf(IllegalStateException.class);
    assertThat(activeProjects(a)).isZero();

    ProjectQuotaScenario.dropBaseline(b);
    assertThatThrownBy(() -> create.execute(command(ownerOfB, b, "Sem plano")))
        .isInstanceOf(IllegalStateException.class);
    assertNothingCreated(b);
  }

  /** A reserva nunca roda sozinha: fora de uma transação de tenant ela falha sem tocar em nada. */
  @Test
  void theReservationRefusesToRunOutsideATransaction() throws SQLException {
    assertThatThrownBy(() -> reserve.execute(new TenantContext(a, owner.identityId())))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> membershipRole.execute(new TenantContext(a, owner.identityId())))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(counter(a)).isZero();
  }

  /**
   * O contador continua travado por outra transação além do limite de espera: a criação falha como
   * erro passageiro (503), e não como recusa da quota, e não cria nada.
   */
  @Test
  void aLockWaitPastTheBoundIsTransientNotAQuotaRefusal() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.usage where tenant_id = ? for update")) {
        lock.setObject(1, a.value());
        lock.executeQuery().close();
      }

      assertThatThrownBy(() -> create.execute(command(owner, a, "Espera")))
          .isInstanceOf(CannotAcquireLockException.class);
      holder.rollback();
    }
    assertNothingCreated(a);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)) {
        throw new AssertionError("never released");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  // Espera até o PostgreSQL mostrar uma transação de runtime esperando por um lock.
  private static void awaitALockWaiter() throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (Long.parseLong(
            text(
                    "select count(*)::text from pg_stat_activity"
                        + " where usename = ? and wait_event_type = 'Lock'",
                    PostgresTestDatabase.RUNTIME_ROLE)
                .getFirst())
        == 0) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The demotion never waited for the creation's lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
    }
  }

  private CreateProjectUseCase withProjects(ProjectRepository store) {
    return new DefaultCreateProjectUseCase(
        guard, transactions, reserve, membershipRole, store, audit);
  }

  private CreateProjectCommand command(AuthenticatedIdentity person, TenantId tenant, String name) {
    return new CreateProjectCommand(resolver.resolve(person, tenant), name, null);
  }

  private static void assertNothingCreated(TenantId tenant) throws SQLException {
    assertThat(counter(tenant)).as("counter").isZero();
    assertThat(activeProjects(tenant)).as("projects").isZero();
    assertThat(assignments(tenant)).as("assignments").isZero();
    assertThat(audited(tenant, CREATED)).as("audit").isZero();
  }

  private AuthenticatedIdentity member(TenantId tenant, String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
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
