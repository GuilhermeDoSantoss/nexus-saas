package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.LastOwnerException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipAlreadyRevokedException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A administração de membros ({@code ACC-02}) no PostgreSQL, como a role de runtime, pelo
 * resolvedor real, pela guarda de permissões, pelo executor de transações, pelos repositórios e
 * pela trilha de auditoria reais.
 *
 * <p>A prova central é o invariante do último OWNER sob concorrência: duas transações em conexões
 * independentes, cada uma válida sozinha, que juntas removeriam os dois OWNERs. O entrelaçamento é
 * forçado, e não torcido: a primeira segura os locks dela até o banco relatar a segunda esperando
 * por eles, e só então confirma. Um controle negativo roda o mesmo entrelaçamento sem os locks e
 * mostra a organização perdendo todos os OWNERs, então o teste sabe ver a diferença. Todo resultado
 * é lido de volta como o superusuário, das tabelas.
 */
@IntegrationTest
class MemberAdministrationIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private IssuedInvitationRevocation invitationRevocation;
  @Autowired private MembershipEndedHandler membershipEnded;
  @Autowired private MembershipRoleChangedHandler roleChanged;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase remove;
  @Autowired private ListMembersUseCase listMembers;
  @Autowired private ListCollaboratorsUseCase listCollaborators;
  @Autowired private JdbcClient runtime;

  private TenantAccessScenario scenario;
  private TenantId organization;
  private AuthenticatedIdentity ana;
  private AuthenticatedIdentity bruno;
  private AuthenticatedIdentity carla;
  private AuthenticatedIdentity davi;
  private AuthenticatedIdentity elisa;
  private AuthenticatedIdentity fabio;

  /** Uma organização: dois OWNERs e um membro de cada outro papel. */
  @BeforeEach
  void organizationWithEveryRole() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    organization = scenario.organization("Equipe");
    ana = person("ana", MembershipRole.OWNER);
    bruno = person("bruno", MembershipRole.OWNER);
    carla = person("carla", MembershipRole.ADMIN);
    davi = person("davi", MembershipRole.MANAGER);
    elisa = person("elisa", MembershipRole.MEMBER);
    fabio = person("fabio", MembershipRole.VIEWER);
  }

  // -------------------------------------------------------------------------------------- listagem

  /** Cenários 1 a 3: OWNER, ADMIN e MANAGER listam todos, com papel e situação. */
  @Test
  void ownerAdminAndManagerListEveryMemberWithRoleAndStatus() {
    for (AuthenticatedIdentity reader : List.of(ana, carla, davi)) {
      MemberPage page = listMembers.execute(membersQuery(reader, MembershipStatus.ACTIVE, 50));

      assertThat(page.members())
          .extracting(MemberSummary::identityId)
          .containsExactlyInAnyOrder(ids(ana, bruno, carla, davi, elisa, fabio));
      assertThat(page.members())
          .filteredOn(summary -> summary.identityId().equals(carla.identityId()))
          .singleElement()
          .satisfies(summary -> {
            assertThat(summary.role()).isEqualTo(MembershipRole.ADMIN);
            assertThat(summary.status()).isEqualTo(MembershipStatus.ACTIVE);
            assertThat(summary.joinedAt()).isBefore(Instant.now().plusSeconds(1));
            assertThat(summary.revokedAt()).isNull();
          });
      assertThat(page.continueAfter()).isEmpty();
    }
  }

  /** Cenário 4: o MEMBER só recebe a visão de colaboração; cenário 5: o VIEWER não recebe nada. */
  @Test
  void aMemberSeesCollaboratorsOnlyAndAViewerIsRefusedBoth() {
    assertThatThrownBy(() -> listMembers.execute(membersQuery(elisa, MembershipStatus.ACTIVE, 50)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(
            listCollaborators
                .execute(new ListCollaboratorsQuery(access(elisa), firstPage(50)))
                .collaborators())
        .containsExactlyInAnyOrder(ids(ana, bruno, carla, davi, elisa, fabio));

    assertThatThrownBy(() -> listMembers.execute(membersQuery(fabio, MembershipStatus.ACTIVE, 50)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() ->
            listCollaborators.execute(new ListCollaboratorsQuery(access(fabio), firstPage(50))))
        .isInstanceOf(PermissionDeniedException.class);
  }

  @Test
  void pagesCoverEveryMemberOnceAndRemovedMembersMoveToTheHistory() {
    List<IdentityId> seen = new ArrayList<>();
    Optional<IdentityId> after = Optional.empty();
    do {
      MemberPage page =
          listMembers.execute(
              new ListMembersQuery(
                  access(ana), MembershipStatus.ACTIVE, new PageRequest<>(after, 4)));
      page.members().forEach(summary -> seen.add(summary.identityId()));
      after = page.continueAfter();
    } while (after.isPresent());
    // O PostgreSQL ordena uuid pelos bytes, que é a ordem do texto canônico em minúsculas (e não a
    // comparação com sinal de java.util.UUID).
    assertThat(seen).hasSize(6).doesNotHaveDuplicates();
    assertThat(seen).extracting(IdentityId::toString).isSorted();

    remove.execute(new RemoveMemberCommand(access(ana), elisa.identityId()));

    assertThat(listMembers.execute(membersQuery(ana, MembershipStatus.ACTIVE, 50)).members())
        .extracting(MemberSummary::identityId)
        .doesNotContain(elisa.identityId());
    assertThat(listMembers.execute(membersQuery(ana, MembershipStatus.REVOKED, 50)).members())
        .singleElement()
        .satisfies(summary -> {
          assertThat(summary.identityId()).isEqualTo(elisa.identityId());
          assertThat(summary.status()).isEqualTo(MembershipStatus.REVOKED);
          assertThat(summary.revokedAt()).isNotNull().isAfterOrEqualTo(summary.joinedAt());
        });
    assertThat(
            listCollaborators
                .execute(new ListCollaboratorsQuery(access(davi), firstPage(50)))
                .collaborators())
        .doesNotContain(elisa.identityId());
  }

  // ----------------------------------------------------------------------------- mudanças de papel

  /**
   * Cenários 6 e 7, com a linha gravada e o evento de auditoria tipado por trás de cada resposta.
   */
  @Test
  void anOwnerAndAnAdminChangeRolesAndEachChangeIsAuditedWithBothRoles() throws SQLException {
    changeRole.execute(command(ana, davi, MembershipRole.ADMIN));
    changeRole.execute(command(carla, elisa, MembershipRole.MANAGER));

    assertThat(storedRole(davi)).isEqualTo("ADMIN");
    assertThat(storedRole(elisa)).isEqualTo("MANAGER");
    assertThat(auditRows("membership.role_changed"))
        .containsExactlyInAnyOrder(
            ana.identityId() + " " + davi.identityId() + " MANAGER ADMIN",
            carla.identityId() + " " + elisa.identityId() + " MEMBER MANAGER");
  }

  /** Cenários 8 a 10: um ADMIN nunca toca um OWNER nem concede OWNER; um MEMBER não muda nada. */
  @Test
  void escalationAttemptsAreRefusedAndChangeNothing() throws SQLException {
    assertThatThrownBy(() -> changeRole.execute(command(carla, ana, MembershipRole.ADMIN)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> changeRole.execute(command(carla, elisa, MembershipRole.OWNER)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> changeRole.execute(command(carla, carla, MembershipRole.OWNER)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(
            () -> remove.execute(new RemoveMemberCommand(access(carla), ana.identityId())))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> changeRole.execute(command(elisa, elisa, MembershipRole.ADMIN)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> changeRole.execute(command(davi, fabio, MembershipRole.MEMBER)))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(storedRole(ana)).isEqualTo("OWNER");
    assertThat(storedRole(elisa)).isEqualTo("MEMBER");
    assertThat(storedRole(carla)).isEqualTo("ADMIN");
    assertThat(auditRows("membership.role_changed")).isEmpty();
    assertThat(auditRows("membership.removed")).isEmpty();
  }

  // --------------------------------------------------------------------------------------- remoção

  /**
   * Cenários 11, 15 e 17: o membro é revogado, perde o acesso na resolução seguinte e mantém a
   * identidade global e a membership de outra organização.
   */
  @Test
  void aRemovedMemberLosesAccessHereOnlyAndKeepsTheIdentityAndOtherMemberships()
      throws SQLException {
    TenantId other = scenario.organization("Outra");
    scenario.grant(other, elisa.identityId(), MembershipRole.ADMIN);

    remove.execute(new RemoveMemberCommand(access(carla), elisa.identityId()));

    assertThat(storedStatus(elisa)).isEqualTo("REVOKED");
    assertThat(catchThrowable(() -> resolver.resolve(elisa, organization)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(resolver.resolve(elisa, other).role()).isEqualTo(TenantRole.ADMIN);
    assertThat(
            count(
                "select count(*) from public.identities where id = ?", elisa.identityId().value()))
        .isEqualTo(1);
    assertThat(auditRows("membership.removed"))
        .containsExactly(carla.identityId() + " " + elisa.identityId() + " null null");
  }

  /** Cenários 12 a 14: o último OWNER é protegido; com dois, um pode sair. */
  @Test
  void theLastOwnerIsProtectedOnceTheOtherOwnerIsGone() throws SQLException {
    remove.execute(new RemoveMemberCommand(access(ana), bruno.identityId()));

    assertThatThrownBy(() -> remove.execute(new RemoveMemberCommand(access(ana), ana.identityId())))
        .isInstanceOf(LastOwnerException.class);
    assertThatThrownBy(() -> changeRole.execute(command(ana, ana, MembershipRole.ADMIN)))
        .isInstanceOf(LastOwnerException.class);
    assertThat(activeOwners()).containsExactly(ana.identityId().value());

    changeRole.execute(command(ana, carla, MembershipRole.OWNER));
    changeRole.execute(command(carla, ana, MembershipRole.MEMBER));
    assertThat(activeOwners()).containsExactly(carla.identityId().value());
  }

  /** Cenário 21 (esse membro não existe), 22 (já revogado) e 16 (membro de outra organização). */
  @Test
  void unknownRevokedAndForeignMembersAreRefusedWithoutSideEffects() throws SQLException {
    TenantId other = scenario.organization("Outra");
    AuthenticatedIdentity foreigner = register("gil");
    scenario.grant(other, foreigner.identityId(), MembershipRole.MEMBER);
    remove.execute(new RemoveMemberCommand(access(ana), fabio.identityId()));

    assertThatThrownBy(() ->
            remove.execute(new RemoveMemberCommand(access(ana), new IdentityId(UUID.randomUUID()))))
        .isInstanceOf(MemberNotFoundException.class);
    assertThatThrownBy(
            () -> remove.execute(new RemoveMemberCommand(access(ana), fabio.identityId())))
        .isInstanceOf(MembershipAlreadyRevokedException.class);
    assertThatThrownBy(() -> changeRole.execute(command(ana, fabio, MembershipRole.MEMBER)))
        .isInstanceOf(MembershipAlreadyRevokedException.class);
    assertThatThrownBy(
            () -> remove.execute(new RemoveMemberCommand(access(ana), foreigner.identityId())))
        .isInstanceOf(MemberNotFoundException.class);
    assertThatThrownBy(() -> changeRole.execute(command(ana, foreigner, MembershipRole.VIEWER)))
        .isInstanceOf(MemberNotFoundException.class);

    assertThat(resolver.resolve(foreigner, other).role()).isEqualTo(TenantRole.MEMBER);
    assertThat(auditRows("membership.removed")).hasSize(1);
  }

  /** Cenário 18: se o evento de auditoria não pode ser gravado, a mudança é desfeita. */
  @Test
  void aFailingAuditRollsTheChangeBack() throws SQLException {
    RecordAuditEventUseCase failing =
        record -> {
          audit.execute(record);
          throw new IllegalStateException("audit failure injected after the insert");
        };
    ChangeMemberRoleUseCase failingChange =
        new DefaultChangeMemberRoleUseCase(
            guard, transactions, memberships, failing, invitationRevocation, roleChanged);
    RemoveMemberUseCase failingRemoval =
        new DefaultRemoveMemberUseCase(
            guard, transactions, memberships, failing, invitationRevocation, membershipEnded);

    assertThatThrownBy(() -> failingChange.execute(command(ana, elisa, MembershipRole.ADMIN)))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> failingRemoval.execute(new RemoveMemberCommand(access(ana), bruno.identityId())))
        .isInstanceOf(IllegalStateException.class);

    assertThat(storedRole(elisa)).isEqualTo("MEMBER");
    assertThat(storedStatus(bruno)).isEqualTo("ACTIVE");
    assertThat(auditRows("membership.role_changed")).isEmpty();
    assertThat(auditRows("membership.removed")).isEmpty();
  }

  /** A própria membership do autor é lida de novo sob o lock, nunca tomada da resolução. */
  @Test
  void theActorIsReValidatedUnderTheLock() throws SQLException {
    TenantAccess carlaAsAdmin = access(carla);
    TenantAccessScenario.changeRole(organization, carla.identityId(), "VIEWER");
    assertThatThrownBy(
            () -> remove.execute(new RemoveMemberCommand(carlaAsAdmin, elisa.identityId())))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);

    TenantAccess daviAsManager = access(davi);
    TenantAccess anaAsOwner = access(ana);
    TenantAccessScenario.revoke(organization, ana.identityId());
    assertThatThrownBy(() ->
            changeRole.execute(
                new ChangeMemberRoleCommand(anaAsOwner, elisa.identityId(), MembershipRole.ADMIN)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(daviAsManager.role()).isEqualTo(TenantRole.MANAGER);
    assertThat(storedStatus(elisa)).isEqualTo("ACTIVE");
    assertThat(storedRole(elisa)).isEqualTo("MEMBER");
  }

  /**
   * O banco confere de novo o par de papéis de um evento de auditoria, seja o que for que a
   * aplicação envie: um papel sem o outro, o mesmo papel duas vezes ou um papel desconhecido é
   * recusado (23514).
   */
  @Test
  void theAuditTrailRefusesAnInconsistentRolePair() {
    TenantContext context = new TenantContext(organization, ana.identityId());
    for (String pair : List.of("'OWNER', null", "'OWNER', 'OWNER'", "'OWNER', 'ROOT'")) {
      Throwable failure =
          catchThrowable(() ->
              transactions.run(
                  context,
                  () ->
                      runtime
                          .sql(
                              "insert into public.audit_events (tenant_id, id, actor_identity_id,"
                                  + " action, resource_type, resource_id, previous_role, new_role)"
                                  + " values (?, ?, ?, 'membership.role_changed', 'membership',"
                                  + " ?, "
                                  + pair
                                  + ")")
                          .param(organization.value())
                          .param(UUID.randomUUID())
                          .param(ana.identityId().value())
                          // Um identificador bem formado, para só o par de papéis poder ser
                          // recusado.
                          .param(ana.identityId().toString())
                          .update()));
      assertThat(sqlState(failure)).as(pair).isEqualTo("23514");
    }
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }

  /** O comando de lock se recusa a rodar fora da transação da organização. */
  @Test
  void theLockRunsOnlyInsideTheOrganizationsTransaction() {
    TenantId other = scenario.organization("Outra");

    assertThatThrownBy(() ->
            memberships.lockForAdministration(organization, ana.identityId(), bruno.identityId()))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() ->
            transactions.execute(
                new TenantContext(other, ana.identityId()),
                () ->
                    memberships.lockForAdministration(
                        organization, ana.identityId(), bruno.identityId())))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  /** Uma mudança que espera demais pelos locks de outra falha como passageira, sem mudar nada. */
  @Test
  void aChangeBlockedPastTheLockTimeoutFailsTransientlyAndChangesNothing() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement(
              "select 1 from public.memberships where tenant_id = ? and identity_id = ? for update")) {
        lock.setObject(1, organization.value());
        lock.setObject(2, bruno.identityId().value());
        lock.executeQuery().close();
      }

      Throwable failure =
          catchThrowable(
              () -> remove.execute(new RemoveMemberCommand(access(ana), elisa.identityId())));

      holder.rollback();
      assertThat(failure).isInstanceOf(CannotAcquireLockException.class);
    }
    assertThat(storedStatus(elisa)).isEqualTo("ACTIVE");
  }

  // ---------------------------------------------------------------------------------- concorrência

  enum Change {
    REMOVE,
    DEMOTE
  }

  /** Quem age sobre quem nas duas mudanças simultâneas. */
  enum Pairing {
    /**
     * Ana sai (ou deixa o papel) enquanto Bruno faz o mesmo: quem decide é a regra do último OWNER.
     */
    EACH_ON_ITSELF,
    /**
     * Ana age sobre Bruno enquanto Bruno age sobre Ana: quem decide é a nova conferência do autor.
     */
    EACH_ON_THE_OTHER
  }

  /** Todo par, com toda combinação de remoção e rebaixamento, duas vezes cada. */
  static Stream<Arguments> concurrentPairs() {
    List<Arguments> cases = new ArrayList<>();
    for (Pairing pairing : Pairing.values()) {
      for (Change first : Change.values()) {
        for (Change second : Change.values()) {
          for (int round = 1; round <= 2; round++) {
            cases.add(Arguments.of(pairing, first, second, round));
          }
        }
      }
    }
    return cases.stream();
  }

  /**
   * Cenário 23. Dois OWNERs, duas mudanças válidas cada uma sozinha e que juntas não deixariam
   * OWNER nenhum. A primeira transação segura os locks dela até o PostgreSQL mostrar a segunda
   * esperando por eles, e então confirma; a segunda continua e lê as linhas confirmadas. Seja qual
   * for o par, a segunda é recusada, fica exatamente um OWNER, a trilha de auditoria tem exatamente
   * a mudança confirmada, e a recusada não deixou nada.
   *
   * <ul>
   *   <li>Cada um sobre si mesmo: Bruno ainda é OWNER, mas agora o único ({@code 409
   *       organization.last_owner}).
   *   <li>Cada um sobre o outro: Bruno não é mais OWNER, então não pode agir de jeito nenhum:
   *       removido, não tem acesso ({@code 404}); rebaixado, o papel dele mudou nesse meio-tempo
   *       ({@code 409}).
   * </ul>
   */
  @ParameterizedTest(name = "{0}: first {1}, second {2}, round {3}")
  @MethodSource("concurrentPairs")
  void twoConcurrentChangesNeverLeaveTheOrganizationWithoutAnOwner(
      Pairing pairing, Change first, Change second, int round) throws Exception {
    AuthenticatedIdentity firstTarget = pairing == Pairing.EACH_ON_ITSELF ? ana : bruno;
    AuthenticatedIdentity secondTarget = pairing == Pairing.EACH_ON_ITSELF ? bruno : ana;
    AuthenticatedIdentity survivor = pairing == Pairing.EACH_ON_ITSELF ? bruno : ana;
    Class<? extends Throwable> expectedRefusal =
        pairing == Pairing.EACH_ON_ITSELF
            ? LastOwnerException.class
            : first == Change.REMOVE
                ? TenantNotFoundException.class
                : MembershipChangedConcurrentlyException.class;
    CountDownLatch firstLocked = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    MembershipRepository pausing = new PausingAfterLock(memberships, firstLocked, releaseFirst);
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      Future<Throwable> firstOutcome =
          workers.submit(() -> catchThrowable(() -> apply(first, pausing, ana, firstTarget)));
      assertThat(firstLocked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();

      Future<Throwable> secondOutcome =
          workers.submit(
              () -> catchThrowable(() -> apply(second, memberships, bruno, secondTarget)));
      awaitALockWaiter();
      releaseFirst.countDown();

      assertThat(firstOutcome.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).as("first").isNull();
      assertThat(secondOutcome.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .as("second")
          .isInstanceOf(expectedRefusal);
    } finally {
      releaseFirst.countDown();
      workers.shutdownNow();
    }

    assertThat(activeOwners()).containsExactly(survivor.identityId().value());
    String committed =
        (first == Change.REMOVE ? "membership.removed " : "membership.role_changed ")
            + firstTarget.identityId();
    assertThat(allMembershipAuditRows()).containsExactly(committed);
    assertThat(storedRole(survivor)).isEqualTo("OWNER");
    assertThat(storedStatus(survivor)).isEqualTo("ACTIVE");
  }

  /**
   * Controle negativo: as mesmas duas mudanças com um passo de lock que não trava nada. As duas
   * leem dois OWNERs, as duas prosseguem, e a organização termina sem nenhum. É isto que o lock de
   * verdade impede, e a prova de que o teste acima falharia se o lock sumisse.
   */
  @Test
  void withoutTheLockTheSameInterleavingLeavesTheOrganizationWithoutAnOwner() throws Exception {
    CyclicBarrier bothRead = new CyclicBarrier(2);
    MembershipRepository unlocked = new UnlockedReads(memberships, runtime, bothRead);
    ExecutorService workers = Executors.newFixedThreadPool(2);
    try {
      CompletableFuture<Throwable> first =
          CompletableFuture.supplyAsync(
              () -> catchThrowable(() -> apply(Change.REMOVE, unlocked, ana, bruno)), workers);
      CompletableFuture<Throwable> second =
          CompletableFuture.supplyAsync(
              () -> catchThrowable(() -> apply(Change.REMOVE, unlocked, bruno, ana)), workers);

      assertThat(first.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isNull();
      assertThat(second.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isNull();
    } finally {
      workers.shutdownNow();
    }

    assertThat(activeOwners()).as("both OWNERs gone").isEmpty();
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private void apply(
      Change change,
      MembershipRepository repository,
      AuthenticatedIdentity actor,
      AuthenticatedIdentity target) {
    TenantAccess access = access(actor);
    if (change == Change.REMOVE) {
      new DefaultRemoveMemberUseCase(
              guard, transactions, repository, audit, invitationRevocation, membershipEnded)
          .execute(new RemoveMemberCommand(access, target.identityId()));
    } else {
      new DefaultChangeMemberRoleUseCase(
              guard, transactions, repository, audit, invitationRevocation, roleChanged)
          .execute(new ChangeMemberRoleCommand(access, target.identityId(), MembershipRole.ADMIN));
    }
  }

  /**
   * Espera até o PostgreSQL relatar uma sessão da role de runtime esperando por um lock. Uma
   * condição lida do banco, limitada por um prazo; nunca um palpite sobre quanto uma thread leva.
   */
  private static void awaitALockWaiter() throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (count(
            "select count(*) from pg_stat_activity where usename = ? and wait_event_type = 'Lock'",
            PostgresTestDatabase.RUNTIME_ROLE)
        == 0) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The second transaction never waited for the first one's locks");
      }
      LockSupport.parkNanos(Duration.ofMillis(5).toNanos());
    }
  }

  private AuthenticatedIdentity person(String label, MembershipRole role) {
    AuthenticatedIdentity identity = register(label);
    scenario.grant(organization, identity.identityId(), role);
    return identity;
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private TenantAccess access(AuthenticatedIdentity person) {
    return resolver.resolve(person, organization);
  }

  private ChangeMemberRoleCommand command(
      AuthenticatedIdentity actor, AuthenticatedIdentity target, MembershipRole role) {
    return new ChangeMemberRoleCommand(access(actor), target.identityId(), role);
  }

  private ListMembersQuery membersQuery(
      AuthenticatedIdentity reader, MembershipStatus status, int size) {
    return new ListMembersQuery(access(reader), status, firstPage(size));
  }

  private static PageRequest<IdentityId> firstPage(int size) {
    return new PageRequest<>(Optional.empty(), size);
  }

  private static IdentityId[] ids(AuthenticatedIdentity... people) {
    return Stream.of(people).map(AuthenticatedIdentity::identityId).toArray(IdentityId[]::new);
  }

  private String storedRole(AuthenticatedIdentity person) throws SQLException {
    return text("role", person);
  }

  private String storedStatus(AuthenticatedIdentity person) throws SQLException {
    return text("status", person);
  }

  private String text(String column, AuthenticatedIdentity person) throws SQLException {
    return strings(
            "select " + column + " from public.memberships where tenant_id = ? and identity_id = ?",
            organization.value(),
            person.identityId().value())
        .getFirst();
  }

  private List<UUID> activeOwners() throws SQLException {
    return strings(
            "select identity_id::text from public.memberships"
                + " where tenant_id = ? and role = 'OWNER' and status = 'ACTIVE' order by 1",
            organization.value())
        .stream()
        .map(UUID::fromString)
        .toList();
  }

  private List<String> auditRows(String action) throws SQLException {
    return strings(
        "select actor_identity_id || ' ' || resource_id || ' '"
            + " || coalesce(previous_role, 'null') || ' ' || coalesce(new_role, 'null')"
            + " from public.audit_events where tenant_id = ? and action = ?",
        organization.value(),
        action);
  }

  private List<String> allMembershipAuditRows() throws SQLException {
    return strings(
        "select action || ' ' || resource_id from public.audit_events"
            + " where tenant_id = ? and resource_type = 'membership'",
        organization.value());
  }

  private static long count(String sql, Object... parameters) throws SQLException {
    return Long.parseLong(
        strings(sql.replace("count(*)", "count(*)::text"), parameters).getFirst());
  }

  private static List<String> strings(String sql, Object... parameters) throws SQLException {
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
      try {
        if (!release.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)) {
          throw new AssertionError("never released");
        }
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new AssertionError(interrupted);
      }
      return rows;
    }

    @Override
    public void update(Membership membership) {
      delegate.update(membership);
    }
  }

  /** Um passo de lock que lê as mesmas linhas sem travá-las: o defeito que o lock impede. */
  private static final class UnlockedReads implements MembershipRepository {
    private final MembershipRepository delegate;
    private final JdbcClient jdbc;
    private final CyclicBarrier bothRead;

    UnlockedReads(MembershipRepository delegate, JdbcClient jdbc, CyclicBarrier bothRead) {
      this.delegate = delegate;
      this.jdbc = jdbc;
      this.bothRead = bothRead;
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
      List<IdentityId> owners =
          jdbc.sql(
                  "select identity_id from public.memberships"
                      + " where tenant_id = ? and role = 'OWNER' and status = 'ACTIVE'")
              .param(tenantId.value())
              .query((row, number) -> new IdentityId(row.getObject(1, UUID.class)))
              .list();
      LockedMemberships rows =
          new LockedMemberships(
              delegate.find(tenantId, actor),
              delegate.find(tenantId, target),
              new java.util.HashSet<>(owners));
      try {
        bothRead.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
      } catch (Exception interrupted) {
        throw new AssertionError(interrupted);
      }
      return rows;
    }

    @Override
    public void update(Membership membership) {
      delegate.update(membership);
    }
  }
}
