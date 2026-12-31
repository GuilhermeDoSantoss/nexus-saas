package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiters;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.openConnections;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.assignments;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.audited;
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
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * ENT-03: a prova de concorrência da quota de projetos (FR-ENT-03), no PostgreSQL, com a role de
 * runtime, pelos casos de uso e adaptadores reais.
 *
 * <p><b>Como a disputa é garantida, e não provável.</b> Outra conexão bloqueia a linha de consumo
 * da organização; as criações começam, cada uma na sua thread, conexão e transação; o teste espera
 * até o próprio PostgreSQL mostrar todas esperando por aquele lock, e só então o libera. Elas são
 * atendidas uma a uma, na ordem do lock. Nenhuma pausa decide o resultado.
 *
 * <p>O pool de runtime deste contexto tem 24 conexões, mais que as criações, para que cada uma
 * tenha a própria transação durante toda a corrida (o pool compartilhado da integração tem 4). Toda
 * asserção sobre o resultado relê as tabelas como superusuário.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class ProjectQuotaConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);
  private static final String CREATED = "created";
  private static final String REFUSED = "refused by quota";

  @Autowired private CreateProjectUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private DataSource runtimePool;

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario quota;

  @BeforeEach
  void scenario() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    quota = new ProjectQuotaScenario(scenario, startFreePlan);
  }

  /**
   * O critério de aceite: uma organização no FREE com cinco vagas e vinte criações distintas ao
   * mesmo tempo. Exatamente cinco são criadas e quinze são recusadas pela quota, sem nenhum outro
   * desfecho (nem tempo esgotado, nem indisponibilidade); o banco fica com cinco projetos ativos,
   * um contador em cinco, cinco atribuições e cinco eventos {@code project.created}, um por
   * projeto.
   */
  @RepeatedTest(3)
  void twentyCreationsForFiveFreeSlotsCreateExactlyFive() throws Exception {
    TenantId tenant = quota.organizationOnFree("Corrida");
    TenantAccess owner = resolver.resolve(member(tenant, MembershipRole.OWNER), tenant);

    Map<String, Long> outcomes = raceOnHeldCounter(tenant, owner, 20);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 5L, REFUSED, 15L));
    assertThat(counter(tenant)).isEqualTo(5);
    assertThat(activeProjects(tenant)).isEqualTo(5);
    assertThat(assignments(tenant)).isEqualTo(5);
    assertThat(audited(tenant, AuditAction.PROJECT_CREATED.code())).isEqualTo(5);
    assertThat(
            number(
                "select count(distinct name) from public.projects where tenant_id = ?",
                tenant.value()))
        .isEqualTo(5);
  }

  /** Uma vaga e dez criações ao mesmo tempo, de OWNER, ADMIN e MANAGER: exatamente uma. */
  @Test
  void oneSlotLeftGoesToExactlyOneOfTenCreations() throws Exception {
    TenantId tenant = quota.organizationOnFree("Última vaga");
    AuthenticatedIdentity owner = member(tenant, MembershipRole.OWNER);
    ProjectQuotaScenario.occupy(tenant, owner.identityId(), 4);
    List<TenantAccess> creators =
        List.of(
            resolver.resolve(owner, tenant),
            resolver.resolve(member(tenant, MembershipRole.ADMIN), tenant),
            resolver.resolve(member(tenant, MembershipRole.MANAGER), tenant));

    Map<String, Long> outcomes =
        race(10, index -> creators.get(index % creators.size()), tenant, true);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 1L, REFUSED, 9L));
    assertThat(counter(tenant)).isEqualTo(5);
    assertThat(activeProjects(tenant)).isEqualTo(5);
  }

  /**
   * Duas organizações disputam ao mesmo tempo, com dez criações e cinco vagas cada uma. Cada uma
   * recebe exatamente cinco: uma organização nunca consome, bloqueia nem vê a quota da outra.
   */
  @Test
  void twoOrganizationsRacingAtOnceKeepTheirOwnQuota() throws Exception {
    TenantId a = quota.organizationOnFree("Corrida A");
    TenantId b = quota.organizationOnFree("Corrida B");
    TenantAccess ownerOfA = resolver.resolve(member(a, MembershipRole.OWNER), a);
    TenantAccess ownerOfB = resolver.resolve(member(b, MembershipRole.OWNER), b);

    Map<String, Long> outcomes =
        race(20, index -> index % 2 == 0 ? ownerOfA : ownerOfB, null, false);

    assertThat(outcomes).containsExactlyInAnyOrderEntriesOf(Map.of(CREATED, 10L, REFUSED, 10L));
    for (TenantId tenant : List.of(a, b)) {
      assertThat(counter(tenant)).isEqualTo(5);
      assertThat(activeProjects(tenant)).isEqualTo(5);
    }
  }

  // ------------------------------------------------------------------------------------- a corrida

  private Map<String, Long> raceOnHeldCounter(TenantId tenant, TenantAccess creator, int count)
      throws Exception {
    return race(count, index -> creator, tenant, true);
  }

  /**
   * Começa {@code count} criações juntas. Com {@code holdCounter}, outra conexão segura a linha de
   * consumo de {@code tenant} até o PostgreSQL mostrar {@code count} transações esperando por um
   * lock, e então a libera; sem ele, as criações só começam juntas, em uma barreira.
   */
  private Map<String, Long> race(
      int count, Function<Integer, TenantAccess> creator, TenantId tenant, boolean holdCounter)
      throws Exception {
    openConnections(runtimePool, count);
    ExecutorService pool = Executors.newFixedThreadPool(count);
    CyclicBarrier start = new CyclicBarrier(count);
    List<Future<String>> results = new ArrayList<>();
    Connection holder = null;
    try {
      if (holdCounter) {
        holder = PostgresTestDatabase.shared().connectAsSuperuser();
        holder.setAutoCommit(false);
        try (PreparedStatement lock =
            holder.prepareStatement("select 1 from public.usage where tenant_id = ? for update")) {
          lock.setObject(1, tenant.value());
          lock.executeQuery().close();
        }
      }
      for (int index = 0; index < count; index++) {
        TenantAccess access = creator.apply(index);
        String name = "Concorrente " + index;
        results.add(
            pool.submit(() -> {
              start.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
              try {
                create.execute(new CreateProjectCommand(access, name, null));
                return CREATED;
              } catch (ProjectQuotaExceededException refused) {
                return REFUSED;
              } catch (RuntimeException other) {
                return "unexpected " + other;
              }
            }));
      }
      if (holdCounter) {
        awaitLockWaiters(count, "%from public.usage%for update%", results);
        holder.rollback();
      }
      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      return outcomes.stream()
          .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    } finally {
      if (holder != null) {
        holder.rollback();
        holder.close();
      }
      pool.shutdownNow();
    }
  }

  private AuthenticatedIdentity member(TenantId tenant, MembershipRole role) {
    String subject = "corrida-" + role + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static int number(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getInt(1);
      }
    }
  }
}
