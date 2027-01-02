package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateOrganizationInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListCollaboratorsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListMembersQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.UpdateOrganizationSettingsCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Um cenário, todas as garantias entre organizações, pelos casos de uso de produção ({@code
 * ISO-05}).
 *
 * <p>As suítes no nível do SQL ({@code BusinessTablesIsolationIntegrationTest}, os verificadores do
 * catálogo) provam o que o banco recusa. Esta prova o que uma pessoa consegue alcançar pela
 * aplicação, que é onde um resolvedor permissivo demais ou uma conferência de permissão ausente
 * apareceria: cada recusa vem ao lado do acesso legítimo da mesma pessoa em outro lugar, então uma
 * suíte que passa porque tudo é negado é impossível.
 *
 * <pre>
 *   Organização A      ana OWNER (ela a criou), carla removida por ana
 *   Organização B      bruno OWNER (ele a criou), ana MEMBER
 *   Organização C      ana OWNER (ela a criou), depois SUSPENDED
 *   davi               registrado, sem organização
 * </pre>
 *
 * <p>A criação e a remoção de membro passam pelos casos de uso delas. A entrada em B e a suspensão
 * de C não são o que se testa aqui (os convites estão provados em {@code ACC-03} e {@code ACC-04},
 * e a suspensão em {@code ORG-04}): o auxiliar de cenários compartilhado as grava do jeito que
 * essas operações as gravam.
 */
@IntegrationTest
class MultiOrganizationIsolationScenarioIntegrationTest {

  private static final PageRequest<IdentityId> FIRST_PAGE =
      new PageRequest<>(Optional.empty(), PageRequest.MAX_SIZE);

  private static AuthenticatedIdentity ana;
  private static AuthenticatedIdentity bruno;
  private static AuthenticatedIdentity carla;
  private static AuthenticatedIdentity davi;
  private static TenantId a;
  private static TenantId b;
  private static TenantId c;

  @Autowired private TenantAccessResolver resolver;
  @Autowired private ListMyOrganizationsUseCase listMine;
  @Autowired private ListMembersUseCase listMembers;
  @Autowired private ListCollaboratorsUseCase listCollaborators;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private UpdateOrganizationSettingsUseCase updateSettings;
  @Autowired private CreateOrganizationUseCase createOrganization;
  @Autowired private IdentityRegistry identities;

