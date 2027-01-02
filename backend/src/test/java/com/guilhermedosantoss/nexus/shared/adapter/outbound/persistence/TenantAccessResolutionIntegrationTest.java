package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultTenantAccessResolver;
import com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence.MembershipLookups;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * O resolvedor de acesso à organização contra as funções de consulta, tabelas e políticas reais do
 * PostgreSQL, como a role de runtime ({@code ISO-06}).
 *
 * <p>Cenário, refeito a cada teste com identificadores novos:
 *
 * <ul>
 *   <li>organizações A, B, C, D e S (S suspensa);
 *   <li>pessoa 1: OWNER de A, MEMBER de B, ADMIN de C com a membership revogada, nada em D, MEMBER
 *       de S;
 *   <li>pessoa 2: OWNER de B, nada em A;
 *   <li>pessoa 3: registrada, sem membership nenhuma.
 * </ul>
 *
 * <p>São usadas duas montagens. O bean do resolvedor da própria aplicação mostra o que a aplicação
 * em execução decide. Um segundo resolvedor, com executor de transações e consulta montados sobre
 * um pool de exatamente uma conexão de runtime, mostra o que acontece numa conexão física só:
 * consultas e transações de tenant a dividem, então qualquer organização ou identidade deixada para
 * trás por uma operação seria visível para a seguinte.
 *
 * <p>Toda recusa anda com uma concessão para a mesma pessoa ou organização no mesmo teste, então um
 * resolvedor que recusasse tudo não passaria.
 */
@IntegrationTest
class TenantAccessResolutionIntegrationTest {

  private static final String ISSUER = TestIdentityProvider.ISSUER;

  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspendedOrganization;
  private AuthenticatedIdentity person1;
  private AuthenticatedIdentity person2;
  private AuthenticatedIdentity person3;

  private HikariDataSource singleConnection;
  private TenantAccessResolver singleConnectionResolver;
  private JdbcTenantTransactionRunner singleConnectionTransactions;
  private JdbcClient singleConnectionJdbc;

  @BeforeEach
  void buildTheScenario() throws Exception {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Organização A");
    organizationB = scenario.organization("Organização B");
    organizationC = scenario.organization("Organização C");
    organizationD = scenario.organization("Organização D");
    suspendedOrganization = scenario.organization("Organização suspensa");
    person1 = register("person-1");
    person2 = register("person-2");
    person3 = register("person-3");

    scenario.grant(organizationA, person1.identityId(), MembershipRole.OWNER);
    scenario.grant(organizationB, person1.identityId(), MembershipRole.MEMBER);
    scenario.grant(organizationC, person1.identityId(), MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, person1.identityId());
    scenario.grant(suspendedOrganization, person1.identityId(), MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspendedOrganization);
    scenario.grant(organizationB, person2.identityId(), MembershipRole.OWNER);

    singleConnection = TenantIsolationProbe.runtimePool("tenant-access-single", 1);
    singleConnectionResolver =
        new DefaultTenantAccessResolver(
            new DefaultFindActiveMembershipUseCase(MembershipLookups.on(singleConnection)));
    singleConnectionTransactions =
        new JdbcTenantTransactionRunner(
            new JdbcTransactionManager(singleConnection), singleConnection);
    singleConnectionJdbc = JdbcClient.create(singleConnection);
  }

  @AfterEach
  void closeThePool() {
    singleConnection.close();
  }

  // ------------------------------------------------------------------------------- acesso legítimo

  @Test
  void theOwnerOfAResolvesAWithTheOwnerRole() {
    TenantAccess access = resolver.resolve(person1, organizationA);

    assertThat(access.context().tenantId()).isEqualTo(organizationA);
    assertThat(access.context().identityId()).isEqualTo(person1.identityId());
    assertThat(access.role()).isEqualTo(TenantRole.OWNER);
  }

