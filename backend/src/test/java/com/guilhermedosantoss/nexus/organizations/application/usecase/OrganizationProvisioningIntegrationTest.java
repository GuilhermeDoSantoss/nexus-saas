package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationSlugUnavailableException;
import com.guilhermedosantoss.nexus.organizations.application.port.ProvisioningRequestRegistry;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantProvisioning;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A criação de organizações no banco real, com a role de runtime ({@code ORG-02}).
 *
 * <p>Todo cenário confere o estado gravado, lido como o superusuário do contêiner por fora do
 * Row-Level Security, linha por linha em cada uma das seis tabelas que uma criação grava: a
 * organização, as memberships, os períodos de plano, o contador de uso, os eventos de auditoria e
 * os registros de idempotência. O status HTTP é conferido à parte; aqui a evidência é o banco.
 *
 * <p>A injeção de falhas envolve os adaptadores e casos de uso reais (eles ainda gravam) e lança
 * num passo escolhido, para provar que uma falha naquele ponto não deixa nada para trás.
 */
@IntegrationTest
class OrganizationProvisioningIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";

  @Autowired private CreateOrganizationUseCase createOrganization;
  @Autowired private TenantProvisioning provisioning;
  @Autowired private ProvisioningRequestRegistry requests;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private IdentityRegistry identities;
  @Autowired private JdbcClient runtime;

  /** O passo depois do qual uma falha injetada é lançada. */
  enum FailurePoint {
    AFTER_ORGANIZATION,
    AFTER_OWNER_MEMBERSHIP,
    DURING_PLAN,
    DURING_AUDIT,
    AFTER_ALL_WRITES_BEFORE_COMMIT
  }

  @Test
  void aFirstRequestStoresTheOrganizationItsOwnerFreePlanCounterAuditAndRecord() throws Exception {
    AuthenticatedIdentity alice = register("alice");
    String key = UUID.randomUUID().toString();

    CreatedOrganization created = createOrganization.execute(input(alice, key, "Empresa A"));

    assertThat(created.replayed()).isFalse();
    assertThat(stored(created.id()))
        .containsExactly(
            Map.entry("tenants", List.of("ACTIVE " + created.slug())),
            Map.entry("memberships", List.of(alice.identityId().value() + " OWNER ACTIVE")),
            Map.entry("subscriptions", List.of("FREE ACTIVE open-ended")),
            Map.entry("usage", List.of("0")),
            Map.entry(
                "audit_events",
                List.of(
                    alice.identityId().value()
                        + " organization.provisioned organization "
                        + created.id())),
            Map.entry("provisioning_requests", List.of(alice.identityId().value() + " " + key)));
  }

  /**
   * Depois da confirmação, a organização é alcançada como qualquer outra: pelo resolvedor de
   * acesso.
   */
  @Test
  void theCreatorThenResolvesTheOrganizationAsOwnerAndNobodyElseDoes() {
    AuthenticatedIdentity alice = register("alice");
    AuthenticatedIdentity bob = register("bob");

    CreatedOrganization created =
        createOrganization.execute(input(alice, UUID.randomUUID().toString(), "Empresa A"));

    TenantAccess access = resolver.resolve(alice, created.id());
    assertThat(access.role()).isEqualTo(TenantRole.OWNER);
    assertThat(access.context().tenantId()).isEqualTo(created.id());
    assertThat(catchThrowable(() -> resolver.resolve(bob, created.id())))
        .hasMessageContaining("not found");
  }

  @Test
  void aRepeatWithTheSameKeyAndCommandReturnsTheOriginalAndCreatesNothing() throws Exception {
    AuthenticatedIdentity alice = register("alice");
    String key = UUID.randomUUID().toString();
    CreatedOrganization first = createOrganization.execute(input(alice, key, "Empresa A"));
    Map<String, List<String>> before = stored(first.id());

    // A resposta da primeira chamada se perdeu: o cliente envia exatamente a mesma requisição de
    // novo.
    CreatedOrganization again = createOrganization.execute(input(alice, key, "Empresa A"));

    assertThat(again.id()).isEqualTo(first.id());
    assertThat(again.replayed()).isTrue();
    assertThat(again.name()).isEqualTo(first.name());
    assertThat(again.slug()).isEqualTo(first.slug());
    assertThat(stored(first.id())).isEqualTo(before);
    assertThat(organizationsCreatedBy(alice)).isEqualTo(1);
  }

  @Test
  void theSameKeyWithAnotherCommandIsRefusedAndChangesNothing() throws Exception {
    AuthenticatedIdentity alice = register("alice");
    String key = UUID.randomUUID().toString();
    CreatedOrganization first = createOrganization.execute(input(alice, key, "Empresa A"));
    Map<String, List<String>> before = stored(first.id());

    assertThatThrownBy(() -> createOrganization.execute(input(alice, key, "Empresa B")))
        .isInstanceOf(IdempotencyKeyReusedException.class);

    assertThat(stored(first.id())).isEqualTo(before);
    assertThat(organizationsCreatedBy(alice)).isEqualTo(1);
  }

  /**
   * Uma chave identifica a tentativa de uma pessoa; a chave idêntica de outra pessoa não tem
   * relação.
   */
  @Test
  void twoPeopleWithTheSameKeyCreateTwoIndependentOrganizations() {
    AuthenticatedIdentity alice = register("alice");
    AuthenticatedIdentity bob = register("bob");
    String key = UUID.randomUUID().toString();

    CreatedOrganization ofAlice = createOrganization.execute(input(alice, key, "Empresa A"));
    CreatedOrganization ofBob = createOrganization.execute(input(bob, key, "Empresa B"));

    assertThat(ofBob.id()).isNotEqualTo(ofAlice.id());
    assertThat(ofBob.replayed()).isFalse();
    assertThat(resolver.resolve(bob, ofBob.id()).role()).isEqualTo(TenantRole.OWNER);
    assertThat(catchThrowable(() -> resolver.resolve(bob, ofAlice.id())))
        .hasMessageContaining("not found");
  }

  @Test
  void onePersonCanCreateSeveralOrganizationsWithDifferentKeys() {
    AuthenticatedIdentity alice = register("alice");

    CreatedOrganization first =
        createOrganization.execute(input(alice, UUID.randomUUID().toString(), "Empresa A"));
    CreatedOrganization second =
        createOrganization.execute(input(alice, UUID.randomUUID().toString(), "Empresa A2"));

    assertThat(second.id()).isNotEqualTo(first.id());
    assertThat(organizationsCreatedBy(alice)).isEqualTo(2);
    assertThat(resolver.resolve(alice, second.id()).role()).isEqualTo(TenantRole.OWNER);
  }

  /** Clique duplo, repetições e duas abas de uma vez: uma organização, uma resposta para todos. */
  @Test
  void concurrentRequestsWithTheSameKeyCreateExactlyOneOrganization() throws Exception {
    AuthenticatedIdentity alice = register("alice");
    String key = UUID.randomUUID().toString();
    CreateOrganizationInput same = input(alice, key, "Empresa concorrente");

    List<Object> outcomes = concurrently(8, () -> createOrganization.execute(same));

    Set<TenantId> ids = new HashSet<>();
    int firstExecutions = 0;
    for (Object outcome : outcomes) {
      assertThat(outcome).isInstanceOf(CreatedOrganization.class);
      CreatedOrganization created = (CreatedOrganization) outcome;
      ids.add(created.id());
      firstExecutions += created.replayed() ? 0 : 1;
    }
    assertThat(ids).hasSize(1);
    assertThat(firstExecutions).isEqualTo(1);
    assertThat(organizationsCreatedBy(alice)).isEqualTo(1);
    assertThat(stored(ids.iterator().next()).get("memberships")).hasSize(1);
  }

  /** Sob concorrência, a barreira é o slug único, e não uma conferência antes de inserir. */
  @Test
  void concurrentRequestsForTheSameSlugCreateOneOrganizationAndLeaveNoResidue() throws Exception {
    String slug = "slug-" + UUID.randomUUID().toString().substring(0, 8);
    List<AuthenticatedIdentity> people = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      people.add(register("person" + i));
    }

    List<Object> outcomes =
        concurrently(
            people.size(),
            index ->
                createOrganization.execute(
                    new CreateOrganizationInput(
                        people.get(index), UUID.randomUUID().toString(), "Disputada", slug)));

    long created = outcomes.stream().filter(CreatedOrganization.class::isInstance).count();
    long refused =
        outcomes.stream().filter(OrganizationSlugUnavailableException.class::isInstance).count();
    assertThat(created).isEqualTo(1);
    assertThat(refused).isEqualTo(people.size() - 1);
    assertThat(count("select count(*) from public.tenants where slug = ?", slug)).isEqualTo(1);
    long records = 0;
    for (AuthenticatedIdentity person : people) {
      records += organizationsCreatedBy(person);
    }
    assertThat(records).as("only the winner keeps an idempotency record").isEqualTo(1);
  }

  /**
   * Uma falha em qualquer passo não deixa linha em nenhuma das seis tabelas, inclusive o registro
   * de idempotência, então a mesma chave pode ser enviada de novo e dá certo.
   */
  @ParameterizedTest
  @EnumSource(FailurePoint.class)
  void aFailureAtAnyStepLeavesNothingAndTheSameKeyCanBeRetried(FailurePoint point)
      throws Exception {
    AuthenticatedIdentity alice = register("alice");
    String key = UUID.randomUUID().toString();
    CreateOrganizationInput request = input(alice, key, "Empresa frágil");
    long organizationsBefore = count("select count(*) from public.tenants");

    Throwable failure = catchThrowable(() -> failingAt(point).execute(request));

    assertThat(failure).isInstanceOf(InjectedFailure.class);
    assertThat(count("select count(*) from public.tenants")).isEqualTo(organizationsBefore);
    assertThat(count("select count(*) from public.tenants where slug = ?", request.slug()))
        .isZero();
    assertThat(organizationsCreatedBy(alice)).isZero();
    assertThat(
            count(
                "select count(*) from public.memberships where identity_id = ?",
                alice.identityId().value()))
        .isZero();
    assertThat(
            count(
                "select count(*) from public.audit_events where actor_identity_id = ?",
                alice.identityId().value()))
        .isZero();
    assertThat(orphanEntitlements()).isZero();

    CreatedOrganization retried = createOrganization.execute(request);
    assertThat(retried.replayed()).isFalse();
    assertThat(stored(retried.id()).values()).allSatisfy(rows -> assertThat(rows).hasSize(1));
  }

  /** O contexto de criação serve só para uma organização nova; nunca roda dentro de outra. */
  @Test
  void provisioningInsideAnotherOrganizationsTransactionIsRefused() {
    AuthenticatedIdentity alice = register("alice");
    CreatedOrganization existing =
        createOrganization.execute(input(alice, UUID.randomUUID().toString(), "Empresa A"));
    TenantContext insideExisting = new TenantContext(existing.id(), alice.identityId());

    assertThatThrownBy(() ->
            transactions.run(
                insideExisting,
                () ->
                    createOrganization.execute(
                        input(alice, UUID.randomUUID().toString(), "Aninhada"))))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThat(organizationsCreatedBy(alice)).isEqualTo(1);
  }

  /**
   * ADR-014: a role de runtime não pode ler a tabela de idempotência nem registrar um pedido para
   * uma organização que não seja a da transação dela, e a consulta só responde por uma identidade.
   */
  @Test
  void theIdempotencyRecordsArePrivateToTheirIdentity() throws Exception {
    AuthenticatedIdentity alice = register("alice");
    AuthenticatedIdentity bob = register("bob");
    String key = UUID.randomUUID().toString();
    CreatedOrganization ofAlice = createOrganization.execute(input(alice, key, "Empresa A"));

    Throwable read =
        catchThrowable(
            () -> runtime.sql("select * from public.provisioning_requests").query().listOfRows());
    assertThat(sqlState(read)).isEqualTo(INSUFFICIENT_PRIVILEGE);

    Throwable foreign =
        catchThrowable(() ->
            provisioning.inNewTenant(
                bob,
                context ->
                    runtime
                        .sql(
                            "insert into public.provisioning_requests (identity_id,"
                                + " operation, idempotency_key, payload_hash, organization_id)"
                                + " values (:identity, 'organization.create', :key, :hash,"
                                + " :organization)")
                        .param("identity", bob.identityId().value())
                        .param("key", UUID.randomUUID().toString())
                        .param("hash", "0".repeat(64))
                        .param("organization", ofAlice.id().value())
                        .update()));
    assertThat(sqlState(foreign)).isEqualTo(INSUFFICIENT_PRIVILEGE);

    assertThat(
            runtime
                .sql("select count(*) from lookup.provisioning_result(:identity, :operation, :key)")
                .param("identity", bob.identityId().value())
                .param("operation", "organization.create")
                .param("key", key)
                .query(Long.class)
                .single())
        .as("bob asking with alice's key learns nothing")
        .isZero();
    assertThat(
            runtime
                .sql(
                    "select organization_id from"
                        + " lookup.provisioning_result(:identity, :operation, :key)")
                .param("identity", alice.identityId().value())
                .param("operation", "organization.create")
                .param("key", key)
                .query(UUID.class)
                .single())
        .isEqualTo(ofAlice.id().value());
  }

  private CreateOrganizationUseCase failingAt(FailurePoint point) {
    OrganizationRepository failingOrganizations =
        new OrganizationRepository() {
          @Override
          public void add(
              com.guilhermedosantoss.nexus.organizations.domain.organization.Organization
                  organization) {
            organizations.add(organization);
            failIf(point == FailurePoint.AFTER_ORGANIZATION);
          }

          @Override
          public java.util.Optional<
                  com.guilhermedosantoss.nexus.organizations.domain.organization.Organization>
              findById(TenantId id) {
            return organizations.findById(id);
          }

          @Override
          public java.util.OptionalLong rename(
              TenantId id,
              com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName name,
              long expectedVersion) {
            throw new AssertionError("provisioning never renames an organization");
          }
        };
    MembershipRepository failingMemberships =
        new MembershipRepository() {
          @Override
          public void add(
              com.guilhermedosantoss.nexus.organizations.domain.membership.Membership membership) {
            memberships.add(membership);
            failIf(point == FailurePoint.AFTER_OWNER_MEMBERSHIP);
          }

          @Override
          public java.util.Optional<
                  com.guilhermedosantoss.nexus.organizations.domain.membership.Membership>
              find(TenantId tenantId, IdentityId identityId) {
            return memberships.find(tenantId, identityId);
          }

          @Override
          public com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships
              lockForAdministration(TenantId tenantId, IdentityId actor, IdentityId target) {
            throw new AssertionError("provisioning never locks memberships");
          }

          @Override
          public void update(
              com.guilhermedosantoss.nexus.organizations.domain.membership.Membership membership) {
            throw new AssertionError("provisioning never updates a membership");
          }
        };
    StartFreePlanUseCase failingPlan =
        context -> {
          startFreePlan.execute(context);
          failIf(point == FailurePoint.DURING_PLAN);
        };
    RecordAuditEventUseCase failingAudit =
        record -> {
          failIf(point == FailurePoint.DURING_AUDIT);
          audit.execute(record);
          failIf(point == FailurePoint.AFTER_ALL_WRITES_BEFORE_COMMIT);
        };
    return new DefaultCreateOrganizationUseCase(
        provisioning,
        requests,
        failingOrganizations,
        failingMemberships,
        failingPlan,
        failingAudit);
  }

  private static void failIf(boolean condition) {
    if (condition) {
      throw new InjectedFailure();
    }
  }

  private static final class InjectedFailure extends RuntimeException {
    private static final long serialVersionUID = 1L;

    InjectedFailure() {
      super("injected failure");
    }
  }

  private static CreateOrganizationInput input(
      AuthenticatedIdentity creator, String key, String name) {
    return new CreateOrganizationInput(
        creator,
        key,
        name,
        "org-"
            + UUID.nameUUIDFromBytes((creator + key + name).getBytes())
                .toString()
                .substring(0, 18));
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  /**
   * As linhas da organização em cada uma das seis tabelas que uma criação grava, numa ordem fixa.
   */
  private static Map<String, List<String>> stored(TenantId organization) throws SQLException {
    UUID id = organization.value();
    Map<String, List<String>> rows = new LinkedHashMap<>();
    rows.put("tenants", rows("select status || ' ' || slug from public.tenants where id = ?", id));
    rows.put(
        "memberships",
        rows(
            "select identity_id || ' ' || role || ' ' || status from public.memberships"
                + " where tenant_id = ?",
            id));
    rows.put(
        "subscriptions",
        rows(
            "select plan_code || ' ' || status || ' '"
                + " || case when ends_at is null then 'open-ended' else 'bounded' end"
                + " from public.subscriptions where tenant_id = ?",
            id));
    rows.put(
        "usage", rows("select active_projects::text from public.usage where tenant_id = ?", id));
    rows.put(
        "audit_events",
        rows(
            "select actor_identity_id || ' ' || action || ' ' || resource_type || ' '"
                + " || resource_id from public.audit_events where tenant_id = ?",
            id));
    rows.put(
        "provisioning_requests",
        rows(
            "select identity_id || ' ' || idempotency_key from public.provisioning_requests"
                + " where organization_id = ?",
            id));
    return rows;
  }

  private static long organizationsCreatedBy(AuthenticatedIdentity person) {
    try {
      return count(
          "select count(*) from public.provisioning_requests where identity_id = ?",
          person.identityId().value());
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Períodos de plano ou contadores sem organização: o que uma criação parcial deixaria. */
  private static long orphanEntitlements() throws SQLException {
    return count(
            "select count(*) from public.subscriptions s"
                + " where not exists (select 1 from public.tenants t where t.id = s.tenant_id)")
        + count(
            "select count(*) from public.usage u"
                + " where not exists (select 1 from public.tenants t where t.id = u.tenant_id)");
  }

  private static List<String> rows(String sql, Object parameter) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, parameter);
      try (ResultSet result = statement.executeQuery()) {
        List<String> values = new ArrayList<>();
        while (result.next()) {
          values.add(result.getString(1));
        }
        return values;
      }
    }
  }

  private static long count(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int i = 0; i < parameters.length; i++) {
        statement.setObject(i + 1, parameters[i]);
      }
      try (ResultSet result = statement.executeQuery()) {
        result.next();
        return result.getLong(1);
      }
    }
  }

  private static List<Object> concurrently(int threads, Callable<Object> work) throws Exception {
    return concurrently(threads, index -> work.call());
  }

  /** Inicia {@code threads} chamadas no mesmo instante; cada desfecho é um resultado ou a falha. */
  private static List<Object> concurrently(int threads, IndexedWork work) throws Exception {
    CyclicBarrier start = new CyclicBarrier(threads);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Object>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        int index = i;
        futures.add(
            pool.submit(() -> {
              start.await(10, TimeUnit.SECONDS);
              try {
                return work.call(index);
              } catch (RuntimeException failure) {
                return failure;
              }
            }));
      }
      List<Object> outcomes = new ArrayList<>();
      for (Future<Object> future : futures) {
        outcomes.add(future.get(60, TimeUnit.SECONDS));
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }

  @FunctionalInterface
  private interface IndexedWork {
    Object call(int index) throws Exception;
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
