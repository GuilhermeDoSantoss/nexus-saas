package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * As organizações da pessoa ({@code ORG-03}) no PostgreSQL, como a role de runtime, pela consulta,
 * pelo resolvedor, pela guarda de permissões, pelo executor de transações e pela trilha de
 * auditoria reais.
 *
 * <p>A preparação é o exemplo do requisito: Guilherme é OWNER de A, MANAGER de B e MEMBER de C, foi
 * removido de D e é membro de E, suspensa. Toda conferência do que foi gravado é lida de volta como
 * o superusuário, das tabelas.
 */
@IntegrationTest
class OrganizationWorkspaceIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

  @Autowired private ListMyOrganizationsUseCase listMine;
  @Autowired private GetOrganizationUseCase get;
  @Autowired private UpdateOrganizationSettingsUseCase update;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private JdbcClient runtime;

  private TenantAccessScenario scenario;
  private AuthenticatedIdentity guilherme;
  private AuthenticatedIdentity outsider;
  private TenantId a;
  private TenantId b;
  private TenantId c;
  private TenantId d;
  private TenantId e;

  @BeforeEach
  void guilhermeInFiveOrganizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    guilherme = register("guilherme");
    outsider = register("outsider");
    a = scenario.organization("Empresa A");
    b = scenario.organization("Empresa B");
    c = scenario.organization("Empresa C");
    d = scenario.organization("Empresa D");
    e = scenario.organization("Empresa E");
    scenario.grant(a, guilherme.identityId(), MembershipRole.OWNER);
    scenario.grant(b, guilherme.identityId(), MembershipRole.MANAGER);
    scenario.grant(c, guilherme.identityId(), MembershipRole.MEMBER);
    scenario.grant(d, guilherme.identityId(), MembershipRole.ADMIN);
    scenario.grant(e, guilherme.identityId(), MembershipRole.VIEWER);
    TenantAccessScenario.revoke(d, guilherme.identityId());
    TenantAccessScenario.suspend(e);
    scenario.grant(b, outsider.identityId(), MembershipRole.OWNER);
  }

  // --------------------------------------------------------------------------------------- a lista

  /**
   * Cenários 2 a 6: memberships ativas, cada uma com o próprio papel; a revogada ausente; a
   * suspensa aparece.
   */
  @Test
  void theListShowsEachActiveMembershipWithItsRoleAndTheSuspendedOneWithItsStatus() {
    List<MyOrganization> mine = listMine.execute(guilherme);

    assertThat(mine).extracting(MyOrganization::id).containsExactlyInAnyOrder(a, b, c, e);
    assertThat(mine).extracting(MyOrganization::slug).isSorted();
    assertThat(role(mine, a)).isEqualTo(TenantRole.OWNER);
    assertThat(role(mine, b)).isEqualTo(TenantRole.MANAGER);
    assertThat(role(mine, c)).isEqualTo(TenantRole.MEMBER);
    assertThat(mine)
        .filteredOn(organization -> organization.id().equals(e))
        .singleElement()
        .satisfies(organization -> {
          assertThat(organization.status()).isEqualTo(OrganizationStatus.SUSPENDED);
          assertThat(organization.role()).isEqualTo(TenantRole.VIEWER);
        });
    assertThat(mine)
        .filteredOn(organization -> organization.id().equals(a))
        .singleElement()
        .satisfies(organization -> assertThat(organization.name()).startsWith("Empresa A"));
  }

  /** Cenário 1, e a mesma consulta nunca revela as organizações de outra pessoa. */
  @Test
  void aPersonWithoutOrganizationsGetsAnEmptyListAndNobodySeesAnotherPersonsList() {
    AuthenticatedIdentity newcomer = register("newcomer");

    assertThat(listMine.execute(newcomer)).isEmpty();
    assertThat(listMine.execute(outsider)).extracting(MyOrganization::id).containsExactly(b);
    assertThat(
            listMine.execute(
                new AuthenticatedIdentity(
                    guilherme.identityId(), TestIdentityProvider.ISSUER, "someone-else")))
        .as("the lookup goes by issuer and subject, not by the identifier carried along")
        .isEmpty();
  }

  /** A role de runtime só chega aos nomes pela consulta, nunca lendo as tabelas. */
  @Test
  void theRuntimeRoleCannotListOrganizationsWithoutTheLookup() {
    assertThat(runtime.sql("select count(*) from public.tenants").query(Long.class).single())
        .isZero();
    assertThat(runtime.sql("select count(*) from public.memberships").query(Long.class).single())
        .isZero();
  }

  // --------------------------------------------------------------------------------------- leitura

  /** Cenários 4, 6 a 9: o papel é por organização; revogada, desconhecida e alheia são 404. */
  @Test
  void eachOrganizationIsReadWithItsOwnRoleAndNothingElseIsReachable() {
    assertThat(get.execute(resolver.resolve(guilherme, a)).role()).isEqualTo(TenantRole.OWNER);
    assertThat(get.execute(resolver.resolve(guilherme, b)).role()).isEqualTo(TenantRole.MANAGER);
    assertThat(get.execute(resolver.resolve(guilherme, c)).role()).isEqualTo(TenantRole.MEMBER);

    assertThatThrownBy(() -> resolver.resolve(guilherme, d))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(guilherme, e))
        .isInstanceOf(TenantSuspendedException.class);
    assertThatThrownBy(() -> resolver.resolve(guilherme, new TenantId(UUID.randomUUID())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> resolver.resolve(outsider, a))
        .isInstanceOf(TenantNotFoundException.class);
  }

  // --------------------------------------------------------------------------------- configurações

  @Test
  void theOwnerRenamesAndTheStoreAndTheTrailAgree() throws SQLException {
    OrganizationDetails before = get.execute(resolver.resolve(guilherme, a));

    OrganizationDetails after =
        update.execute(command(guilherme, a, "  Empresa   A Renomeada ", before.version()));

    assertThat(after.name()).isEqualTo("Empresa A Renomeada");
    assertThat(after.version()).isEqualTo(before.version() + 1);
    assertThat(stored(a)).isEqualTo("Empresa A Renomeada " + (before.version() + 1));
    assertThat(
            text(
                "select actor_identity_id || ' ' || resource_type || ' ' || resource_id"
                    + " from public.audit_events where tenant_id = ? and action = 'organization.renamed'",
                a.value()))
        .containsExactly(guilherme.identityId() + " organization " + a);
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed' and resource_id like '%Renomeada%'",
                a.value()))
        .as("the name never enters the trail")
        .containsExactly("0");
  }

  /** Cenários 11 a 13: MANAGER e MEMBER são recusados; a linha gravada não se mexe. */
  @Test
  void otherRolesAreRefusedAndNothingIsStored() throws SQLException {
    String beforeB = stored(b);
    String beforeC = stored(c);

    assertThatThrownBy(() -> update.execute(command(guilherme, b, "Tomada", 0)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> update.execute(command(guilherme, c, "Tomada", 0)))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(stored(b)).isEqualTo(beforeB);
    assertThat(stored(c)).isEqualTo(beforeC);
  }

  @Test
  void anOlderVersionIsRefusedAndWritesNothing() throws SQLException {
    update.execute(command(guilherme, a, "Primeira", 0));

    assertThatThrownBy(() -> update.execute(command(guilherme, a, "Segunda", 0)))
        .isInstanceOf(StaleOrganizationVersionException.class);
    assertThat(stored(a)).isEqualTo("Primeira 1");
  }

  /**
   * {@code API-04}, muitos escritores: dez mudanças a partir da versão 0 partem juntas de uma
   * barreira, cada uma na própria transação e conexão. A comparação da versão dentro do comando de
   * atualização deixa exatamente uma confirmar; as outras nove são precondições que falharam e não
   * gravam nada. A trilha tem exatamente a única mudança confirmada, e um cliente que lê a versão
   * nova a muda normalmente.
   */
  @Test
  void tenChangesFromTheSameVersionConfirmExactlyOneAndTheNextReaderContinues() throws Exception {
    int writers = 10;
    CyclicBarrier start = new CyclicBarrier(writers);
    ExecutorService pool = Executors.newFixedThreadPool(writers);
    List<Future<Throwable>> outcomes = new ArrayList<>();
    try {
      for (int index = 0; index < writers; index++) {
        String name = "Concorrente " + index;
        outcomes.add(
            pool.submit(() -> {
              start.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
              try {
                update.execute(command(guilherme, a, name, 0));
                return null;
              } catch (RuntimeException refused) {
                return refused;
              }
            }));
      }
      List<Throwable> results = new ArrayList<>();
      for (Future<Throwable> outcome : outcomes) {
        results.add(outcome.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }

      assertThat(results).filteredOn(result -> result == null).hasSize(1);
      assertThat(results)
          .filteredOn(result -> result != null)
          .hasSize(writers - 1)
          .allSatisfy(
              result -> assertThat(result).isInstanceOf(StaleOrganizationVersionException.class));
    } finally {
      pool.shutdownNow();
    }
    assertThat(stored(a)).startsWith("Concorrente ").endsWith(" 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("1");

    update.execute(command(guilherme, a, "Depois da disputa", 1));
    assertThat(stored(a)).isEqualTo("Depois da disputa 2");
  }

  /**
   * Cenário 15: a inserção da auditoria acontece e depois falha; a renomeação é desfeita com ela.
   */
  @Test
  void aFailingAuditRollsTheRenameBack() throws SQLException {
    UpdateOrganizationSettingsUseCase failing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            organizations,
            memberships,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit failure injected after the insert");
            });
    String before = stored(a);

    assertThatThrownBy(() -> failing.execute(command(guilherme, a, "Nunca", 0)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(stored(a)).isEqualTo(before);
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("0");
  }

  /** Cenários 23 e 24: o OWNER é rebaixado ou removido entre a resolução e a mudança. */
  @Test
  void anOwnerWhoLostTheRoleAfterResolutionCannotRename() throws SQLException {
    TenantAccess resolvedAsOwner = resolver.resolve(guilherme, a);
    scenario.grant(a, outsider.identityId(), MembershipRole.OWNER);
    TenantAccessScenario.changeRole(a, guilherme.identityId(), "ADMIN");

    assertThatThrownBy(() ->
            update.execute(
                new UpdateOrganizationSettingsCommand(
                    resolvedAsOwner, "Tomada", VersionCondition.absent())))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);

    TenantAccess outsiderAsOwner = resolver.resolve(outsider, a);
    TenantAccessScenario.revoke(a, outsider.identityId());
    assertThatThrownBy(() ->
            update.execute(
                new UpdateOrganizationSettingsCommand(
                    outsiderAsOwner, "Tomada", VersionCondition.wildcard())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(stored(a)).endsWith(" 0");
  }

  // ---------------------------------------------------------------------------------- concorrência

  /**
   * A condição de situação do comando de renomeação não é redundante. A suspensão não tem API, mas
   * o operador pode suspender uma organização pelo runbook ({@code GOV-21}) a qualquer momento.
   * Aqui isso acontece depois de o caso de uso ler a organização como ACTIVE e conferi-la no
   * domínio, e antes da atualização protegida: ela relê a linha confirmada, não corresponde mais a
   * {@code status = 'ACTIVE'}, não grava nada, e diz-se a quem chama que a precondição não vale
   * mais. Sem a condição, a organização suspensa seria renomeada.
   */
  @Test
  void anOrganizationSuspendedDuringTheRenameIsNotRenamed() throws Exception {
    CountDownLatch read = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    UpdateOrganizationSettingsUseCase pausing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            new PausingBeforeRename(organizations, read, release),
            memberships,
            audit);
    ExecutorService worker = Executors.newSingleThreadExecutor();
    try {
      Future<Throwable> rename =
          worker.submit(
              () -> catchThrowable(() -> pausing.execute(command(guilherme, a, "Durante", 0))));
      assertThat(read.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      TenantAccessScenario.suspend(a);
      release.countDown();

      assertThat(rename.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isInstanceOf(StaleOrganizationVersionException.class);
    } finally {
      release.countDown();
      worker.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Empresa A " + a.value() + " 0");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("0");
  }

  /**
   * Cenário 14, no armazenamento: duas transações renomeiam a partir da versão 0. A primeira segura
   * o lock da linha até o PostgreSQL mostrar a segunda esperando por ele, e então confirma; a
   * atualização da segunda relê a linha confirmada, encontra a versão 1 e não grava nada.
   * Exatamente uma renomeação é gravada.
   */
  @Test
  void twoRenamesFromTheSameVersionStoreExactlyOne() throws Exception {
    CountDownLatch firstWrote = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    TenantContext context = new TenantContext(a, guilherme.identityId());
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<OptionalLong> first =
          workers.submit(() ->
              transactions.execute(
                  context,
                  () -> {
                    OptionalLong version =
                        organizations.rename(a, OrganizationName.of("Primeira"), 0);
                    firstWrote.countDown();
                    await(releaseFirst);
                    return version;
                  }));
      assertThat(firstWrote.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      Future<OptionalLong> second =
          workers.submit(() ->
              transactions.execute(
                  context, () -> organizations.rename(a, OrganizationName.of("Segunda"), 0)));
      awaitALockWaiter();
      releaseFirst.countDown();

      assertThat(first.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).hasValue(1);
      assertThat(second.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEmpty();
    } finally {
      releaseFirst.countDown();
      workers.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Primeira 1");
  }

  /**
   * Cenário 14, de ponta a ponta: dois OWNERs renomeiam ao mesmo tempo a partir da mesma versão. Um
   * consegue, o outro recebe uma precondição que falhou; o nome gravado é o do vencedor, e a trilha
   * tem um evento.
   */
  @Test
  void twoOwnersRenamingAtOnceGetOneSuccessAndOneFailedPrecondition() throws Exception {
    scenario.grant(a, outsider.identityId(), MembershipRole.OWNER);
    CountDownLatch firstLocked = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    UpdateOrganizationSettingsUseCase pausing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            transactions,
            organizations,
            new PausingAfterLock(memberships, firstLocked, releaseFirst),
            audit);
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<Throwable> first =
          workers.submit(
              () -> catchThrowable(() -> pausing.execute(command(guilherme, a, "Da Ana", 0))));
      assertThat(firstLocked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      Future<Throwable> second =
          workers.submit(
              () -> catchThrowable(() -> update.execute(command(outsider, a, "Do Bruno", 0))));
      awaitALockWaiter();
      releaseFirst.countDown();

      assertThat(first.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isNull();
      assertThat(second.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isInstanceOf(StaleOrganizationVersionException.class);
    } finally {
      releaseFirst.countDown();
      workers.shutdownNow();
    }
    assertThat(stored(a)).isEqualTo("Da Ana 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'organization.renamed'",
                a.value()))
        .containsExactly("1");
  }

  /** Cenário 22: leituras de organizações diferentes ao mesmo tempo nunca se cruzam. */
  @Test
  void concurrentReadsOfDifferentOrganizationsNeverCross() throws Exception {
    TenantAccess inA = resolver.resolve(guilherme, a);
    TenantAccess inB = resolver.resolve(guilherme, b);
    ExecutorService workers = Executors.newFixedThreadPool(4);
    try {
      List<Future<Boolean>> checks = new ArrayList<>();
      for (int round = 0; round < 40; round++) {
        TenantAccess access = round % 2 == 0 ? inA : inB;
        checks.add(
            workers.submit(() -> {
              OrganizationDetails read = get.execute(access);
              return read.id().equals(access.context().tenantId()) && read.role() == access.role();
            }));
      }
      for (Future<Boolean> check : checks) {
        assertThat(check.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private UpdateOrganizationSettingsCommand command(
      AuthenticatedIdentity person, TenantId organization, String name, long version) {
    return new UpdateOrganizationSettingsCommand(
        resolver.resolve(person, organization), name, VersionCondition.anyOf(Set.of(version)));
  }

  private static TenantRole role(List<MyOrganization> mine, TenantId organization) {
    return mine.stream()
        .filter(candidate -> candidate.id().equals(organization))
        .findFirst()
        .orElseThrow()
        .role();
  }

  private static String stored(TenantId organization) throws SQLException {
    return text(
            "select name || ' ' || version from public.tenants where id = ?", organization.value())
        .getFirst();
  }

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

  /** Uma condição lida do PostgreSQL, limitada por um prazo; nunca um palpite sobre tempo. */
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
        throw new AssertionError("The second transaction never waited for the first one's lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
    }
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

  /**
   * O repositório real, pausado logo antes do comando protegido de renomeação: a organização foi
   * lida e conferida, e o caso de uso está prestes a gravar.
   */
  private static final class PausingBeforeRename implements OrganizationRepository {
    private final OrganizationRepository delegate;
    private final CountDownLatch read;
    private final CountDownLatch release;

    PausingBeforeRename(
        OrganizationRepository delegate, CountDownLatch read, CountDownLatch release) {
      this.delegate = delegate;
      this.read = read;
      this.release = release;
    }

    @Override
    public void add(Organization organization) {
      delegate.add(organization);
    }

    @Override
    public Optional<Organization> findById(TenantId id) {
      return delegate.findById(id);
    }

    @Override
    public OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion) {
      read.countDown();
      await(release);
      return delegate.rename(id, name, expectedVersion);
    }
  }

  /** O repositório real, pausado depois do lock dele até o teste o liberar. */
  private static final class PausingAfterLock implements MembershipRepository {
    private final MembershipRepository delegate;
    private final CountDownLatch locked;
    private final CountDownLatch release;

    PausingAfterLock(MembershipRepository delegate, CountDownLatch locked, CountDownLatch release) {
      this.delegate = delegate;
      this.locked = locked;
      this.release = release;
    }

    @Override
    public void add(Membership membership) {
      delegate.add(membership);
    }

    @Override
    public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
      return delegate.find(tenantId, identityId);
    }

    @Override
    public LockedMemberships lockForAdministration(
        TenantId tenantId, IdentityId actor, IdentityId target) {
      LockedMemberships rows = delegate.lockForAdministration(tenantId, actor, target);
      locked.countDown();
      await(release);
      return rows;
    }

    @Override
    public void update(Membership membership) {
      delegate.update(membership);
    }
  }
}
