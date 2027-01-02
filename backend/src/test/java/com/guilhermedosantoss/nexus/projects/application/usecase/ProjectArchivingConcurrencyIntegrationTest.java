package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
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
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * O arquivamento sob concorrência (PRJ-04): o mesmo projeto arquivado várias vezes ao mesmo tempo,
 * um arquivamento disputando com uma mudança do mesmo projeto, e um disputando com uma criação no
 * limite do plano.
 *
 * <p><b>Como cada disputa é tornada determinística.</b> Uma conexão à parte segura a linha de que
 * todos os concorrentes precisam primeiro (o contador de uso ou o projeto), os concorrentes partem,
 * e o teste espera até o próprio PostgreSQL mostrá-los todos esperando por esse lock antes de
 * soltá-lo. Nenhum sleep decide o entrelaçamento; cada conferência aceita exatamente os resultados
 * que a ordem de locks permite e verifica que o contador é sempre igual ao número de projetos
 * ativos.
 *
 * <p>O pool é ampliado para 24 conexões, a mesma propriedade das outras disputas, então elas
 * compartilham um contexto de aplicação só.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectArchivingConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";
  private static final String STALE = "stale";
  private static final String ARCHIVED = "archived";
  private static final String QUOTA = "quota";

  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private UpdateProjectUseCase update;
  @Autowired private CreateProjectUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private TenantAccess access;

  @BeforeEach
  void anOrganization() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida arquivo");
    String subject = "corrida-arquivo-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(a, identity, MembershipRole.OWNER);
    owner = new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
    access = resolver.resolve(owner, a);
  }

  /**
   * Cinco arquivamentos do mesmo projeto a partir da mesma versão: um o arquiva, quatro encontram a
   * versão já avançada ({@code 412}). O contador diminui exatamente uma vez, e um evento é
   * registrado.
   */
  @RepeatedTest(3)
  void fiveArchivesOfOneProjectFreeOneSlot() throws Exception {
    ProjectId project = create.execute(new CreateProjectCommand(access, "Disputado", null)).id();
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      contenders.add(() -> archiveFrom(project, 0));
    }

    Map<String, Long> outcomes = race(usageLock(), contenders, "%from public.usage%for update%");

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(DONE, 1L, STALE, 4L));
    assertThat(counter(a)).isZero().isEqualTo(activeProjects(a));
    assertThat(ProjectFixture.audited(a, project, AuditAction.PROJECT_ARCHIVED.code()))
        .isEqualTo(1);
  }

  /**
   * Um arquivamento e uma mudança do mesmo projeto, a partir da mesma versão, os dois esperando
   * pelo projeto: exatamente um se aplica. Se o arquivamento foi primeiro, a mudança encontra o
   * projeto arquivado ({@code 409}); se a mudança foi primeiro, o arquivamento encontra a versão já
   * avançada ({@code 412}). Nos dois casos o contador é igual ao número de projetos ativos.
   */
  @RepeatedTest(3)
  void anArchiveAndAChangeOfOneProjectApplyOnce() throws Exception {
    ProjectId project = create.execute(new CreateProjectCommand(access, "Alvo", null)).id();

    Map<String, Long> outcomes =
        race(
            projectLock(project),
            List.of(() -> archiveFrom(project, 0), () -> changeFrom(project, 0)),
            "%from public.projects p%for update of p%");

    assertThat(outcomes.get(DONE)).isEqualTo(1L);
    assertThat(outcomes.keySet()).containsAnyOf(STALE, ARCHIVED).hasSize(2);
    String stored = ProjectFixture.stored(a, project);
    if (outcomes.containsKey(ARCHIVED)) {
      assertThat(stored).isEqualTo("Alvo|-|1|ARCHIVED");
      assertThat(counter(a)).isZero();
    } else {
      assertThat(stored).isEqualTo("Mudado|-|1|ACTIVE");
      assertThat(counter(a)).isEqualTo(1);
    }
    assertThat(counter(a)).isEqualTo(activeProjects(a));
  }

  /**
   * FREE no limite de cinco: um arquivamento e uma sexta criação esperam pelo contador de uso. O
   * arquivamento sempre dá certo; a criação só dá certo se veio depois dele. O contador termina em
   * quatro ou cinco, sempre igual ao número de projetos ativos, nunca acima do limite.
   */
  @RepeatedTest(3)
  void anArchiveAndACreationAtTheLimitKeepTheCounterExact() throws Exception {
    List<ProjectId> five = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      five.add(create.execute(new CreateProjectCommand(access, "Cheio " + index, null)).id());
    }

    Map<String, Long> outcomes =
        race(
            usageLock(),
            List.of(() -> archiveFrom(five.getFirst(), 0), this::createSixth),
            "%from public.usage%for update%");

    assertThat(outcomes.getOrDefault(DONE, 0L)).isBetween(1L, 2L);
    int expected = outcomes.containsKey(QUOTA) ? 4 : 5;
    assertThat(counter(a)).isEqualTo(expected).isEqualTo(activeProjects(a));
    assertThat(ProjectFixture.stored(a, five.getFirst())).endsWith("|ARCHIVED");
  }

  // ---------------------------------------------------------------------------------- concorrentes

  private String archiveFrom(ProjectId project, long version) {
    try {
      archive.execute(
          new ArchiveProjectCommand(access, project, VersionCondition.anyOf(Set.of(version))));
      return DONE;
    } catch (StaleProjectVersionException stale) {
      return STALE;
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private String changeFrom(ProjectId project, long version) {
    try {
      update.execute(
          new UpdateProjectCommand(
              access,
              project,
              FieldChange.to("Mudado"),
              FieldChange.keep(),
              VersionCondition.anyOf(Set.of(version))));
      return DONE;
    } catch (ProjectArchivedException archived) {
      return ARCHIVED;
    } catch (StaleProjectVersionException stale) {
      return STALE;
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private String createSixth() {
    try {
      create.execute(new CreateProjectCommand(access, "Sexto", null));
      return DONE;
    } catch (ProjectQuotaExceededException refused) {
      return QUOTA;
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  // ------------------------------------------------------------------------------------- a disputa

  private String usageLock() {
    return "select 1 from public.usage where tenant_id = '" + a.value() + "' for update";
  }

  private static String projectLock(ProjectId project) {
    return "select 1 from public.projects where id = '" + project.value() + "' for update";
  }

  /**
   * Segura uma linha com {@code lock}, inicia os concorrentes, espera até o PostgreSQL mostrar
   * todos esperando por um lock com um comando que corresponda a {@code waiting}, solta e conta os
   * resultados.
   */
  private Map<String, Long> race(String lock, List<Callable<String>> contenders, String waiting)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement statement = holder.prepareStatement(lock)) {
        statement.executeQuery().close();
      }
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitLockWaiters(contenders.size(), waiting);
      holder.rollback();
      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      return outcomes.stream()
          .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    } finally {
      pool.shutdownNow();
    }
  }

  // Consulta o PostgreSQL até ele mostrar os concorrentes esperando por um lock: a espera em si é
  // do banco, a consulta só a observa.
  private static void awaitLockWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (waiters(waiting) < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contenders never all waited on the lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private static int waiters(String waiting) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                    + " and query like ?")) {
      statement.setString(1, waiting);
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getInt(1);
      }
    }
  }
}
