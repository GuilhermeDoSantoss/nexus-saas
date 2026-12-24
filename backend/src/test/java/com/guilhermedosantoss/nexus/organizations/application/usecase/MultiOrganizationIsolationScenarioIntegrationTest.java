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
 * One scenario, every multi-organization guarantee, through the production use cases ({@code
 * ISO-05}).
 *
 * <p>The SQL-level suites ({@code BusinessTablesIsolationIntegrationTest}, the catalog verifiers)
 * prove what the database refuses. This suite proves what a person can reach through the
 * application, which is where a too-permissive resolver or a missing permission check would show:
 * each refusal is paired with the same person's legitimate access elsewhere, so a suite that passes
 * because everything is denied is impossible.
 *
 * <pre>
 *   Organization A     ana OWNER (provisioned it), carla removed by ana
 *   Organization B     bruno OWNER (provisioned it), ana MEMBER
 *   Organization C     ana OWNER (provisioned it), then SUSPENDED
 *   davi               registered, no organization
 * </pre>
 *
 * <p>Provisioning and member removal run through their use cases. Joining B and suspending C have
 * no production operation yet (invitations, {@code ACC-03}/{@code ACC-04}; suspension, {@code
 * ORG-04}): they are stored the way those operations will store them, by the shared scenario
 * helper.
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
   * Builds the scenario once. Carla's removal is done by Ana through the member administration use
   * case after checking that Carla could reach A before it: the later refusal is then caused by the
   * removal, not by a scenario that never granted her anything.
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

  /** Items 6 and 7: each person lists exactly their own organizations, with the role in each. */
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
   * Items 1, 2, 3, 5 and 17: OWNER of A, Ana administers A; in B she is a MEMBER and gets exactly
   * what a MEMBER gets there, never what she is in A.
   */
  @Test
  void theOwnerOfAAdministersAAndIsOnlyAMemberInB() {
    TenantAccess anaInA = resolver.resolve(ana, a);
    TenantAccess anaInB = resolver.resolve(ana, b);
    assertThat(anaInA.role()).isEqualTo(TenantRole.OWNER);
    assertThat(anaInB.role()).isEqualTo(TenantRole.MEMBER);

    // Positive controls: what Ana may do in each organization, she does.
    assertThat(activeMembers(anaInA)).containsExactly(ana.identityId());
    assertThat(
            listCollaborators
                .execute(new ListCollaboratorsQuery(anaInB, FIRST_PAGE))
                .collaborators())
        .containsExactlyInAnyOrder(ana.identityId(), bruno.identityId());

    // Negative: none of her A privileges follow her into B.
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

    // B is unchanged: Bruno is still its only OWNER and its name is its own.
    TenantAccess brunoInB = resolver.resolve(bruno, b);
    assertThat(activeMembers(brunoInB)).hasSize(2);
    assertThat(listMine.execute(bruno).getFirst().name()).isEqualTo("Empresa B");
  }

  /** Item 1: Bruno owns B and does not exist for A; Davi exists for no organization. */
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
   * Item 6: Carla's membership was revoked by Ana; it authorizes nothing, and is kept as history.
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
   * Item 7: the suspended organization is listed with its status and cannot be opened, even by its
   * OWNER; Ana's other organizations are unaffected.
   */
  @Test
  void aSuspendedOrganizationCannotBeOpenedWhileTheOthersWork() {
    assertThat(catchThrowable(() -> resolver.resolve(ana, c)))
        .isInstanceOf(TenantSuspendedException.class);
    assertThat(resolver.resolve(ana, a).role()).isEqualTo(TenantRole.OWNER);
    assertThat(resolver.resolve(ana, b).role()).isEqualTo(TenantRole.MEMBER);
  }

  /**
   * Item 12: Ana reading A and Bruno reading B at the same time, many times over, through the
   * application pool: every answer belongs to the organization that was asked.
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
   * Item 15: replaying a provisioning key returns the same organization to its owner and reveals
   * nothing to another person who happens to send the same key.
   */
  @Test
  void anIdempotencyKeyIsScopedToThePersonWhoSentIt() {
    // Two people of their own, so that the organizations created here change nobody's list above.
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
   * Items 14 and 16: every subscription, usage counter and audit event written while building the
   * scenario carries its own organization, and every audit actor is someone who acted there. Read
   * by the superuser, because the runtime role cannot read these tables at all.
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