  /**
   * Monta o cenário uma vez. A remoção de Carla é feita por Ana pelo caso de uso da administração
   * de membros, depois de conferir que Carla chegava a A antes dela: a recusa posterior é então
   * causada pela remoção, e não por um cenário que nunca lhe concedeu nada.
   */
  @BeforeAll
  static void buildTheScenario(
      @Autowired CreateOrganizationUseCase create,
      @Autowired IdentityRegistry registry,
      @Autowired TenantAccessResolver resolve,
      @Autowired RemoveMemberUseCase remove,
      @Autowired OrganizationRepository organizations,
      @Autowired MembershipRepository memberships,
      @Autowired TenantTransactionRunner transactions)
      throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    ana = register(registry, "ana");
    bruno = register(registry, "bruno");
    carla = register(registry, "carla");
    davi = register(registry, "davi");
    a = provision(create, ana, "Empresa A").id();
    b = provision(create, bruno, "Empresa B").id();
    c = provision(create, ana, "Empresa C").id();
    scenario.grant(b, ana.identityId(), MembershipRole.MEMBER);
    scenario.grant(a, carla.identityId(), MembershipRole.MEMBER);
    assertThat(resolve.resolve(carla, a).role()).isEqualTo(TenantRole.MEMBER);
    remove.execute(new RemoveMemberCommand(resolve.resolve(ana, a), carla.identityId()));
    TenantAccessScenario.suspend(c);
  }

  /**
   * Itens 6 e 7: cada pessoa lista exatamente as próprias organizações, com o papel em cada uma.
   */
  @Test
  void eachPersonListsExactlyTheirOwnOrganizationsWithTheRoleOfEach() {
    assertThat(listMine.execute(ana))
        .extracting(MyOrganization::id, MyOrganization::role, MyOrganization::status)
        .containsExactlyInAnyOrder(
            tuple(a, TenantRole.OWNER, OrganizationStatus.ACTIVE),
            tuple(b, TenantRole.MEMBER, OrganizationStatus.ACTIVE),
            tuple(c, TenantRole.OWNER, OrganizationStatus.SUSPENDED));
    assertThat(listMine.execute(bruno)).extracting(MyOrganization::id).containsExactly(b);
    assertThat(listMine.execute(carla)).as("removed from A, member of nothing").isEmpty();
    assertThat(listMine.execute(davi)).isEmpty();
  }

  /**
   * Itens 1, 2, 3, 5 e 17: OWNER de A, Ana administra A; em B ela é MEMBER e recebe exatamente o
   * que um MEMBER recebe lá, nunca o que ela é em A.
   */
  @Test
  void theOwnerOfAAdministersAAndIsOnlyAMemberInB() {
    TenantAccess anaInA = resolver.resolve(ana, a);
    TenantAccess anaInB = resolver.resolve(ana, b);
    assertThat(anaInA.role()).isEqualTo(TenantRole.OWNER);
    assertThat(anaInB.role()).isEqualTo(TenantRole.MEMBER);

    // Controles positivos: o que Ana pode fazer em cada organização, ela faz.
    assertThat(activeMembers(anaInA)).containsExactly(ana.identityId());
    assertThat(
            listCollaborators
                .execute(new ListCollaboratorsQuery(anaInB, FIRST_PAGE))
                .collaborators())
        .containsExactlyInAnyOrder(ana.identityId(), bruno.identityId());

    // Negativo: nenhum dos privilégios dela em A a acompanha em B.
    assertThat(
            catchThrowable(() ->
                listMembers.execute(
                    new ListMembersQuery(anaInB, MembershipStatus.ACTIVE, FIRST_PAGE))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(
            catchThrowable(() ->
                changeRole.execute(
                    new ChangeMemberRoleCommand(
                        anaInB, bruno.identityId(), MembershipRole.VIEWER))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(
            catchThrowable(
                () -> removeMember.execute(new RemoveMemberCommand(anaInB, bruno.identityId()))))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(
            catchThrowable(() ->
                updateSettings.execute(
                    new UpdateOrganizationSettingsCommand(
                        anaInB, "Tomada por Ana", VersionCondition.anyOf(Set.of(0L))))))
        .isInstanceOf(PermissionDeniedException.class);

    // B não mudou: Bruno continua o único OWNER, e o nome dela é o próprio.
    TenantAccess brunoInB = resolver.resolve(bruno, b);
    assertThat(activeMembers(brunoInB)).hasSize(2);
    assertThat(listMine.execute(bruno).getFirst().name()).isEqualTo("Empresa B");
  }

  /** Item 1: Bruno é dono de B e não existe para A; Davi não existe para organização nenhuma. */
  @Test
  void peopleWithoutAMembershipCannotEvenConfirmThatAnOrganizationExists() {
    assertThat(resolver.resolve(bruno, b).role()).isEqualTo(TenantRole.OWNER);
    for (TenantId organization : List.of(a, c)) {
      assertThat(catchThrowable(() -> resolver.resolve(bruno, organization)))
          .isInstanceOf(TenantNotFoundException.class);
    }
    for (TenantId organization : List.of(a, b, c, new TenantId(UUID.randomUUID()))) {
      assertThat(catchThrowable(() -> resolver.resolve(davi, organization)))
          .as("same answer for a real and a made-up organization")
          .isInstanceOf(TenantNotFoundException.class);
    }
  }

  /**
   * Item 6: a membership de Carla foi revogada por Ana; não autoriza nada e é mantida como
   * histórico.
   */
  @Test
  void aRevokedMembershipAuthorizesNothing() {
    assertThat(catchThrowable(() -> resolver.resolve(carla, a)))
        .isInstanceOf(TenantNotFoundException.class);
    TenantAccess anaInA = resolver.resolve(ana, a);
    assertThat(
            listMembers
                .execute(new ListMembersQuery(anaInA, MembershipStatus.REVOKED, FIRST_PAGE))
                .members())
        .extracting(MemberSummary::identityId)
        .containsExactly(carla.identityId());
  }

  /**
   * Item 7: a organização suspensa é listada com a situação dela e não pode ser aberta, nem pelo
   * OWNER; as outras organizações de Ana não são afetadas.
   */
  @Test
  void aSuspendedOrganizationCannotBeOpenedWhileTheOthersWork() {
    assertThat(catchThrowable(() -> resolver.resolve(ana, c)))
        .isInstanceOf(TenantSuspendedException.class);
    assertThat(resolver.resolve(ana, a).role()).isEqualTo(TenantRole.OWNER);
    assertThat(resolver.resolve(ana, b).role()).isEqualTo(TenantRole.MEMBER);
  }

  /**
   * Item 12: Ana lendo A e Bruno lendo B ao mesmo tempo, muitas vezes, pelo pool da aplicação: toda
   * resposta é da organização que foi pedida.
   */
  @Test
  void concurrentReadsOfDifferentOrganizationsNeverCross() throws Exception {
    TenantAccess anaInA = resolver.resolve(ana, a);
    TenantAccess brunoInB = resolver.resolve(bruno, b);
    Set<IdentityId> membersOfA = Set.copyOf(activeMembers(anaInA));
    Set<IdentityId> membersOfB = Set.copyOf(activeMembers(brunoInB));
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<Boolean>> answers = new ArrayList<>();
      for (int round = 0; round < 40; round++) {
        answers.add(pool.submit(sameAs(anaInA, membersOfA)));
        answers.add(pool.submit(sameAs(brunoInB, membersOfB)));
      }
      for (Future<Boolean> answer : answers) {
        assertThat(answer.get()).isTrue();
      }
    } finally {
      pool.shutdownNow();
    }
  }

  /**
   * Item 15: repetir uma chave de criação devolve a mesma organização à dona dela e não revela nada
   * a outra pessoa que por acaso envie a mesma chave.
   */
  @Test
  void anIdempotencyKeyIsScopedToThePersonWhoSentIt() {
    // Duas pessoas próprias, para as organizações criadas aqui não mudarem a lista de ninguém
    // acima.
    AuthenticatedIdentity fabio = register(identities, "fabio");
    AuthenticatedIdentity eva = register(identities, "eva");
    String key = UUID.randomUUID().toString();
    CreateOrganizationInput request = new CreateOrganizationInput(fabio, key, "Empresa D", slug());
    CreatedOrganization first = createOrganization.execute(request);
    CreatedOrganization replay = createOrganization.execute(request);
    CreatedOrganization evasOwn =
        createOrganization.execute(new CreateOrganizationInput(eva, key, "Empresa E", slug()));

    assertThat(replay.replayed()).isTrue();
    assertThat(replay.id()).isEqualTo(first.id());
    assertThat(evasOwn.replayed()).isFalse();
    assertThat(evasOwn.id()).isNotEqualTo(first.id());
    assertThat(catchThrowable(() -> resolver.resolve(eva, first.id())))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /**
   * Itens 14 e 16: toda assinatura, contador de uso e evento de auditoria gravado ao montar o
   * cenário leva a própria organização, e todo autor da auditoria é alguém que agiu ali. Lido pelo
   * superusuário, porque a role de runtime não pode ler estas tabelas de uma vez.
   */
  @Test
  void entitlementsAndAuditStayWithTheirOrganization() throws SQLException {
    for (TenantId organization : List.of(a, b, c)) {
      assertThat(
              count("select count(*) from public.subscriptions where tenant_id = ?", organization))
          .isEqualTo(1);
      assertThat(count("select count(*) from public.usage where tenant_id = ?", organization))
          .isEqualTo(1);
    }
    assertThat(actorsOfAudit(a)).containsOnly(ana.identityId().value());
    assertThat(actorsOfAudit(b)).containsOnly(bruno.identityId().value());
    assertThat(actorsOfAudit(c)).containsOnly(ana.identityId().value());
    assertThat(
            count(
                "select count(*) from public.audit_events where tenant_id = ?"
                    + " and action = 'membership.removed'",
                a))
        .isEqualTo(1);
  }

  private Callable<Boolean> sameAs(TenantAccess access, Set<IdentityId> expected) {
    return () -> Set.copyOf(activeMembers(access)).equals(expected);
  }

  private List<IdentityId> activeMembers(TenantAccess access) {
    return listMembers
        .execute(new ListMembersQuery(access, MembershipStatus.ACTIVE, FIRST_PAGE))
        .members()
        .stream()
        .map(MemberSummary::identityId)
        .toList();
  }

  private static CreatedOrganization provision(
      CreateOrganizationUseCase create, AuthenticatedIdentity owner, String name) {
    return create.execute(
        new CreateOrganizationInput(owner, UUID.randomUUID().toString(), name, slug()));
  }

  private static AuthenticatedIdentity register(IdentityRegistry registry, String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        registry.register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject)).identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static String slug() {
    return "scenario-" + UUID.randomUUID().toString().substring(0, 13);
  }

  private static long count(String sql, TenantId organization) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, organization.value());
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getLong(1);
      }
    }
  }

  private static List<UUID> actorsOfAudit(TenantId organization) throws SQLException {
    List<UUID> actors = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select actor_identity_id from public.audit_events where tenant_id = ?")) {
      statement.setObject(1, organization.value());
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          actors.add(rows.getObject(1, UUID.class));
        }
      }
    }
    return actors;
  }
}
