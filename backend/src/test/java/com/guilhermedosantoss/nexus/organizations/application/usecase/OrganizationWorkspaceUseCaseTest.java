package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.InvalidOrganizationNameException;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationName;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationSlug;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.InvalidPreconditionException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.PreconditionRequiredException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * As organizações da pessoa ({@code ORG-03}) com a matriz de permissões real e armazenamentos em
 * memória: quem pode ler e renomear, a conferência da versão, a operação sem efeito, a nova
 * conferência de quem chama e o que vai para a auditoria. Locks, Row-Level Security e concorrência
 * estão provados no PostgreSQL em {@code OrganizationWorkspaceIntegrationTest}.
 */
class OrganizationWorkspaceUseCaseTest {

  private static final TenantId ORGANIZATION = new TenantId(UUID.randomUUID());

  private final PermissionGuard guard = new DefaultPermissionGuard(RolePermissionMatrix.standard());
  private final InMemoryOrganizations organizations = new InMemoryOrganizations();
  private final InMemoryMemberships memberships = new InMemoryMemberships();
  private final List<AuditRecord> audit = new ArrayList<>();
  private final List<String> transactions = new ArrayList<>();
  private final TenantTransactionRunner runner = new RecordingRunner();

  private GetOrganizationUseCase get;
  private UpdateOrganizationSettingsUseCase update;

