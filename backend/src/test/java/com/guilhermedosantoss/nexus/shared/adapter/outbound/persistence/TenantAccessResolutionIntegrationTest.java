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
 * The tenant access resolver against the real lookup functions, tables and policies of PostgreSQL,
 * as the runtime role ({@code ISO-06}).
 *
 * <p>Scenario, rebuilt for every test with fresh identifiers:
 *
 * <ul>
 *   <li>organizations A, B, C, D and S (S suspended);
 *   <li>person 1: OWNER of A, MEMBER of B, ADMIN of C revoked, nothing in D, MEMBER of S;
 *   <li>person 2: OWNER of B, nothing in A;
 *   <li>person 3: registered, without any membership.
 * </ul>
 *
 * <p>Two wirings are used. The application's own resolver bean shows what the running application
 * decides. A second resolver, transaction runner and lookup built on a pool of exactly one runtime
 * connection shows what happens on one physical connection: lookups and tenant transactions share
 * it, so any tenant or identity left behind by one operation would be visible to the next.
 *
 * <p>Every refusal is paired with a grant for the same person or organization in the same test, so
 * a resolver that refused everything could not pass.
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

  // ------------------------------------------------------------------ legitimate access

  @Test
  void theOwnerOfAResolvesAWithTheOwnerRole() {
    TenantAccess access = resolver.resolve(person1, organizationA);

    assertThat(access.context().tenantId()).isEqualTo(organizationA);
    assertThat(access.context().identityId()).isEqualTo(person1.identityId());
    assertThat(access.role()).isEqualTo(TenantRole.OWNER);
  }

  /** B has two members with different roles; each resolves to its own identity and role. */
  @Test
  void bothMembersOfBResolveBWithTheirOwnRoles() {
    TenantAccess member = resolver.resolve(person1, organizationB);
    TenantAccess owner = resolver.resolve(person2, organizationB);

    assertThat(member.role()).isEqualTo(TenantRole.MEMBER);
    assertThat(member.context().identityId()).isEqualTo(person1.identityId());
    assertThat(owner.role()).isEqualTo(TenantRole.OWNER);
    assertThat(owner.context().identityId()).isEqualTo(person2.identityId());
  }

  // ------------------------------------------------------------------ refusals

  @Test
  void aRevokedMembershipResolvesNothingWhileTheSamePersonsActiveOnesStillDo() {
    assertThatThrownBy(() -> resolver.resolve(person1, organizationC))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(resolver.resolve(person1, organizationA).role()).isEqualTo(TenantRole.OWNER);
  }

  /** A revocation committed after a successful resolution is honoured by the next resolution. */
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
   * No membership, an organization of somebody else, an organization that does not exist and a
   * person without any membership all receive the same answer.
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

  /** A principal the platform never registered resolves nothing, even for a real organization. */
  @Test
  void anUnregisteredPrincipalResolvesNothing() {
    AuthenticatedIdentity stranger =
        new AuthenticatedIdentity(
            new IdentityId(UUID.randomUUID()), ISSUER, "never-registered-" + UUID.randomUUID());

    assertThatThrownBy(() -> resolver.resolve(stranger, organizationA))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** The issuer is part of the principal: the same subject at another issuer is someone else. */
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
   * A session that claims another person's identity cannot borrow their membership: the identity is
   * read from the store by issuer and subject, and the difference fails.
   */
  @Test
  void aSessionIdentityThatDoesNotMatchTheStoredOneIsRefused() {
    AuthenticatedIdentity mixed =
        new AuthenticatedIdentity(person2.identityId(), ISSUER, person1.subject());

    assertThatThrownBy(() -> resolver.resolve(mixed, organizationA))
        .isInstanceOf(IllegalStateException.class);
  }

  // ------------------------------------------------------------------ suspended organization

  @Test
  void anActiveMemberOfASuspendedOrganizationReceivesTheSuspensionWhileOthersReceiveNotFound() {
    assertThatThrownBy(() -> resolver.resolve(person1, suspendedOrganization))
        .isInstanceOf(TenantSuspendedException.class);
    assertThatThrownBy(() -> resolver.resolve(person2, suspendedOrganization))
        .as("a non-member learns nothing about the suspension")
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** Suspension and reactivation are both read at the moment of each resolution. */
  @Test
  void suspensionAndReactivationTakeEffectOnTheNextResolution() throws Exception {
    assertThat(resolver.resolve(person2, organizationB).role()).isEqualTo(TenantRole.OWNER);

    TenantAccessScenario.suspend(organizationB);
    assertThatThrownBy(() -> resolver.resolve(person2, organizationB))
        .isInstanceOf(TenantSuspendedException.class);

    TenantAccessScenario.reactivate(organizationB);
    assertThat(resolver.resolve(person2, organizationB).role()).isEqualTo(TenantRole.OWNER);
  }

  // ------------------------------------------------------------------ one physical connection

  /**
   * A, then B, then A again, each resolved and then used in a tenant transaction, all on one
   * connection: each transaction sees only its own organization, and between operations the
   * connection carries no tenant.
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

  /** Two people alternating on one connection never see each other's identity or organization. */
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

  /** A refusal, then a failed operation rolled back, then a legitimate one, on one connection. */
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

  // ------------------------------------------------------------------ concurrency

  /**
   * Four workers released together, repeatedly: person 1 in A and in B, person 2 in B, and person 2
   * asking for A. Each legitimate worker reads only its own organization through the application
   * pool; the refused one is refused every time.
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

  // ------------------------------------------------------------------ dependency failure

  /**
   * With the database unreachable, resolution fails with the data access failure the edge turns
   * into 503: never a context, and never a "not found" that would read as a lost membership.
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

  // ------------------------------------------------------------------ helpers

  /** What one worker observed that it should not have; empty when everything was right. */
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

  /** The tenant setting of the single connection, read outside any tenant transaction. */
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

  /** A pool pointing at a local port where nothing listens; it fails fast instead of hanging. */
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
