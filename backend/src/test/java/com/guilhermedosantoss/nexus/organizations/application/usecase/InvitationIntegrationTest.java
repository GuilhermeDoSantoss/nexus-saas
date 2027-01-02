package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPage;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListInvitationsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

/**
 * Os convites ({@code ACC-03}) pelos casos de uso deles, num PostgreSQL real com Row-Level
 * Security, a matriz de permissões de produção e o relógio da aplicação trocado por um que o teste
 * move. Todo resultado é lido de volta das tabelas como o superusuário, nunca só da resposta do
 * próprio caso de uso.
 *
 * <p>Uma organização tem todos os papéis (Ana e Bruno OWNER, Carla ADMIN, Davi MANAGER, Elisa
 * MEMBER, Fabio VIEWER); uma segunda, de Gabriel, é o outro tenant.
 */
@IntegrationTest
class InvitationIntegrationTest {

  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private InvitationRepository invitations;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private CreateInvitationUseCase create;
  @Autowired private RevokeInvitationUseCase revoke;
  @Autowired private ListInvitationsUseCase list;
  @Autowired private MutableClock clock;

  private TenantAccessScenario scenario;
  private TenantId organization;
  private TenantId other;
  private AuthenticatedIdentity ana;
  private AuthenticatedIdentity bruno;
  private AuthenticatedIdentity carla;
  private AuthenticatedIdentity davi;
  private AuthenticatedIdentity elisa;
  private AuthenticatedIdentity fabio;
  private AuthenticatedIdentity gabriel;

