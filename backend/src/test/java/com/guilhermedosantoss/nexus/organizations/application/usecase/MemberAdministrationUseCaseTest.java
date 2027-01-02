package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CollaboratorPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MemberDirectory;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.LastOwnerException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipAlreadyRevokedException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Os casos de uso da administração de membros ({@code ACC-02}) com a matriz de permissões real de
 * {@code ACC-01} e um armazenamento em memória: toda combinação do papel do autor, do papel do alvo
 * e do papel pedido, a regra do último OWNER, a nova conferência do autor sob o lock, e o que é
 * gravado e vai para a auditoria. O lado do banco (locks, RLS, concorrência) está provado no
 * PostgreSQL em {@code MemberAdministrationIntegrationTest}.
 */
class MemberAdministrationUseCaseTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());

  private final PermissionGuard guard = new DefaultPermissionGuard(RolePermissionMatrix.standard());
  private final InMemoryMemberships store = new InMemoryMemberships();
  private final List<AuditRecord> audit = new ArrayList<>();
  private final List<String> roleChangeLog = new ArrayList<>();
  private final MembershipRoleChangedHandler roleChanges =
      (context, member, previous, current) ->
          roleChangeLog.add(
              member + " " + previous + " -> " + current + " after audit " + audit.size());
  private final List<String> transactions = new ArrayList<>();
  private final TenantTransactionRunner runner = new RecordingRunner();

  private ChangeMemberRoleUseCase changeRole;
  private RemoveMemberUseCase remove;
  private ListMembersUseCase listMembers;
  private ListCollaboratorsUseCase listCollaborators;

  private final RecordingInvitationRepository invitations = new RecordingInvitationRepository();
  private final List<AuditRecords> invitationAudits = new ArrayList<>();
  private IssuedInvitationRevocation invitationRevocation;
  // Saídas entregues ao contrato compartilhado que projects implementa (GOV-05 Q6, PRJ-05).
  private final List<IdentityId> departures = new ArrayList<>();

  @BeforeEach
  void wire() {
    invitationRevocation =
        new IssuedInvitationRevocation(
            guard, invitations, invitationAudits::add, Clock.systemUTC());
    changeRole =
        new DefaultChangeMemberRoleUseCase(
            guard, runner, store, audit::add, invitationRevocation, roleChanges);
    remove =
        new DefaultRemoveMemberUseCase(
            guard,
            runner,
            store,
            audit::add,
            invitationRevocation,
            (context, member) -> departures.add(member));
    listMembers = new DefaultListMembersUseCase(guard, runner, store, (tenant, people) -> Map.of());
    listCollaborators =
        new DefaultListCollaboratorsUseCase(guard, runner, store, (tenant, people) -> Map.of());
  }

  // ------------------------------------------------------------ mudanças de papel, toda combinação

  /**
   * O resultado esperado de toda combinação (autor, alvo, pedido), escrito a partir das decisões
   * (GOV-16, GOV-25 C, matriz de controle de acesso N2 e N3), e não derivado da matriz: OWNER muda
   * qualquer um para qualquer papel; ADMIN muda quem não é OWNER para papéis que não sejam OWNER;
   * ninguém mais muda papéis. Cada caso tem um segundo OWNER, então a regra do último OWNER nunca
   * interfere aqui.
   */
  static Stream<Arguments> everyRoleChange() {
    List<Arguments> cases = new ArrayList<>();
    for (MembershipRole actor : MembershipRole.values()) {
      for (MembershipRole target : MembershipRole.values()) {
        for (MembershipRole requested : MembershipRole.values()) {
          boolean allowed =
              switch (actor) {
                case OWNER -> true;
                case ADMIN -> target != MembershipRole.OWNER && requested != MembershipRole.OWNER;
                default -> false;
              };
          cases.add(Arguments.of(actor, target, requested, allowed));
        }
      }
    }
    return cases.stream();
  }

  @ParameterizedTest(name = "{0} changes {1} to {2}: allowed={3}")
  @MethodSource("everyRoleChange")
  void everyRoleChangeFollowsTheDecisions(
      MembershipRole actorRole,
      MembershipRole targetRole,
      MembershipRole requested,
      boolean allowed) {
    IdentityId actor = member(actorRole);
    IdentityId target = member(targetRole);
    member(MembershipRole.OWNER);

    Throwable failure =
        catchThrowable(() -> changeRole.execute(command(actor, actorRole, target, requested)));

    if (allowed) {
      assertThat(failure).isNull();
      assertThat(store.roleOf(target)).isEqualTo(requested);
      if (targetRole == requested) {
        assertThat(audit).as("no change, nothing recorded").isEmpty();
      } else {
        assertThat(audit)
            .singleElement()
            .satisfies(record -> {
              assertThat(record.action().code()).isEqualTo("membership.role_changed");
              assertThat(record.resourceType()).isEqualTo("membership");
              assertThat(record.resourceId()).isEqualTo(target.toString());
              assertThat(record.previousRole()).isEqualTo(TenantRole.valueOf(targetRole.name()));
              assertThat(record.newRole()).isEqualTo(TenantRole.valueOf(requested.name()));
              assertThat(record.context().identityId()).isEqualTo(actor);
            });
      }
    } else {
      assertThat(failure).isInstanceOf(PermissionDeniedException.class);
      assertThat(store.roleOf(target)).isEqualTo(targetRole);
      assertThat(audit).isEmpty();
      assertThat(store.updates).isZero();
    }
  }

  /** Papéis que nunca podem mudar um papel são recusados antes de qualquer transação ou lock. */
  @ParameterizedTest
  @EnumSource(
      value = MembershipRole.class,
      names = {"MANAGER", "MEMBER", "VIEWER"})
  void rolesWithoutTheActionAreRefusedBeforeTheDatabase(MembershipRole actorRole) {
    IdentityId actor = member(actorRole);

    assertThatThrownBy(() ->
            changeRole.execute(
                command(actor, actorRole, new IdentityId(UUID.randomUUID()), MembershipRole.OWNER)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(
            () -> remove.execute(removal(actor, actorRole, new IdentityId(UUID.randomUUID()))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(transactions).isEmpty();
    assertThat(store.locks).isZero();
  }

  /** Um MEMBER não pode elevar o próprio papel nem o de mais ninguém. */
  @Test
  void aMemberCannotElevateItselfOrOthers() {
    IdentityId member = member(MembershipRole.MEMBER);
    IdentityId viewer = member(MembershipRole.VIEWER);

    for (MembershipRole requested : MembershipRole.values()) {
      assertThatThrownBy(
              () -> changeRole.execute(command(member, MembershipRole.MEMBER, member, requested)))
          .isInstanceOf(PermissionDeniedException.class);
      assertThatThrownBy(
              () -> changeRole.execute(command(member, MembershipRole.MEMBER, viewer, requested)))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThat(store.roleOf(member)).isEqualTo(MembershipRole.MEMBER);
  }

  // ---------------------------------------------------------------------------------- último OWNER

  @ParameterizedTest
  @EnumSource(
      value = MembershipRole.class,
      names = {"ADMIN", "MANAGER", "MEMBER", "VIEWER"})
  void theLastOwnerCannotDemoteItselfOrBeDemoted(MembershipRole requested) {
    IdentityId owner = member(MembershipRole.OWNER);

    assertThatThrownBy(
            () -> changeRole.execute(command(owner, MembershipRole.OWNER, owner, requested)))
        .isInstanceOf(LastOwnerException.class);
    assertThat(store.roleOf(owner)).isEqualTo(MembershipRole.OWNER);
    assertThat(audit).isEmpty();
    assertThat(store.updates).isZero();
  }

  @Test
  void theLastOwnerCannotBeRemoved() {
    IdentityId owner = member(MembershipRole.OWNER);

    assertThatThrownBy(() -> remove.execute(removal(owner, MembershipRole.OWNER, owner)))
        .isInstanceOf(LastOwnerException.class);
    assertThat(store.statusOf(owner)).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(audit).isEmpty();
  }

  @Test
  void withTwoOwnersOneMayRemoveTheOtherAndThenTheLastIsProtected() {
    IdentityId ana = member(MembershipRole.OWNER);
    IdentityId bruno = member(MembershipRole.OWNER);

    remove.execute(removal(ana, MembershipRole.OWNER, bruno));

    assertThat(store.statusOf(bruno)).isEqualTo(MembershipStatus.REVOKED);
    assertThat(departures).containsExactly(bruno);
    assertThat(audit)
        .singleElement()
        .satisfies(record -> {
          assertThat(record.action().code()).isEqualTo("membership.removed");
          assertThat(record.resourceId()).isEqualTo(bruno.toString());
          assertThat(record.previousRole()).isNull();
        });
    assertThatThrownBy(() -> remove.execute(removal(ana, MembershipRole.OWNER, ana)))
        .isInstanceOf(LastOwnerException.class);
  }

  // ----------------------------------------------------------------------------- remoção por papel

  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void anAdminRemovesAnyoneButAnOwner(MembershipRole targetRole) {
    IdentityId admin = member(MembershipRole.ADMIN);
    IdentityId target = member(targetRole);
    member(MembershipRole.OWNER);

    Throwable failure =
        catchThrowable(() -> remove.execute(removal(admin, MembershipRole.ADMIN, target)));

    if (targetRole == MembershipRole.OWNER) {
      assertThat(failure).isInstanceOf(PermissionDeniedException.class);
      assertThat(store.statusOf(target)).isEqualTo(MembershipStatus.ACTIVE);
      assertThat(departures).as("a refused removal ends no membership").isEmpty();
    } else {
      assertThat(failure).isNull();
      assertThat(store.statusOf(target)).isEqualTo(MembershipStatus.REVOKED);
    }
  }

  @Test
  void aRevokedMemberCannotBeRemovedAgainNorChangeRole() {
    IdentityId owner = member(MembershipRole.OWNER);
    IdentityId gone = member(MembershipRole.MEMBER);
    remove.execute(removal(owner, MembershipRole.OWNER, gone));
    audit.clear();

    assertThatThrownBy(() -> remove.execute(removal(owner, MembershipRole.OWNER, gone)))
        .isInstanceOf(MembershipAlreadyRevokedException.class);
    assertThatThrownBy(() ->
            changeRole.execute(command(owner, MembershipRole.OWNER, gone, MembershipRole.ADMIN)))
        .isInstanceOf(MembershipAlreadyRevokedException.class);
    assertThat(audit).isEmpty();
  }

  @Test
  void anUnknownMemberIsNotFound() {
    IdentityId owner = member(MembershipRole.OWNER);
    IdentityId nobody = new IdentityId(UUID.randomUUID());

    assertThatThrownBy(() -> remove.execute(removal(owner, MembershipRole.OWNER, nobody)))
        .isInstanceOf(MemberNotFoundException.class);
    assertThatThrownBy(() ->
            changeRole.execute(command(owner, MembershipRole.OWNER, nobody, MembershipRole.ADMIN)))
        .isInstanceOf(MemberNotFoundException.class);
  }

  // --------------------------------------------------------- o autor, conferido de novo sob o lock

  /** O autor foi removido depois de a requisição ser resolvida: não tem mais acesso (404). */
  @Test
  void anActorRemovedMeanwhileIsTreatedAsWithoutAccess() {
    IdentityId admin = member(MembershipRole.ADMIN);
    IdentityId target = member(MembershipRole.MEMBER);
    member(MembershipRole.OWNER);
    store.revokeDirectly(admin);

    assertThatThrownBy(() ->
            changeRole.execute(command(admin, MembershipRole.ADMIN, target, MembershipRole.VIEWER)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThatThrownBy(() -> remove.execute(removal(admin, MembershipRole.ADMIN, target)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(store.roleOf(target)).isEqualTo(MembershipRole.MEMBER);
  }

  /** O papel do autor mudou depois de a requisição ser resolvida: o papel antigo nunca é usado. */
  @Test
  void anActorWhoseRoleChangedMeanwhileIsAConflict() {
    IdentityId admin = member(MembershipRole.ADMIN);
    IdentityId target = member(MembershipRole.MEMBER);
    member(MembershipRole.OWNER);
    store.changeRoleDirectly(admin, MembershipRole.VIEWER);

    assertThatThrownBy(() -> remove.execute(removal(admin, MembershipRole.ADMIN, target)))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);
    assertThat(store.statusOf(target)).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(audit).isEmpty();
  }

  /**
   * Uma mudança efetiva de papel entrega o papel anterior e o novo ao lado das tarefas uma vez,
   * depois do evento de auditoria dela (TSK-03); pedir o papel que o membro já tem não entrega
   * nada.
   */
  @Test
  void anEffectiveRoleChangeIsHandedToTheRoleChangedHandler() {
    IdentityId owner = member(MembershipRole.OWNER);
    IdentityId target = member(MembershipRole.MEMBER);

    changeRole.execute(command(owner, MembershipRole.OWNER, target, MembershipRole.VIEWER));
    changeRole.execute(command(owner, MembershipRole.OWNER, target, MembershipRole.VIEWER));

    assertThat(roleChangeLog).containsExactly(target + " MEMBER -> VIEWER after audit 1");
  }

  /** Se a auditoria não pode ser registrada, também nada é gravado (o executor desfaz). */
  @Test
  void anAuditFailureFailsTheWholeChange() {
    IdentityId owner = member(MembershipRole.OWNER);
    IdentityId target = member(MembershipRole.MEMBER);
    ChangeMemberRoleUseCase failing =
        new DefaultChangeMemberRoleUseCase(
            guard,
            runner,
            store,
            record -> {
              throw new IllegalStateException("audit unavailable");
            },
            invitationRevocation,
            roleChanges);

    assertThatThrownBy(() ->
            failing.execute(command(owner, MembershipRole.OWNER, target, MembershipRole.ADMIN)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(transactions).last().isEqualTo("rolled back");
  }

  // -------------------------------------------------------------------------------------- listagem

  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void theAdministrativeListIsForOwnerAdminAndManagerOnly(MembershipRole role) {
    IdentityId reader = member(role);

    Throwable failure = catchThrowable(() -> listMembers.execute(membersQuery(reader, role, 10)));

    boolean allowed =
        role == MembershipRole.OWNER
            || role == MembershipRole.ADMIN
            || role == MembershipRole.MANAGER;
    assertThat(failure == null).isEqualTo(allowed);
    if (!allowed) {
      assertThat(failure).isInstanceOf(PermissionDeniedException.class);
      assertThat(transactions).isEmpty();
    }
  }

  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void theCollaborationViewIsForEveryRoleButViewer(MembershipRole role) {
    IdentityId reader = member(role);

    Throwable failure =
        catchThrowable(() ->
            listCollaborators.execute(
                new ListCollaboratorsQuery(
                    access(reader, role), new PageRequest<>(Optional.empty(), 10))));

    assertThat(failure == null).isEqualTo(role != MembershipRole.VIEWER);
  }

  /**
   * O tamanho dessa visão (WEB-05): só os membros ativos, para os mesmos papéis. Um VIEWER recebe
   * uma resposta vazia, nunca um zero, e não custa transação nenhuma.
   */
  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void theNumberOfCollaboratorsIsKnownToWhoeverMaySeeThem(MembershipRole role) {
    IdentityId reader = member(role);
    member(MembershipRole.MEMBER);
    store.revokeDirectly(member(MembershipRole.MEMBER));

    OptionalLong seen =
        new DefaultCountCollaboratorsUseCase(guard, runner, store).execute(access(reader, role));

    if (role == MembershipRole.VIEWER) {
      assertThat(seen).isEmpty();
      assertThat(transactions).isEmpty();
    } else {
      assertThat(seen).hasValue(2);
    }
  }

  @Test
  void pagesFollowEachOtherWithoutOverlapAndTheLastHasNoContinuation() {
    IdentityId owner = member(MembershipRole.OWNER);
    for (int i = 0; i < 4; i++) {
      member(MembershipRole.MEMBER);
    }

    MemberPage first = listMembers.execute(membersQuery(owner, MembershipRole.OWNER, 2));
    MemberPage second =
        listMembers.execute(
            new ListMembersQuery(
                access(owner, MembershipRole.OWNER),
                MembershipStatus.ACTIVE,
                new PageRequest<>(first.continueAfter(), 2)));
    MemberPage third =
        listMembers.execute(
            new ListMembersQuery(
                access(owner, MembershipRole.OWNER),
                MembershipStatus.ACTIVE,
                new PageRequest<>(second.continueAfter(), 2)));

    List<IdentityId> seen = new ArrayList<>();
    Stream.of(first, second, third)
        .forEach(page -> page.members().forEach(summary -> seen.add(summary.identityId())));
    assertThat(seen).hasSize(5).doesNotHaveDuplicates();
    assertThat(first.continueAfter()).isPresent();
    assertThat(third.members()).hasSize(1);
    assertThat(third.continueAfter()).isEmpty();
    CollaboratorPage collaborators =
        listCollaborators.execute(
            new ListCollaboratorsQuery(
                access(owner, MembershipRole.OWNER), new PageRequest<>(Optional.empty(), 10)));
    assertThat(collaborators.collaborators()).containsExactlyElementsOf(seen);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private IdentityId member(MembershipRole role) {
    IdentityId identity = new IdentityId(UUID.randomUUID());
    store.rows.put(identity, Membership.grant(ORGANIZATION, identity, role));
    return identity;
  }

  private static TenantAccess access(IdentityId actor, MembershipRole role) {
    return new TenantAccess(
        new TenantContext(ORGANIZATION, actor), TenantRole.valueOf(role.name()));
  }

  private static ChangeMemberRoleCommand command(
      IdentityId actor, MembershipRole actorRole, IdentityId target, MembershipRole requested) {
    return new ChangeMemberRoleCommand(access(actor, actorRole), target, requested);
  }

  private static RemoveMemberCommand removal(
      IdentityId actor, MembershipRole actorRole, IdentityId target) {
    return new RemoveMemberCommand(access(actor, actorRole), target);
  }

  private static ListMembersQuery membersQuery(IdentityId reader, MembershipRole role, int size) {
    return new ListMembersQuery(
        access(reader, role), MembershipStatus.ACTIVE, new PageRequest<>(Optional.empty(), size));
  }

  /** Executa o trabalho e registra se ele foi confirmado ou desfeito. */
  private final class RecordingRunner implements TenantTransactionRunner {
    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      Map<IdentityId, Membership> snapshot = store.snapshot();
      transactions.add("begin");
      try {
        T result = work.get();
        transactions.add("committed");
        return result;
      } catch (RuntimeException failure) {
        store.restore(snapshot);
        transactions.add("rolled back");
        throw failure;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      return execute(context, work);
    }
  }

  /**
   * As memberships de uma organização, copiadas na leitura, para o caso de uso não poder apontar
   * para elas.
   */
  private static final class InMemoryMemberships implements MembershipRepository, MemberDirectory {
    private final Map<IdentityId, Membership> rows = new HashMap<>();
    private int locks;
    private int updates;

    MembershipRole roleOf(IdentityId identity) {
      return rows.get(identity).role();
    }

    MembershipStatus statusOf(IdentityId identity) {
      return rows.get(identity).status();
    }

    void revokeDirectly(IdentityId identity) {
      rows.get(identity).revoke();
    }

    void changeRoleDirectly(IdentityId identity, MembershipRole role) {
      rows.get(identity).changeRole(role);
    }

    Map<IdentityId, Membership> snapshot() {
      Map<IdentityId, Membership> copy = new HashMap<>();
      rows.forEach((id, row) -> copy.put(id, copy(row)));
      return copy;
    }

    void restore(Map<IdentityId, Membership> snapshot) {
      rows.clear();
      rows.putAll(snapshot);
    }

    @Override
    public void add(Membership membership) {
      rows.put(membership.identityId(), membership);
    }

    @Override
    public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
      return Optional.ofNullable(rows.get(identityId)).map(InMemoryMemberships::copy);
    }

    @Override
    public LockedMemberships lockForAdministration(
        TenantId tenantId, IdentityId actor, IdentityId target) {
      locks++;
      Set<IdentityId> owners = new HashSet<>();
      rows.values().stream()
          .filter(Membership::isActiveOwner)
          .forEach(m -> owners.add(m.identityId()));
      return new LockedMemberships(
          Optional.ofNullable(rows.get(actor)).map(InMemoryMemberships::copy),
          Optional.ofNullable(rows.get(target)).map(InMemoryMemberships::copy),
          owners);
    }

    @Override
    public void update(Membership membership) {
      updates++;
      rows.put(membership.identityId(), copy(membership));
    }

    @Override
    public List<MemberSummary> members(
        TenantId tenantId, MembershipStatus status, Optional<IdentityId> after, int size) {
      return ordered(after).stream()
          .filter(m -> m.status() == status)
          .limit(size)
          .map(m ->
              new MemberSummary(
                  m.identityId(),
                  m.role(),
                  m.status(),
                  Instant.EPOCH,
                  m.status() == MembershipStatus.REVOKED ? Instant.EPOCH : null))
          .toList();
    }

    @Override
    public List<IdentityId> activeMembers(TenantId tenantId, Optional<IdentityId> after, int size) {
      return ordered(after).stream()
          .filter(Membership::grantsAccess)
          .limit(size)
          .map(Membership::identityId)
          .toList();
    }

    @Override
    public long countActiveMembers(TenantId tenantId) {
      return rows.values().stream().filter(Membership::grantsAccess).count();
    }

    private List<Membership> ordered(Optional<IdentityId> after) {
      return rows.values().stream()
          .filter(m -> after.map(a -> m.identityId().value().compareTo(a.value()) > 0).orElse(true))
          .sorted((x, y) -> x.identityId().value().compareTo(y.identityId().value()))
          .toList();
    }

    private static Membership copy(Membership row) {
      return Membership.restore(row.tenantId(), row.identityId(), row.role(), row.status());
    }
  }
}