  /**
   * B tem dois membros com papéis diferentes; cada um é resolvido para a própria identidade e o
   * próprio papel.
   */
  @Test
  void bothMembersOfBResolveBWithTheirOwnRoles() {
    TenantAccess member = resolver.resolve(person1, organizationB);
    TenantAccess owner = resolver.resolve(person2, organizationB);

    assertThat(member.role()).isEqualTo(TenantRole.MEMBER);
    assertThat(member.context().identityId()).isEqualTo(person1.identityId());
    assertThat(owner.role()).isEqualTo(TenantRole.OWNER);
    assertThat(owner.context().identityId()).isEqualTo(person2.identityId());
  }

  // --------------------------------------------------------------------------------------- recusas

  @Test
  void aRevokedMembershipResolvesNothingWhileTheSamePersonsActiveOnesStillDo() {
    assertThatThrownBy(() -> resolver.resolve(person1, organizationC))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(resolver.resolve(person1, organizationA).role()).isEqualTo(TenantRole.OWNER);
  }

  /**
   * Uma revogação confirmada depois de uma resolução que deu certo já vale na resolução seguinte.
   */
  @Test
  void aRevocationTakesEffectOnTheNextResolution() throws Exception {
    assertThat(resolver.resolve(person1, organizationA).role()).isEqualTo(TenantRole.OWNER);

    TenantAccessScenario.revoke(organizationA, person1.identityId());

    assertThatThrownBy(() -> resolver.resolve(person1, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(resolver.resolve(person1, organizationB).role())
        .as("only the revoked organization is lost")
        .isEqualTo(TenantRole.MEMBER);
  }

  /**
   * Sem membership, uma organização de outra pessoa, uma organização que não existe e uma pessoa
   * sem membership nenhuma recebem todos a mesma resposta.
   */
  @Test
  void everyMissingLinkIsTheSameNotFound() {
    List<Throwable> refusals =
        List.of(
            catchThrowable(() -> resolver.resolve(person1, organizationD)),
            catchThrowable(() -> resolver.resolve(person2, organizationA)),
            catchThrowable(() -> resolver.resolve(person1, new TenantId(UUID.randomUUID()))),
            catchThrowable(() -> resolver.resolve(person3, organizationA)),
            catchThrowable(() -> resolver.resolve(person3, organizationB)));

    assertThat(refusals)
        .allSatisfy(refusal ->
            assertThat(refusal)
                .isInstanceOf(TenantNotFoundException.class)
                .hasMessage("The organization was not found."));
    assertThat(resolver.resolve(person2, organizationB).role()).isEqualTo(TenantRole.OWNER);
  }

  /**
   * Um principal que a plataforma nunca registrou não resolve nada, nem para uma organização real.
   */
  @Test
  void anUnregisteredPrincipalResolvesNothing() {
    AuthenticatedIdentity stranger =
        new AuthenticatedIdentity(
            new IdentityId(UUID.randomUUID()), ISSUER, "never-registered-" + UUID.randomUUID());

    assertThatThrownBy(() -> resolver.resolve(stranger, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** O issuer é parte do principal: o mesmo subject em outro issuer é outra pessoa. */
  @Test
  void theSameSubjectAtAnotherIssuerResolvesNothing() {
    AuthenticatedIdentity impostor =
        new AuthenticatedIdentity(
            person1.identityId(),
            "https://other-issuer.test.invalid/realms/nexus",
            person1.subject());

    assertThatThrownBy(() -> resolver.resolve(impostor, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /**
   * Uma sessão que afirma a identidade de outra pessoa não consegue pegar emprestada a membership
   * dela: a identidade é lida do banco por issuer e subject, e a diferença falha.
   */
  @Test
  void aSessionIdentityThatDoesNotMatchTheStoredOneIsRefused() {
    AuthenticatedIdentity mixed =
        new AuthenticatedIdentity(person2.identityId(), ISSUER, person1.subject());

    assertThatThrownBy(() -> resolver.resolve(mixed, organizationA))
        .isInstanceOf(IllegalStateException.class);
  }

  // -------------------------------------------------------------------------- organização suspensa

  @Test
  void anActiveMemberOfASuspendedOrganizationReceivesTheSuspensionWhileOthersReceiveNotFound() {
    assertThatThrownBy(() -> resolver.resolve(person1, suspendedOrganization))
        .isInstanceOf(TenantSuspendedException.class);
    assertThatThrownBy(() -> resolver.resolve(person2, suspendedOrganization))
        .as("a non-member learns nothing about the suspension")
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** Suspensão e reativação são lidas no momento de cada resolução. */
  @Test
  void suspensionAndReactivationTakeEffectOnTheNextResolution() throws Exception {
    assertThat(resolver.resolve(person2, organizationB).role()).isEqualTo(TenantRole.OWNER);

    TenantAccessScenario.suspend(organizationB);
    assertThatThrownBy(() -> resolver.resolve(person2, organizationB))
        .isInstanceOf(TenantSuspendedException.class);

    TenantAccessScenario.reactivate(organizationB);
    assertThat(resolver.resolve(person2, organizationB).role()).isEqualTo(TenantRole.OWNER);
  }

  // ---------------------------------------------------------------------------- uma conexão física

  /**
   * A, depois B, depois A de novo, cada uma resolvida e em seguida usada numa transação de tenant,
   * tudo numa conexão só: cada transação vê só a própria organização, e entre uma operação e outra
   * a conexão não leva organização nenhuma.
   */
  @Test
  void switchingFromAToBAndBackOnOneConnectionLeavesNothingBehind() {
    for (TenantId tenant : List.of(organizationA, organizationB, organizationA)) {
      TenantAccess access = singleConnectionResolver.resolve(person1, tenant);

      List<UUID> visible =
          singleConnectionTransactions.read(
              access.context(),
              () ->
                  singleConnectionJdbc
                      .sql("select id from public.tenants")
                      .query(UUID.class)
                      .list());

      assertThat(visible).containsExactly(tenant.value());
      assertThat(boundTenantOutsideTransactions()).isEmpty();
    }
  }

  /**
   * Duas pessoas que se alternam numa conexão nunca veem a identidade nem a organização uma da
   * outra.
   */
  @Test
  void alternatingIdentitiesOnOneConnectionNeverMix() {
    TenantAccess first = singleConnectionResolver.resolve(person1, organizationA);
    TenantAccess second = singleConnectionResolver.resolve(person2, organizationB);
    TenantAccess third = singleConnectionResolver.resolve(person1, organizationB);

    assertThat(first.context().identityId()).isEqualTo(person1.identityId());
    assertThat(second.context().identityId()).isEqualTo(person2.identityId());
    assertThat(third.context().identityId()).isEqualTo(person1.identityId());
    assertThat(third.role()).isEqualTo(TenantRole.MEMBER);
    assertThatThrownBy(() -> singleConnectionResolver.resolve(person2, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /**
   * Uma recusa, depois uma operação que falha e é desfeita, depois uma legítima, numa conexão só.
   */
  @Test
  void aRefusalAndARolledBackOperationLeaveTheConnectionCleanForTheNextLegitimateOne() {
    assertThatThrownBy(() -> singleConnectionResolver.resolve(person2, organizationA))
        .isInstanceOf(TenantNotFoundException.class);

    TenantAccess ownerOfA = singleConnectionResolver.resolve(person1, organizationA);
    RuntimeException failure = new IllegalStateException("operation failed");
    assertThatThrownBy(() ->
            singleConnectionTransactions.run(
                ownerOfA.context(),
                () -> {
                  throw failure;
                }))
        .isSameAs(failure);
    assertThat(boundTenantOutsideTransactions()).isEmpty();

    TenantAccess ownerOfB = singleConnectionResolver.resolve(person2, organizationB);
    List<UUID> visible =
        singleConnectionTransactions.read(
            ownerOfB.context(),
            () ->
                singleConnectionJdbc.sql("select id from public.tenants").query(UUID.class).list());
    assertThat(visible).containsExactly(organizationB.value());
  }

  // ---------------------------------------------------------------------------------- concorrência

  /**
   * Quatro tarefas soltas juntas, várias vezes: pessoa 1 em A e em B, pessoa 2 em B e pessoa 2
   * pedindo A. Cada uma das legítimas lê só a própria organização pelo pool da aplicação; a
   * recusada é recusada todas as vezes.
   */
  @Test
  void concurrentResolutionsForDifferentOrganizationsStayApart() throws Exception {
    record Request(AuthenticatedIdentity person, TenantId tenant, TenantRole expectedRole) {}
    List<Request> requests =
        List.of(
            new Request(person1, organizationA, TenantRole.OWNER),
            new Request(person1, organizationB, TenantRole.MEMBER),
            new Request(person2, organizationB, TenantRole.OWNER),
            new Request(person2, organizationA, null));
    int rounds = 25;
    CyclicBarrier start = new CyclicBarrier(requests.size());
    ExecutorService workers = Executors.newFixedThreadPool(requests.size());
    try {
      List<Future<List<String>>> futures = new ArrayList<>();
      for (Request request : requests) {
        futures.add(
            workers.submit(() -> {
              List<String> problems = new ArrayList<>();
              for (int round = 0; round < rounds; round++) {
                start.await(10, TimeUnit.SECONDS);
                problems.addAll(check(request.person(), request.tenant(), request.expectedRole()));
              }
              return problems;
            }));
      }
      for (Future<List<String>> future : futures) {
        assertThat(future.get(120, TimeUnit.SECONDS)).isEmpty();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  // -------------------------------------------------------------------------- falha da dependência

  /**
   * Com o banco fora de alcance, a resolução falha com a falha de acesso a dados que a borda
   * transforma em 503: nunca um contexto, e nunca um "não encontrado" que se leria como uma
   * membership perdida.
   */
  @Test
  void anUnreachableDatabaseFailsTheResolutionWithoutGrantingOrDenyingAccess() throws Exception {
    try (HikariDataSource unreachable = poolOnAClosedPort()) {
      TenantAccessResolver offline =
          new DefaultTenantAccessResolver(
              new DefaultFindActiveMembershipUseCase(MembershipLookups.on(unreachable)));

      Throwable failure = catchThrowable(() -> offline.resolve(person1, organizationA));

      assertThat(failure)
          .isInstanceOf(DataAccessResourceFailureException.class)
          .isNotInstanceOf(TenantNotFoundException.class);
    }
    assertThat(resolver.resolve(person1, organizationA).role())
        .as("the healthy database still answers")
        .isEqualTo(TenantRole.OWNER);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  /** O que uma tarefa observou e não deveria; vazio quando tudo estava certo. */
  private List<String> check(AuthenticatedIdentity person, TenantId tenant, TenantRole expected) {
    List<String> problems = new ArrayList<>();
    if (expected == null) {
      Throwable refusal = catchThrowable(() -> resolver.resolve(person, tenant));
      if (!(refusal instanceof TenantNotFoundException)) {
        problems.add("expected a refusal for " + tenant + " but got " + refusal);
      }
      return problems;
    }
    TenantAccess access = resolver.resolve(person, tenant);
    if (access.role() != expected || !access.context().identityId().equals(person.identityId())) {
      problems.add("wrong access for " + tenant + ": " + access);
    }
    List<TenantId> visible =
        transactions.read(
            access.context(),
            () -> organizations.findById(tenant).map(found -> found.id()).stream().toList());
    if (!visible.equals(List.of(tenant))) {
      problems.add("organization " + tenant + " read as " + visible);
    }
    return problems;
  }

  /** A organização definida na conexão única, lida fora de qualquer transação de tenant. */
  private String boundTenantOutsideTransactions() {
    return singleConnectionJdbc
        .sql("select coalesce(current_setting('app.tenant_id', true), '')")
        .query(String.class)
        .single();
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity = identities.register(new ExternalIdentity(ISSUER, subject)).identityId();
    return new AuthenticatedIdentity(identity, ISSUER, subject);
  }

  /**
   * Um pool apontado para uma porta local em que nada escuta; falha depressa em vez de ficar
   * pendurado.
   */
  private static HikariDataSource poolOnAClosedPort() throws Exception {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    HikariConfig config = new HikariConfig();
    config.setPoolName("tenant-access-unreachable");
    config.setJdbcUrl("jdbc:postgresql://127.0.0.1:" + port + "/nexus");
    config.setUsername("nexus_app");
    config.setPassword("unused");
    config.setMaximumPoolSize(1);
    config.setMinimumIdle(0);
    config.setInitializationFailTimeout(-1);
    config.setConnectionTimeout(1_000);
    return new HikariDataSource(config);
  }
}