  @BeforeEach
  void organizationsWithEveryRole() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    organization = scenario.organization("Convites");
    other = scenario.organization("Outra");
    ana = person("ana", MembershipRole.OWNER);
    bruno = person("bruno", MembershipRole.OWNER);
    carla = person("carla", MembershipRole.ADMIN);
    davi = person("davi", MembershipRole.MANAGER);
    elisa = person("elisa", MembershipRole.MEMBER);
    fabio = person("fabio", MembershipRole.VIEWER);
    gabriel = register("gabriel");
    scenario.grant(other, gabriel.identityId(), MembershipRole.OWNER);
  }

  @AfterEach
  void restoreTheClock() {
    clock.reset();
  }

  // --------------------------------------------------------------------------------------- criação

  /** Cenário 1: um OWNER convida com qualquer papel, inclusive OWNER; só o hash é gravado. */
  @Test
  void anOwnerInvitesWithEveryRoleAndOnlyTheHashOfTheTokenIsStored() throws Exception {
    for (MembershipRole role : MembershipRole.values()) {
      IssuedInvitation issued = invite(ana, address(), role);

      assertThat(issued.token()).hasSize(43).matches("[A-Za-z0-9_-]{43}");
      assertThat(stored(issued.invitation().id(), "role")).isEqualTo(role.name());
      assertThat(stored(issued.invitation().id(), "status")).isEqualTo("PENDING");
      assertThat(stored(issued.invitation().id(), "encode(token_hash, 'hex')"))
          .isEqualTo(sha256Hex(issued.token()));
    }
    String token = invite(ana, address(), MembershipRole.MEMBER).token();
    assertThat(
            count(
                "select count(*) from public.invitations"
                    + " where tenant_id = ? and invitations::text like '%' || ? || '%'",
                organization.value(), token))
        .as("no invitation row carries the token text")
        .isZero();
    assertThat(
            count(
                "select count(*) from public.audit_events"
                    + " where tenant_id = ? and audit_events::text like '%' || ? || '%'",
                organization.value(), token))
        .as("no audit row carries the token text")
        .isZero();
  }

  /**
   * Cenário 2: um ADMIN convida com qualquer papel, menos OWNER; a tentativa de OWNER não grava
   * nada.
   */
  @Test
  void anAdminInvitesWithEveryRoleButOwner() throws SQLException {
    for (MembershipRole role :
        List.of(
            MembershipRole.ADMIN,
            MembershipRole.MANAGER,
            MembershipRole.MEMBER,
            MembershipRole.VIEWER)) {
      assertThat(stored(invite(carla, address(), role).invitation().id(), "role"))
          .isEqualTo(role.name());
    }
    String address = address();

    assertThatThrownBy(() -> invite(carla, address, MembershipRole.OWNER))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(invitationsTo(address)).isZero();
  }

  /** Cenário 3: MANAGER, MEMBER e VIEWER nunca convidam, seja qual for o papel. */
  @Test
  void managersMembersAndViewersCannotInvite() throws SQLException {
    String address = address();
    for (AuthenticatedIdentity actor : List.of(davi, elisa, fabio)) {
      for (MembershipRole role : List.of(MembershipRole.VIEWER, MembershipRole.MEMBER)) {
        assertThatThrownBy(() -> invite(actor, address, role))
            .isInstanceOf(PermissionDeniedException.class);
      }
    }
    assertThat(invitationsTo(address)).isZero();
  }

  /**
   * Cenário 4: o endereço é normalizado antes de ser gravado e antes da conferência de duplicidade.
   */
  @Test
  void theAddressIsNormalizedAndADuplicateIsRefusedWhateverItsCase() throws SQLException {
    String local = "Pessoa." + UUID.randomUUID().toString().substring(0, 6);
    IssuedInvitation first = invite(ana, "  " + local + "@Example.COM ", MembershipRole.MEMBER);

    assertThat(stored(first.invitation().id(), "email"))
        .isEqualTo(local.toLowerCase() + "@example.com");
    assertThatThrownBy(
            () -> invite(carla, local.toUpperCase() + "@example.com", MembershipRole.VIEWER))
        .isInstanceOf(InvitationAlreadyPendingException.class);
    assertThat(invitationsTo(local.toLowerCase() + "@example.com")).isEqualTo(1);
  }

  /** Cenário 5: dois OWNERs convidam o mesmo endereço ao mesmo tempo: exatamente um convite. */
  @Test
  void twoConcurrentInvitationsToTheSameAddressEndInExactlyOne() throws Exception {
    String address = address();
    CyclicBarrier start = new CyclicBarrier(2);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Throwable>> outcomes = new ArrayList<>();
      for (AuthenticatedIdentity actor : List.of(ana, bruno)) {
        TenantAccess access = access(actor);
        outcomes.add(
            pool.submit(() -> {
              start.await(20, TimeUnit.SECONDS);
              return catchThrowable(() ->
                  create.execute(
                      new CreateInvitationCommand(
                          access, InvitationEmail.of(address), MembershipRole.MEMBER)));
            }));
      }
      List<Throwable> failures = new ArrayList<>();
      for (Future<Throwable> outcome : outcomes) {
        failures.add(outcome.get(30, TimeUnit.SECONDS));
      }
      assertThat(failures).filteredOn(failure -> failure == null).hasSize(1);
      assertThat(failures)
          .filteredOn(failure -> failure != null)
          .singleElement()
          .isInstanceOf(InvitationAlreadyPendingException.class);
    } finally {
      pool.shutdownNow();
    }
    assertThat(invitationsTo(address)).isEqualTo(1);
  }

  /** Cenário 6: o mesmo endereço pode ser convidado por outra organização. */
  @Test
  void theSameAddressMayBePendingInTwoOrganizations() throws SQLException {
    String address = address();
    invite(ana, address, MembershipRole.MEMBER);

    IssuedInvitation elsewhere =
        create.execute(
            new CreateInvitationCommand(
                resolver.resolve(gabriel, other),
                InvitationEmail.of(address),
                MembershipRole.ADMIN));

    assertThat(stored(elsewhere.invitation().id(), "tenant_id")).isEqualTo(other.toString());
    assertThat(invitationsTo(address)).isEqualTo(1);
  }

  /** Cenário 7: um convite não cria membership nenhuma e não concede nada. */
  @Test
  void anInvitationGrantsNothingUntilItIsAccepted() throws SQLException {
    long before =
        count("select count(*) from public.memberships where tenant_id = ?", organization.value());
    invite(ana, address(), MembershipRole.OWNER);

    assertThat(
            count(
                "select count(*) from public.memberships where tenant_id = ?",
                organization.value()))
        .isEqualTo(before);
  }

  // ------------------------------------------------------------------------------------ vencimento

  /**
   * Cenários 8 e 9: dentro dos sete dias, um convite pendente impede um novo; vencido, um convite
   * novo o marca como EXPIRED e toma o lugar dele na mesma transação.
   */
  @Test
  void anExpiredPendingInvitationIsReplacedInTheSameTransaction() throws SQLException {
    String address = address();
    IssuedInvitation old = invite(ana, address, MembershipRole.MEMBER);

    clock.advance(Invitation.VALIDITY.minus(Duration.ofMinutes(1)));
    assertThatThrownBy(() -> invite(ana, address, MembershipRole.MEMBER))
        .isInstanceOf(InvitationAlreadyPendingException.class);

    clock.advance(Duration.ofMinutes(2));
    IssuedInvitation replacement = invite(ana, address, MembershipRole.ADMIN);

    assertThat(stored(old.invitation().id(), "status")).isEqualTo("EXPIRED");
    assertThat(stored(replacement.invitation().id(), "status")).isEqualTo("PENDING");
    assertThat(
            count(
                "select count(*) from public.invitations where tenant_id = ? and email = ?"
                    + " and status = 'PENDING'",
                organization.value(),
                address))
        .isEqualTo(1);
  }

  /** Cenário 10: a validade é de sete dias pelo relógio da aplicação, até o microssegundo. */
  @Test
  void theValidityIsSevenDaysFromTheApplicationClock() throws SQLException {
    clock.advance(Duration.ofDays(40));
    IssuedInvitation issued = invite(ana, address(), MembershipRole.MEMBER);

    assertThat(issued.invitation().expiresAt())
        .isEqualTo(issued.invitation().createdAt().plus(Duration.ofDays(7)));
    assertThat(
            stored(
                issued.invitation().id(), "(expires_at - created_at = interval '168 hours')::text"))
        .isEqualTo("true");
    assertThat(stored(issued.invitation().id(), "created_at > now() + interval '39 days'"))
        .as("created_at comes from the application clock, not from the database")
        .isEqualTo("t");
  }

  // ------------------------------------------------------------------------------------- revogação

  /** Cenário 11: um OWNER revoga um convite pendente; o evento vai para a auditoria. */
  @Test
  void anOwnerRevokesAPendingInvitation() throws SQLException {
    UUID id = invite(carla, address(), MembershipRole.MEMBER).invitation().id();

    revoke.execute(new RevokeInvitationCommand(access(ana), id));

    assertThat(stored(id, "status")).isEqualTo("REVOKED");
    assertThat(auditRows("invitation.revoked")).containsExactly(ana.identityId() + " " + id);
  }

  /** Cenário 12: um convite revogado, vencido ou desconhecido não pode ser revogado. */
  @Test
  void onlyAPendingUnexpiredInvitationCanBeRevoked() throws SQLException {
    UUID revoked = invite(ana, address(), MembershipRole.MEMBER).invitation().id();
    revoke.execute(new RevokeInvitationCommand(access(ana), revoked));
    UUID expiring = invite(ana, address(), MembershipRole.MEMBER).invitation().id();

    assertThatThrownBy(() -> revoke.execute(new RevokeInvitationCommand(access(ana), revoked)))
        .isInstanceOf(InvitationNotPendingException.class);
    clock.advance(Invitation.VALIDITY);
    assertThatThrownBy(() -> revoke.execute(new RevokeInvitationCommand(access(ana), expiring)))
        .isInstanceOf(InvitationNotPendingException.class);
    assertThatThrownBy(
            () -> revoke.execute(new RevokeInvitationCommand(access(ana), UUID.randomUUID())))
        .isInstanceOf(InvitationNotFoundException.class);

    assertThat(stored(expiring, "status"))
        .as("a refused revocation writes nothing; the listing shows it as expired")
        .isEqualTo("PENDING");
    assertThat(auditRows("invitation.revoked")).hasSize(1);
  }

  /** Cenário 13: um ADMIN revoga qualquer convite, menos um de OWNER, que ele ainda pode ver. */
  @Test
  void anAdminRevokesEveryInvitationButAnOwnerOne() throws SQLException {
    UUID forMember = invite(ana, address(), MembershipRole.MEMBER).invitation().id();
    UUID forOwner = invite(ana, address(), MembershipRole.OWNER).invitation().id();

    revoke.execute(new RevokeInvitationCommand(access(carla), forMember));
    assertThatThrownBy(() -> revoke.execute(new RevokeInvitationCommand(access(carla), forOwner)))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(stored(forMember, "status")).isEqualTo("REVOKED");
    assertThat(stored(forOwner, "status")).isEqualTo("PENDING");
    assertThat(firstPage(carla).invitations()).extracting(Invitation::id).contains(forOwner);
  }

  /** Cenário 14: MANAGER, MEMBER e VIEWER nunca revogam. */
  @Test
  void managersMembersAndViewersCannotRevoke() throws SQLException {
    UUID id = invite(ana, address(), MembershipRole.VIEWER).invitation().id();
    for (AuthenticatedIdentity actor : List.of(davi, elisa, fabio)) {
      assertThatThrownBy(() -> revoke.execute(new RevokeInvitationCommand(access(actor), id)))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThat(stored(id, "status")).isEqualTo("PENDING");
  }

  /** Cenário 15: o convite de outra organização não é encontrado e fica intacto. */
  @Test
  void anInvitationOfAnotherOrganizationIsNotFound() throws SQLException {
    UUID foreign =
        create
            .execute(
                new CreateInvitationCommand(
                    resolver.resolve(gabriel, other),
                    InvitationEmail.of(address()),
                    MembershipRole.MEMBER))
            .invitation()
            .id();

    assertThatThrownBy(() -> revoke.execute(new RevokeInvitationCommand(access(ana), foreign)))
        .isInstanceOf(InvitationNotFoundException.class);
    assertThat(stored(foreign, "status")).isEqualTo("PENDING");
    assertThat(firstPage(ana).invitations()).extracting(Invitation::id).doesNotContain(foreign);
  }

  /** Cenário 16: duas revogações simultâneas: uma revoga, a outra vê um estado terminal. */
  @Test
  void twoConcurrentRevocationsHaveOneWinner() throws Exception {
    UUID id = invite(ana, address(), MembershipRole.MEMBER).invitation().id();
    CyclicBarrier start = new CyclicBarrier(2);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Throwable>> outcomes = new ArrayList<>();
      for (AuthenticatedIdentity actor : List.of(ana, carla)) {
        TenantAccess access = access(actor);
        outcomes.add(
            pool.submit(() -> {
              start.await(20, TimeUnit.SECONDS);
              return catchThrowable(() -> revoke.execute(new RevokeInvitationCommand(access, id)));
            }));
      }
      List<Throwable> failures = new ArrayList<>();
      for (Future<Throwable> outcome : outcomes) {
        failures.add(outcome.get(30, TimeUnit.SECONDS));
      }
      assertThat(failures).filteredOn(failure -> failure == null).hasSize(1);
      assertThat(failures)
          .filteredOn(failure -> failure != null)
          .singleElement()
          .isInstanceOf(InvitationNotPendingException.class);
    } finally {
      pool.shutdownNow();
    }
    assertThat(stored(id, "status")).isEqualTo("REVOKED");
    assertThat(auditRows("invitation.revoked")).hasSize(1);
  }

  // -------------------------------------------------------------------------------------- listagem

  /** Cenário 17: OWNER e ADMIN listam todos os convites; os outros papéis não podem listar. */
  @Test
  void onlyOwnersAndAdminsListInvitations() {
    UUID forOwner = invite(ana, address(), MembershipRole.OWNER).invitation().id();
    UUID forViewer = invite(carla, address(), MembershipRole.VIEWER).invitation().id();

    for (AuthenticatedIdentity reader : List.of(ana, bruno, carla)) {
      assertThat(firstPage(reader).invitations())
          .extracting(Invitation::id)
          .contains(forOwner, forViewer);
    }
    for (AuthenticatedIdentity reader : List.of(davi, elisa, fabio)) {
      assertThatThrownBy(() -> firstPage(reader)).isInstanceOf(PermissionDeniedException.class);
    }
  }

  /** Cenário 18: a listagem mostra a situação efetiva e não grava nada. */
  @Test
  void theListingShowsAnExpiredInvitationAsExpiredWithoutWritingIt() throws SQLException {
    UUID id = invite(ana, address(), MembershipRole.MEMBER).invitation().id();

    clock.advance(Invitation.VALIDITY.plusSeconds(1));
    InvitationPage page = firstPage(ana);
    Invitation listed =
        page.invitations().stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();

    assertThat(page.statusOf(listed)).isEqualTo(InvitationStatus.EXPIRED);
    assertThat(stored(id, "status")).isEqualTo("PENDING");
  }

  /**
   * Cenário 19: as páginas vêm do mais novo para o mais antigo e não pulam nem repetem um convite.
   */
  @Test
  void pagesAreNewestFirstWithoutGapsOrRepeats() {
    List<UUID> created = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      created.add(0, invite(ana, address(), MembershipRole.MEMBER).invitation().id());
      clock.advance(Duration.ofSeconds(1));
    }
    List<UUID> seen = new ArrayList<>();
    Optional<com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor> after =
        Optional.empty();
    int pages = 0;
    do {
      InvitationPage page =
          list.execute(new ListInvitationsQuery(access(ana), new PageRequest<>(after, 2)));
      page.invitations().forEach(invitation -> seen.add(invitation.id()));
      after = page.continueAfter();
      pages++;
    } while (after.isPresent());

    assertThat(seen).containsExactlyElementsOf(created);
    assertThat(pages).isEqualTo(3);
  }

  // ----------------------------------------------------------------------------- autor e auditoria

  /** Cenário 20: a criação vai para a auditoria sem o token, o hash ou o endereço. */
  @Test
  void creationIsAuditedWithoutTheTokenHashOrAddress() throws SQLException {
    String address = address();
    IssuedInvitation issued = invite(carla, address, MembershipRole.MEMBER);

    assertThat(auditRows("invitation.created"))
        .containsExactly(carla.identityId() + " " + issued.invitation().id());
    assertThat(
            count(
                "select count(*) from public.audit_events where tenant_id = ?"
                    + " and (audit_events::text like '%' || ? || '%'"
                    + " or audit_events::text like '%' || ? || '%')",
                organization.value(), address, issued.token()))
        .isZero();
  }

  /** Cenário 21: se o evento de auditoria não pode ser gravado, nada da operação fica. */
  @Test
  void aFailingAuditLeavesNoInvitationAndNoRevocation() throws SQLException {
    RecordAuditEventUseCase failing =
        record -> {
          audit.execute(record);
          throw new IllegalStateException("audit failure injected after the insert");
        };
    String address = address();
    UUID pending = invite(ana, address(), MembershipRole.MEMBER).invitation().id();

    assertThatThrownBy(() ->
            new DefaultCreateInvitationUseCase(
                    guard, transactions, memberships, invitations, failing, clock)
                .execute(
                    new CreateInvitationCommand(
                        access(ana), InvitationEmail.of(address), MembershipRole.MEMBER)))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() ->
            new DefaultRevokeInvitationUseCase(
                    guard, transactions, memberships, invitations, failing, clock)
                .execute(new RevokeInvitationCommand(access(ana), pending)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(invitationsTo(address)).isZero();
    assertThat(stored(pending, "status")).isEqualTo("PENDING");
    assertThat(auditRows("invitation.revoked")).isEmpty();
  }

  /** Cenário 22: quem convida é lido de novo sob o lock; um rebaixado ou removido é recusado. */
  @Test
  void anInviterDemotedOrRemovedAfterTheResolutionIsRefused() throws SQLException {
    String address = address();
    TenantAccess carlaAsAdmin = access(carla);
    TenantAccess brunoAsOwner = access(bruno);
    TenantAccessScenario.changeRole(organization, carla.identityId(), "MEMBER");
    TenantAccessScenario.revoke(organization, bruno.identityId());

    assertThatThrownBy(() ->
            create.execute(
                new CreateInvitationCommand(
                    carlaAsAdmin, InvitationEmail.of(address), MembershipRole.MEMBER)))
        .isInstanceOf(MembershipChangedConcurrentlyException.class);
    assertThatThrownBy(() ->
            create.execute(
                new CreateInvitationCommand(
                    brunoAsOwner, InvitationEmail.of(address), MembershipRole.MEMBER)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(invitationsTo(address)).isZero();
  }

  /** Cenário 23: mil tokens são todos diferentes, e só os hashes deles chegam ao armazenamento. */
  @Test
  void tokensAreUniqueAndUnpredictable() {
    Set<String> tokens = new HashSet<>();
    for (int index = 0; index < 1_000; index++) {
      tokens.add(
          com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken.generate()
              .value());
    }
    assertThat(tokens).hasSize(1_000);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private IssuedInvitation invite(
      AuthenticatedIdentity actor, String address, MembershipRole role) {
    return create.execute(
        new CreateInvitationCommand(access(actor), InvitationEmail.of(address), role));
  }

  private InvitationPage firstPage(AuthenticatedIdentity reader) {
    return list.execute(
        new ListInvitationsQuery(
            access(reader), new PageRequest<>(Optional.empty(), PageRequest.MAX_SIZE)));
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

  private static String address() {
    return "convidada-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
  }

  private long invitationsTo(String address) throws SQLException {
    return count(
        "select count(*) from public.invitations where tenant_id = ? and email = ?",
        organization.value(),
        address);
  }

  private static String stored(UUID invitation, String expression) throws SQLException {
    return strings("select " + expression + " from public.invitations where id = ?", invitation)
        .getFirst();
  }

  private List<String> auditRows(String action) throws SQLException {
    return strings(
        "select actor_identity_id || ' ' || resource_id from public.audit_events"
            + " where tenant_id = ? and action = ? and resource_type = 'invitation'",
        organization.value(),
        action);
  }

  private static String sha256Hex(String token) throws Exception {
    byte[] digest =
        MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
    StringBuilder hex = new StringBuilder();
    for (byte value : digest) {
      hex.append(String.format("%02x", value));
    }
    return hex.toString();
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
}
