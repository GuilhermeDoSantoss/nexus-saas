package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiters;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.openConnections;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Mudanças simultâneas do mesmo projeto a partir da mesma versão (PRJ-03, FR-PRJ-05): nenhuma
 * mudança se perde em silêncio.
 *
 * <p><b>Como a corrida é determinística.</b> Outra conexão segura a linha do projeto; dez mudanças,
 * cada uma na própria conexão e transação, têm a versão 0 como pré-condição e começam juntas. O
 * teste espera até o próprio PostgreSQL mostrar as dez esperando pelo lock daquela linha (nenhuma
 * pausa decide a ordem), e então o libera. Exatamente uma mudança pode valer para a versão 0; cada
 * uma das outras encontra a versão 1 e responde {@link StaleProjectVersionException}. Ao mesmo
 * tempo, a organização B muda o próprio projeto, e nenhuma das duas vê a mudança da outra.
 *
 * <p>O pool é alargado para 24 conexões, a mesma propriedade da corrida da quota, para que as duas
 * compartilhem um contexto da aplicação.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectUpdateConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final int CHANGES = 10;
  private static final String APPLIED = "applied";
  private static final String STALE = "stale";

  @Autowired private UpdateProjectUseCase update;
  @Autowired private CreateProjectUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private DataSource runtimePool;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity ownerOfA;
  private AuthenticatedIdentity ownerOfB;

  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Corrida A");
    b = quota.organizationOnFree("Corrida B");
    ownerOfA = person(a);
    ownerOfB = person(b);
  }

  /**
   * Dez mudanças a partir da versão 0: uma aplicada, nove desatualizadas, nenhum outro desfecho. O
   * nome gravado é o da vencedora, a versão é 1, existe um evento {@code project.updated}, e o
   * contador é só o da criação. O projeto de B, mudado durante a corrida, tem só a mudança de B.
   */
  @RepeatedTest(3)
  void tenChangesFromOneVersionApplyExactlyOnce() throws Exception {
    TenantAccess changerOfA = resolver.resolve(ownerOfA, a);
    TenantAccess changerOfB = resolver.resolve(ownerOfB, b);
    ProjectId ofA = create.execute(new CreateProjectCommand(changerOfA, "Disputado", null)).id();
    ProjectId ofB = create.execute(new CreateProjectCommand(changerOfB, "Vizinho", null)).id();

    openConnections(runtimePool, CHANGES + 1);
    ExecutorService pool = Executors.newFixedThreadPool(CHANGES + 1);
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.projects where id = ? for update")) {
        lock.setObject(1, ofA.value());
        lock.executeQuery().close();
      }
      for (int index = 0; index < CHANGES; index++) {
        String name = "Versao " + index;
        results.add(pool.submit(() -> change(changerOfA, ofA, name)));
      }
      Future<String> neighbour = pool.submit(() -> change(changerOfB, ofB, "Mudanca de B"));
      awaitLockWaiters(CHANGES, "%from public.projects p%for update of p%", results);
      holder.rollback();

      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      assertThat(neighbour.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(APPLIED);
      Map<String, Long> counted =
          outcomes.stream()
              .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
      assertThat(counted).containsExactlyInAnyOrderEntriesOf(Map.of(APPLIED, 1L, STALE, 9L));
    } finally {
      pool.shutdownNow();
    }

    String stored = ProjectFixture.stored(a, ofA);
    assertThat(stored).matches("Versao [0-9]\\|-\\|1\\|ACTIVE");
    assertThat(ProjectFixture.audited(a, ofA, AuditAction.PROJECT_UPDATED.code())).isEqualTo(1);
    assertThat(ProjectFixture.stored(b, ofB)).isEqualTo("Mudanca de B|-|1|ACTIVE");
    assertThat(counter(a)).isEqualTo(1);
    assertThat(counter(b)).isEqualTo(1);
  }

  private String change(TenantAccess access, ProjectId project, String name) {
    try {
      update.execute(
          new UpdateProjectCommand(
              access,
              project,
              FieldChange.to(name),
              FieldChange.keep(),
              VersionCondition.anyOf(Set.of(0L))));
      return APPLIED;
    } catch (StaleProjectVersionException stale) {
      return STALE;
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private AuthenticatedIdentity person(TenantId tenant) {
    String subject = "corrida-owner-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }
}