  @BeforeEach
  void wire() {
    organizations.store(
        Organization.restore(
            ORGANIZATION,
            OrganizationName.of("Agência Lume"),
            OrganizationSlug.of("agencia-lume"),
            OrganizationStatus.ACTIVE,
            3));
    get = new DefaultGetOrganizationUseCase(guard, runner, organizations);
    update =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard, runner, organizations, memberships, audit::add);
  }

  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void everyMemberReadsTheOrganizationWithItsOwnRoleAndTheVersion(MembershipRole role) {
    IdentityId reader = memberships.member(role);

    OrganizationDetails details = get.execute(access(reader, role));

    assertThat(details.id()).isEqualTo(ORGANIZATION);
    assertThat(details.name()).isEqualTo("Agência Lume");
    assertThat(details.slug()).isEqualTo("agencia-lume");
    assertThat(details.version()).isEqualTo(3);
    assertThat(details.role()).isEqualTo(TenantRole.valueOf(role.name()));
  }

  /** Cenários 10 a 13: só o OWNER renomeia; os outros são recusados antes de qualquer transação. */
  @ParameterizedTest
  @EnumSource(MembershipRole.class)
  void onlyTheOwnerRenamesAndTheOthersNeverReachTheDatabase(MembershipRole role) {
    IdentityId caller = memberships.member(role);

    Throwable failure =
        catchThrowable(() -> update.execute(command(caller, role, "Lume Estúdio", 3)));

    if (role == MembershipRole.OWNER) {
      assertThat(failure).isNull();
      assertThat(organizations.current().name().value()).isEqualTo("Lume Estúdio");
      assertThat(organizations.current().version()).isEqualTo(4);
      assertThat(audit)
          .singleElement()
          .satisfies(record -> {
            assertThat(record.action().code()).isEqualTo("organization.renamed");
            assertThat(record.resourceType()).isEqualTo("organization");
            assertThat(record.resourceId()).isEqualTo(ORGANIZATION.toString());
            assertThat(record.previousRole()).isNull();
          });
    } else {
      assertThat(failure).isInstanceOf(PermissionDeniedException.class);
      assertThat(transactions).isEmpty();
      assertThat(memberships.locks).isZero();
      assertThat(organizations.current().name().value()).isEqualTo("Agência Lume");
    }
  }

  @Test
  void anOlderVersionIsRefusedAndWritesNothing() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    assertThatThrownBy(() -> update.execute(command(owner, MembershipRole.OWNER, "Outro", 2)))
        .isInstanceOf(StaleOrganizationVersionException.class);
    assertThat(organizations.renames).isZero();
    assertThat(audit).isEmpty();
  }

  /**
   * {@code API-04}: uma precondição com várias tags passa quando qualquer uma delas é a versão
   * atual, e a escrita fica amarrada à versão lida, e não a outra da lista.
   */
  @Test
  void aListContainingTheCurrentVersionRenamesFromTheVersionRead() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    OrganizationDetails details =
        update.execute(
            command(owner, MembershipRole.OWNER, "Outro", VersionCondition.anyOf(Set.of(1L, 3L))));

    assertThat(details.version()).isEqualTo(4);
    assertThat(organizations.lastExpectedVersion).isEqualTo(3);
    assertThat(audit).hasSize(1);
  }

  /**
   * {@code API-04}: precondições ausentes, curinga e inválidas são avaliadas depois do lock da
   * membership, e cada uma interrompe a mudança antes de algo ser gravado ou ir para a auditoria.
   */
  @Test
  void aMissingWildcardOrInvalidPreconditionWritesNothing() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    assertThatThrownBy(() ->
            update.execute(
                command(owner, MembershipRole.OWNER, "Outro", VersionCondition.absent())))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(() ->
            update.execute(
                command(owner, MembershipRole.OWNER, "Outro", VersionCondition.wildcard())))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(() ->
            update.execute(
                command(owner, MembershipRole.OWNER, "Outro", VersionCondition.invalid())))
        .isInstanceOf(InvalidPreconditionException.class);
    assertThat(memberships.locks).isEqualTo(3);
    assertThat(organizations.renames).isZero();
    assertThat(audit).isEmpty();
  }

  /**
   * RFC 9110, seção 13.2.1: uma requisição que a matriz de permissões recusa é recusada do mesmo
   * jeito com ou sem precondição. Um membro sem a permissão e sem {@code If-Match} recebe a
   * negação, e não {@code 428}, e nunca chega ao banco.
   */
  @Test
  void aRefusedPermissionWinsOverAMissingPrecondition() {
    IdentityId member = memberships.member(MembershipRole.MEMBER);

    assertThatThrownBy(() ->
            update.execute(
                command(member, MembershipRole.MEMBER, "Outro", VersionCondition.absent())))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(transactions).isEmpty();
  }

  /**
   * A conferência atômica do armazenamento é a garantia: uma mudança confirmada depois da leitura
   * ainda vence.
   */
  @Test
  void aChangeCommittedAfterTheReadMakesTheStoreRefuseTheWrite() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);
    organizations.moveVersionOnNextRename = true;

    assertThatThrownBy(() -> update.execute(command(owner, MembershipRole.OWNER, "Outro", 3)))
        .isInstanceOf(StaleOrganizationVersionException.class);
    assertThat(audit).isEmpty();
    assertThat(transactions).last().isEqualTo("rolled back");
  }

  @Test
  void askingForTheCurrentNameChangesAndRecordsNothing() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    OrganizationDetails details =
        update.execute(command(owner, MembershipRole.OWNER, "  Agência   Lume ", 3));

    assertThat(details.version()).isEqualTo(3);
    assertThat(organizations.renames).isZero();
    assertThat(audit).isEmpty();
  }

  /**
   * Uma precondição velha é relatada mesmo quando o nome não mudaria: quem chama decidiu sobre uma
   * organização desatualizada e tem de lê-la de novo, em vez de ouvir "feito".
   */
  @Test
  void aStaleVersionIsReportedEvenForTheCurrentName() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    assertThatThrownBy(
            () -> update.execute(command(owner, MembershipRole.OWNER, "Agência Lume", 2)))
        .isInstanceOf(StaleOrganizationVersionException.class);
    assertThat(audit).isEmpty();
  }

  /**
   * A leitura pergunta à matriz de permissões; uma matriz que recusasse a interromperia antes de
   * ler.
   */
  @Test
  void theReadIsDecidedByThePermissionGuard() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);
    GetOrganizationUseCase guarded =
        new DefaultGetOrganizationUseCase(new RefusingGuard(), runner, organizations);

    assertThatThrownBy(() -> guarded.execute(access(owner, MembershipRole.OWNER)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(transactions).isEmpty();
  }

  @Test
  void anInvalidNameIsRefusedBeforeTheDatabase() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);

    assertThatThrownBy(() -> update.execute(command(owner, MembershipRole.OWNER, "   ", 3)))
        .isInstanceOf(InvalidOrganizationNameException.class);
    assertThat(transactions).isEmpty();
  }

  /** Cenário 24: o OWNER perdeu o papel depois de a requisição ser resolvida. */
  @Test
  void anOwnerDemotedOrRemovedMeanwhileCannotRename() {
    IdentityId demoted = memberships.member(MembershipRole.OWNER);
    IdentityId removed = memberships.member(MembershipRole.OWNER);
    memberships.member(MembershipRole.OWNER);
    memberships.changeRole(demoted, MembershipRole.ADMIN);
    memberships.revoke(removed);

    assertThatThrownBy(() -> update.execute(command(demoted, MembershipRole.OWNER, "Outro", 3)))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);
    assertThatThrownBy(() -> update.execute(command(removed, MembershipRole.OWNER, "Outro", 3)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(organizations.renames).isZero();
  }

  /** Cenário 15: uma falha de auditoria derruba a mudança inteira; o executor a desfaz. */
  @Test
  void anAuditFailureFailsTheChange() {
    IdentityId owner = memberships.member(MembershipRole.OWNER);
    UpdateOrganizationSettingsUseCase failing =
        new DefaultUpdateOrganizationSettingsUseCase(
            guard,
            runner,
            organizations,
            memberships,
            record -> {
              throw new IllegalStateException("audit unavailable");
            });

    assertThatThrownBy(() -> failing.execute(command(owner, MembershipRole.OWNER, "Outro", 3)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(transactions).last().isEqualTo("rolled back");
    assertThat(organizations.current().name().value()).isEqualTo("Agência Lume");
  }

  /** A lista é a resposta da consulta para o emissor e o subject da sessão, e mais nada. */
  @Test
  void theListComesFromTheLookupForThePersonOfTheSession() {
    List<String> asked = new ArrayList<>();
    MyOrganization one =
        new MyOrganization(
            ORGANIZATION,
            "Agência Lume",
            "agencia-lume",
            OrganizationStatus.ACTIVE,
            TenantRole.MEMBER);
    ListMyOrganizationsUseCase list =
        new DefaultListMyOrganizationsUseCase((issuer, subject) -> {
          asked.add(issuer + "|" + subject);
          return List.of(one);
        });

    List<MyOrganization> result =
        list.execute(
            new AuthenticatedIdentity(
                new IdentityId(UUID.randomUUID()), "https://issuer.test", "subject-1"));

    assertThat(result).containsExactly(one);
    assertThat(asked).containsExactly("https://issuer.test|subject-1");
  }

  private static TenantAccess access(IdentityId identity, MembershipRole role) {
    return new TenantAccess(
        new TenantContext(ORGANIZATION, identity), TenantRole.valueOf(role.name()));
  }

  private static UpdateOrganizationSettingsCommand command(
      IdentityId caller, MembershipRole role, String name, long version) {
    return command(caller, role, name, VersionCondition.anyOf(Set.of(version)));
  }

  private static UpdateOrganizationSettingsCommand command(
      IdentityId caller, MembershipRole role, String name, VersionCondition condition) {
    return new UpdateOrganizationSettingsCommand(access(caller, role), name, condition);
  }

  /**
   * Executa o trabalho e restaura os armazenamentos quando ele falha, como faria uma transação
   * desfeita.
   */
  private final class RecordingRunner implements TenantTransactionRunner {
    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      Organization before = organizations.current();
      transactions.add("begin");
      try {
        T result = work.get();
        transactions.add("committed");
        return result;
      } catch (RuntimeException failure) {
        organizations.store(before);
        transactions.add("rolled back");
        throw failure;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      return execute(context, work);
    }
  }

  /** Uma organização; a renomeação compara a versão como o comando SQL faz. */
  private static final class InMemoryOrganizations implements OrganizationRepository {
    private Organization stored;
    private int renames;
    private long lastExpectedVersion = -1;
    private boolean moveVersionOnNextRename;

    Organization current() {
      return stored;
    }

    void store(Organization organization) {
      stored = organization;
    }

    @Override
    public void add(Organization organization) {
      stored = organization;
    }

    @Override
    public Optional<Organization> findById(TenantId id) {
      return Optional.of(copy(stored, stored.name(), stored.version()));
    }

    @Override
    public OptionalLong rename(TenantId id, OrganizationName name, long expectedVersion) {
      lastExpectedVersion = expectedVersion;
      if (moveVersionOnNextRename) {
        stored = copy(stored, stored.name(), stored.version() + 1);
        moveVersionOnNextRename = false;
      }
      if (stored.version() != expectedVersion) {
        return OptionalLong.empty();
      }
      renames++;
      stored = copy(stored, name, expectedVersion + 1);
      return OptionalLong.of(expectedVersion + 1);
    }

    private static Organization copy(Organization from, OrganizationName name, long version) {
      return Organization.restore(from.id(), name, from.slug(), from.status(), version);
    }
  }

  /** As memberships da organização, travadas do jeito que o repositório real as devolve. */
  private static final class InMemoryMemberships implements MembershipRepository {
    private final Map<IdentityId, Membership> rows = new HashMap<>();
    private int locks;

    IdentityId member(MembershipRole role) {
      IdentityId identity = new IdentityId(UUID.randomUUID());
      rows.put(identity, Membership.grant(ORGANIZATION, identity, role));
      return identity;
    }

    void changeRole(IdentityId identity, MembershipRole role) {
      rows.get(identity).changeRole(role);
    }

    void revoke(IdentityId identity) {
      rows.get(identity).revoke();
    }

    @Override
    public void add(Membership membership) {
      rows.put(membership.identityId(), membership);
    }

    @Override
    public Optional<Membership> find(TenantId tenantId, IdentityId identityId) {
      return Optional.ofNullable(rows.get(identityId));
    }

    @Override
    public LockedMemberships lockForAdministration(
        TenantId tenantId, IdentityId actor, IdentityId target) {
      locks++;
      Set<IdentityId> owners =
          rows.values().stream()
              .filter(Membership::isActiveOwner)
              .map(Membership::identityId)
              .collect(Collectors.toSet());
      return new LockedMemberships(
          Optional.ofNullable(rows.get(actor)), Optional.ofNullable(rows.get(target)), owners);
    }

    @Override
    public void update(Membership membership) {
      throw new AssertionError("a settings change never writes a membership");
    }
  }

  /**
   * Uma guarda que recusa toda decisão, para provar que a leitura lhe pergunta antes de qualquer
   * outra coisa.
   */
  private static final class RefusingGuard implements PermissionGuard {

    @Override
    public com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision decide(
        com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess access,
        com.guilhermedosantoss.nexus.shared.domain.authorization.Permission permission,
        com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts facts) {
      return com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision
          .DENIED_FOR_ROLE;
    }

    @Override
    public com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision
        decideForRole(
            com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole role,
            com.guilhermedosantoss.nexus.shared.domain.authorization.Permission permission,
            com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts facts) {
      return com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision
          .DENIED_FOR_ROLE;
    }
  }
}
