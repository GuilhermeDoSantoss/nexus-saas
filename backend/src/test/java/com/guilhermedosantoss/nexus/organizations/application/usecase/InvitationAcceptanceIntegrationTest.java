package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyMemberException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationInviterNotAuthorizedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationRecipientUnverifiedException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O aceite de um convite ({@code ACC-04}) pelo caso de uso, num PostgreSQL real com Row-Level
 * Security, a matriz de produção e o relógio da aplicação trocado por um que o teste move. Todo
 * resultado é lido de volta das tabelas como o superusuário.
 *
 * <p>Ana (OWNER) e Carla (ADMIN) cuidam da organização A; Gabriel cuida de B. Cada teste convida
 * uma pessoa nova, cujo endereço verificado no provedor é o do convite.
 */
@IntegrationTest
class InvitationAcceptanceIntegrationTest {

  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private TenantJoining joining;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private OrganizationStatusLock statusLock;
  @Autowired private InvitationRepository invitations;
  @Autowired private IdentityRegistry identities;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private CreateInvitationUseCase create;
  @Autowired private RevokeInvitationUseCase revoke;
  @Autowired private AcceptInvitationUseCase accept;
  @Autowired private MutableClock clock;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity ana;
  private AuthenticatedIdentity carla;
  private AuthenticatedIdentity gabriel;

  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Aceite A");
    b = scenario.organization("Aceite B");
    ana = register("ana");
    carla = register("carla");
    gabriel = register("gabriel");
    scenario.grant(a, ana.identityId(), MembershipRole.OWNER);
    scenario.grant(a, carla.identityId(), MembershipRole.ADMIN);
    scenario.grant(b, gabriel.identityId(), MembershipRole.OWNER);
  }

  @AfterEach
  void restoreTheClock() {
    clock.reset();
  }

  // ------------------------------------------------------------------------------- o caminho feliz

  /** Cenários 1, 30, 31: a pessoa entra com o papel do convite e chega a A como de costume. */
  @Test
  void theVerifiedRecipientJoinsWithTheInvitedRoleAndReachesTheOrganizationAsUsual()
      throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(carla, a, bruno, MembershipRole.MANAGER);

    AcceptedInvitation accepted = accept.execute(bruno.command(issued.token()));

    assertThat(accepted).isEqualTo(new AcceptedInvitation(a, MembershipRole.MANAGER));
    assertThat(membership(a, bruno)).isEqualTo("MANAGER ACTIVE");
    assertThat(invitationState(issued)).isEqualTo("ACCEPTED " + bruno.identity.identityId());
    assertThat(auditRows(a, "invitation.accepted"))
        .containsExactly(bruno.identity.identityId() + " " + issued.invitation().id());
    TenantAccess access = resolver.resolve(bruno.identity, a);
    assertThat(access.role()).isEqualTo(TenantRole.MANAGER);
    assertThatThrownBy(() -> resolver.resolve(bruno.identity, b))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** Cenário 32: entrar numa segunda organização mantém a primeira intacta. */
  @Test
  void joiningASecondOrganizationKeepsTheFirst() throws SQLException {
    Recipient bruno = recipient("bruno");
    accept.execute(bruno.command(invite(ana, a, bruno, MembershipRole.MEMBER).token()));
    accept.execute(bruno.command(invite(gabriel, b, bruno, MembershipRole.ADMIN).token()));

    assertThat(resolver.resolve(bruno.identity, a).role()).isEqualTo(TenantRole.MEMBER);
    assertThat(resolver.resolve(bruno.identity, b).role()).isEqualTo(TenantRole.ADMIN);
  }

  // ------------------------------------------------------------------- a identidade de quem aceita

  /** Cenários 3, 4, 5: sem um endereço verificado nada acontece, nem uma consulta do token. */
  @Test
  void withoutAVerifiedAddressNothingIsAccepted() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.MEMBER);

    for (ProviderEmail evidence :
        List.of(
            new ProviderEmail(Optional.of(bruno.email), false),
            new ProviderEmail(Optional.empty(), true),
            new ProviderEmail(Optional.empty(), false),
            new ProviderEmail(Optional.of("sem-arroba"), true))) {
      assertThatThrownBy(() ->
              accept.execute(new AcceptInvitationCommand(bruno.identity, evidence, issued.token())))
          .isInstanceOf(InvitationRecipientUnverifiedException.class);
    }
    assertThat(invitationState(issued)).isEqualTo("PENDING null");
    assertThat(membership(a, bruno)).isEqualTo("none");
  }

  /**
   * Cenário 6: o link de outra pessoa, mesmo com um endereço próprio verificado, não é encontrado:
   * a mesma resposta de um token desconhecido. O endereço é comparado depois de normalizado.
   */
  @Test
  void anotherPersonsLinkIsNotFoundAndTheAddressIsComparedNormalized() throws SQLException {
    Recipient bruno = recipient("bruno");
    Recipient intruder = recipient("intruso");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.MEMBER);

    assertThatThrownBy(() -> accept.execute(intruder.command(issued.token())))
        .isInstanceOf(InvitationNotFoundException.class);
    assertThat(invitationState(issued)).isEqualTo("PENDING null");

    AcceptInvitationCommand shouting =
        new AcceptInvitationCommand(
            bruno.identity,
            new ProviderEmail(Optional.of("  " + bruno.email.toUpperCase() + " "), true),
            issued.token());
    assertThat(accept.execute(shouting).organizationId()).isEqualTo(a);
  }

  // --------------------------------------------------------------------------------------- o token

  /** Cenários 7, 8: um token malformado, desconhecido ou cortado não é encontrado. */
  @Test
  void anUnknownOrMalformedTokenIsNotFound() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.MEMBER);

    for (String token :
        List.of(
            "",
            "curto",
            issued.token().substring(1),
            issued.token() + "A",
            issued
                .token()
                .replace(issued.token().charAt(0), issued.token().charAt(0) == 'A' ? 'B' : 'A'),
            "x".repeat(43),
            // Sempre fora do alfabeto do token, seja qual for o token sorteado.
            issued.token().substring(0, 42) + "+",
            // Bem formado, mas que nenhum convite leva.
            com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken.generate()
                .value())) {
      assertThatThrownBy(() -> accept.execute(bruno.command(token)))
          .as(token.length() + " characters")
          .isInstanceOf(InvitationNotFoundException.class);
    }
    assertThat(invitationState(issued)).isEqualTo("PENDING null");
  }

  // ------------------------------------------------------------------------------------- o convite

  /** Cenários 9, 10: um microssegundo antes do vencimento é aceito; no vencimento, não. */
  @Test
  void anInvitationExpiresAtItsExactInstant() throws SQLException {
    Recipient early = recipient("cedo");
    Recipient late = recipient("tarde");
    IssuedInvitation forEarly = invite(ana, a, early, MembershipRole.MEMBER);
    IssuedInvitation forLate = invite(ana, a, late, MembershipRole.MEMBER);

    clock.advance(Invitation.VALIDITY.minus(Duration.ofSeconds(2)));
    accept.execute(early.command(forEarly.token()));
    clock.advance(Duration.ofSeconds(3));

    assertThatThrownBy(() -> accept.execute(late.command(forLate.token())))
        .isInstanceOf(InvitationNotPendingException.class);
    assertThat(membership(a, early)).isEqualTo("MEMBER ACTIVE");
    assertThat(membership(a, late)).isEqualTo("none");
  }

  /** Cenários 11, 12, 13: um convite revogado ou já aceito não pode ser aceito. */
  @Test
  void aRevokedOrConsumedInvitationIsNotPending() throws SQLException {
    Recipient bruno = recipient("bruno");
    Recipient davi = recipient("davi");
    IssuedInvitation revoked = invite(ana, a, bruno, MembershipRole.MEMBER);
    revoke.execute(
        new RevokeInvitationCommand(resolver.resolve(ana, a), revoked.invitation().id()));
    IssuedInvitation consumed = invite(ana, a, davi, MembershipRole.VIEWER);
    accept.execute(davi.command(consumed.token()));

    assertThatThrownBy(() -> accept.execute(bruno.command(revoked.token())))
        .isInstanceOf(InvitationNotPendingException.class);
    assertThatThrownBy(() -> accept.execute(davi.command(consumed.token())))
        .isInstanceOf(InvitationNotPendingException.class);
    assertThat(membership(a, bruno)).isEqualTo("none");
    assertThat(auditRows(a, "invitation.accepted")).hasSize(1);
  }

  // ---------------------------------------------------------------------------- o estado da pessoa

  /** Cenário 15: um membro ativo é recusado; o convite continua pendente, e o papel não muda. */
  @Test
  void anActiveMemberCannotAcceptAgain() throws SQLException {
    Recipient bruno = recipient("bruno");
    scenario.grant(a, bruno.identity.identityId(), MembershipRole.VIEWER);
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.ADMIN);

    assertThatThrownBy(() -> accept.execute(bruno.command(issued.token())))
        .isInstanceOf(InvitationAlreadyMemberException.class);
    assertThat(membership(a, bruno)).isEqualTo("VIEWER ACTIVE");
    assertThat(invitationState(issued)).isEqualTo("PENDING null");
  }

  /**
   * Cenário 16: um ex-membro volta por um convite novo, com o papel dele, na mesma linha (modelo
   * relacional, item 3); o fim da membership anterior é limpo.
   */
  @Test
  void aFormerMemberComesBackWithTheInvitedRole() throws SQLException {
    Recipient bruno = recipient("bruno");
    scenario.grant(a, bruno.identity.identityId(), MembershipRole.ADMIN);
    TenantAccessScenario.revoke(a, bruno.identity.identityId());

    accept.execute(bruno.command(invite(ana, a, bruno, MembershipRole.VIEWER).token()));

    assertThat(membership(a, bruno)).isEqualTo("VIEWER ACTIVE");
    assertThat(
            strings(
                    "select count(*)::text || ' ' || bool_and(revoked_at is null)::text"
                        + " from public.memberships where tenant_id = ? and identity_id = ?",
                    a.value(),
                    bruno.identity.identityId().value())
                .getFirst())
        .isEqualTo("1 true");
  }

  /**
   * Um convite consumido nunca devolve o acesso: depois de o membro ser removido, apresentar o
   * mesmo token de novo é recusado por não estar pendente, e a membership continua revogada, com o
   * papel antigo sem uso. Só um convite novo e válido traz a pessoa de volta (teste anterior).
   */
  @Test
  void aConsumedInvitationDoesNotRestoreAccessAfterRemoval() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.ADMIN);
    accept.execute(bruno.command(issued.token()));
    TenantAccessScenario.revoke(a, bruno.identity.identityId());

    assertThatThrownBy(() -> accept.execute(bruno.command(issued.token())))
        .isInstanceOf(InvitationNotPendingException.class);
    assertThat(membership(a, bruno)).isEqualTo("ADMIN REVOKED");
    assertThatThrownBy(() -> resolver.resolve(bruno.identity, a))
        .isInstanceOf(TenantNotFoundException.class);
  }

  /** Cenário 17: uma organização suspensa não admite ninguém, e nada muda. */
  @Test
  void aSuspendedOrganizationAdmitsNobody() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.MEMBER);
    TenantAccessScenario.suspend(a);

    assertThatThrownBy(() -> accept.execute(bruno.command(issued.token())))
        .isInstanceOf(TenantSuspendedException.class);
    assertThat(invitationState(issued)).isEqualTo("PENDING null");
    assertThat(membership(a, bruno)).isEqualTo("none");
  }

  // --------------------------------------------------------------------- o estado de quem convidou

  /**
   * O convite leva a autoridade de quem convidou, conferida de novo quando ele é usado: os convites
   * de quem foi rebaixado ou removido não podem mais ser aceitos; um convite de OWNER precisa que
   * quem convidou ainda seja OWNER.
   */
  @Test
  void aDemotedOrRemovedInviterInvalidatesTheirInvitations() throws SQLException {
    Recipient fromDemoted = recipient("rebaixado");
    Recipient fromRemoved = recipient("removido");
    Recipient ownerInvite = recipient("dono");
    AuthenticatedIdentity bia = register("bia");
    scenario.grant(a, bia.identityId(), MembershipRole.OWNER);
    IssuedInvitation byCarla = invite(carla, a, fromDemoted, MembershipRole.MEMBER);
    AuthenticatedIdentity edu = register("edu");
    scenario.grant(a, edu.identityId(), MembershipRole.ADMIN);
    IssuedInvitation byEdu = invite(edu, a, fromRemoved, MembershipRole.MEMBER);
    IssuedInvitation ownerByBia = invite(bia, a, ownerInvite, MembershipRole.OWNER);

    TenantAccessScenario.changeRole(a, carla.identityId(), "MEMBER");
    TenantAccessScenario.revoke(a, edu.identityId());
    TenantAccessScenario.changeRole(a, bia.identityId(), "ADMIN");

    for (var attempt :
        List.of(
            fromDemoted.command(byCarla.token()),
            fromRemoved.command(byEdu.token()),
            ownerInvite.command(ownerByBia.token()))) {
      assertThatThrownBy(() -> accept.execute(attempt))
          .isInstanceOf(InvitationInviterNotAuthorizedException.class);
    }
    assertThat(membership(a, fromDemoted)).isEqualTo("none");
    assertThat(membership(a, ownerInvite)).isEqualTo("none");
    assertThat(invitationState(ownerByBia)).isEqualTo("PENDING null");
  }

  /**
   * A autoridade é julgada pela matriz no aceite, e não pelo papel de quem convidou na criação
   * (ADR-017, aprovada): um OWNER que virou ADMIN ainda pode conceder MEMBER, então esse convite
   * continua válido.
   */
  @Test
  void anInviterWhoChangedRoleButMayStillGrantKeepsTheirInvitationValid() throws SQLException {
    Recipient bruno = recipient("bruno");
    AuthenticatedIdentity bia = register("bia");
    scenario.grant(a, bia.identityId(), MembershipRole.OWNER);
    IssuedInvitation byBia = invite(bia, a, bruno, MembershipRole.MEMBER);

    TenantAccessScenario.changeRole(a, bia.identityId(), "ADMIN");
    accept.execute(bruno.command(byBia.token()));

    assertThat(membership(a, bruno)).isEqualTo("MEMBER ACTIVE");
    assertThat(invitationState(byBia)).startsWith("ACCEPTED ");
  }

  /** Um convite de OWNER, feito por um OWNER que ainda o é, torna a pessoa um OWNER. */
  @Test
  void anOwnerInvitationFromACurrentOwnerMakesAnOwner() throws SQLException {
    Recipient bruno = recipient("bruno");

    accept.execute(bruno.command(invite(ana, a, bruno, MembershipRole.OWNER).token()));

    assertThat(membership(a, bruno)).isEqualTo("OWNER ACTIVE");
  }

  // -------------------------------------------------------------- atomicidade e transação desfeita

  /**
   * Cenários 24, 25, 26 e a repetição: se a auditoria falha, não fica nem a membership nem o
   * consumo; o mesmo convite é então aceito normalmente.
   */
  @Test
  void aFailingAuditLeavesNothingAndTheInvitationCanStillBeAccepted() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(ana, a, bruno, MembershipRole.MEMBER);
    RecordAuditEventUseCase failing =
        record -> {
          audit.execute(record);
          throw new IllegalStateException("audit failure injected after the insert");
        };
    AcceptInvitationUseCase failingAccept =
        new DefaultAcceptInvitationUseCase(
            joining, memberships, invitations, statusLock, guard, failing, clock);

    assertThatThrownBy(() -> failingAccept.execute(bruno.command(issued.token())))
        .isInstanceOf(IllegalStateException.class);
    assertThat(membership(a, bruno)).isEqualTo("none");
    assertThat(invitationState(issued)).isEqualTo("PENDING null");
    assertThat(auditRows(a, "invitation.accepted")).isEmpty();

    accept.execute(bruno.command(issued.token()));
    assertThat(membership(a, bruno)).isEqualTo("MEMBER ACTIVE");
    assertThat(auditRows(a, "invitation.accepted")).hasSize(1);
  }

  /** Cenário 27: aceitar em B não grava nada em A, e a auditoria de A não vê nada de B. */
  @Test
  void anAcceptanceInOneOrganizationTouchesNoOther() throws SQLException {
    Recipient bruno = recipient("bruno");
    long rowsOfA = count("select count(*) from public.memberships where tenant_id = ?", a.value());

    accept.execute(bruno.command(invite(gabriel, b, bruno, MembershipRole.MEMBER).token()));

    assertThat(count("select count(*) from public.memberships where tenant_id = ?", a.value()))
        .isEqualTo(rowsOfA);
    assertThat(auditRows(a, "invitation.accepted")).isEmpty();
    assertThat(auditRows(b, "invitation.accepted")).hasSize(1);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  /** Uma pessoa a convidar, com o endereço verificado que o provedor afirmaria. */
  private record Recipient(AuthenticatedIdentity identity, String email) {

    AcceptInvitationCommand command(String token) {
      return new AcceptInvitationCommand(
          identity, new ProviderEmail(Optional.of(email), true), token);
    }
  }

  private Recipient recipient(String label) {
    return new Recipient(
        register(label),
        label + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
  }

  private IssuedInvitation invite(
      AuthenticatedIdentity inviter, TenantId tenant, Recipient to, MembershipRole role) {
    return create.execute(
        new CreateInvitationCommand(
            resolver.resolve(inviter, tenant), InvitationEmail.of(to.email), role));
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static String membership(TenantId tenant, Recipient person) throws SQLException {
    List<String> rows =
        strings(
            "select role || ' ' || status from public.memberships"
                + " where tenant_id = ? and identity_id = ?",
            tenant.value(),
            person.identity.identityId().value());
    return rows.isEmpty() ? "none" : rows.getFirst();
  }

  private static String invitationState(IssuedInvitation issued) throws SQLException {
    return strings(
            "select status || ' ' || coalesce(accepted_by::text, 'null')"
                + " from public.invitations where id = ?",
            issued.invitation().id())
        .getFirst();
  }

  private static List<String> auditRows(TenantId tenant, String action) throws SQLException {
    return strings(
        "select actor_identity_id || ' ' || resource_id from public.audit_events"
            + " where tenant_id = ? and action = ?",
        tenant.value(),
        action);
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
