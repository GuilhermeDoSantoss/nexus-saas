package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.LastOwnerException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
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
import org.springframework.test.context.TestPropertySource;

/**
 * Revocation of the pending invitations an issuer may no longer grant ({@code GOV-33}, alternative
 * A), through the real use cases against PostgreSQL.
 *
 * <p>The application pool has a single connection in this class, so organization A and organization
 * B are served by the same physical connection one after the other: a revocation in one never sees
 * or touches the other, which is the transaction-local context at work, not luck.
 *
 * <p>Every scenario checks the persisted rows (invitation status, membership, audit), never only
 * the absence of an exception.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=1")
class IssuedInvitationRevocationIntegrationTest {

  private static final String ON_LOSS = "invitation.revoked_on_authority_loss";

  @Autowired private TenantAccessResolver resolver;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private InvitationRepository invitations;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private RecordAuditEventsUseCase auditBatch;
  @Autowired private MembershipRoleChangedHandler roleChanged;
  @Autowired private CreateInvitationUseCase create;
  @Autowired private RevokeInvitationUseCase revoke;
  @Autowired private AcceptInvitationUseCase accept;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase remove;
  @Autowired private MutableClock clock;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity ana;
  private AuthenticatedIdentity edu;

  /** Organization A: Ana OWNER, Edu ADMIN. Organization B: Ana OWNER, Edu ADMIN too. */
  @BeforeEach
  void twoOrganizationsWithTheSameAdministrator() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Autoridade A");
    b = scenario.organization("Autoridade B");
    ana = register("ana");
    edu = register("edu");
    for (TenantId tenant : List.of(a, b)) {
      scenario.grant(tenant, ana.identityId(), MembershipRole.OWNER);
      scenario.grant(tenant, edu.identityId(), MembershipRole.ADMIN);
    }
  }

  @AfterEach
  void restoreTheClock() {
    clock.reset();
  }

  // ------------------------------------------------------------------------- the approved rules

  /**
   * Scenarios 1 and 7: removing an ADMIN revokes every pending invitation they issued, each audited
   * once, attributed to the OWNER who removed them, with neither token, hash nor address.
   */
  @Test
  void removingAnAdminRevokesEveryPendingInvitationTheyIssued() throws SQLException {
    List<IssuedInvitation> issued =
        List.of(
            invite(a, edu, MembershipRole.MEMBER),
            invite(a, edu, MembershipRole.ADMIN),
            invite(a, edu, MembershipRole.VIEWER));

    remove.execute(new RemoveMemberCommand(resolver.resolve(ana, a), edu.identityId()));

    for (IssuedInvitation invitation : issued) {
      assertThat(status(invitation)).isEqualTo("REVOKED");
      assertThat(auditRows(invitation))
          .containsExactly(ON_LOSS + " " + ana.identityId() + " invitation");
    }
    // The removal and the three revocations were written by one transaction: now() is the same.
    assertThat(
            text(
                "select count(*)::text || ' ' || count(distinct occurred_at)::text"
                    + " from public.audit_events where tenant_id = ? and action in (?, ?)",
                a.value(),
                "membership.removed",
                ON_LOSS))
        .isEqualTo("4 1");
    assertNothingSensitiveInTheTrail(a, issued);
  }

  /** Scenario 2: an ADMIN made MEMBER may grant nothing, so nothing of theirs stays pending. */
  @Test
  void demotingAnAdminToMemberRevokesTheirPendingInvitations() throws SQLException {
    IssuedInvitation member = invite(a, edu, MembershipRole.MEMBER);
    IssuedInvitation viewer = invite(a, edu, MembershipRole.VIEWER);

    demote(a, edu, MembershipRole.MEMBER);

    assertThat(status(member)).isEqualTo("REVOKED");
    assertThat(status(viewer)).isEqualTo("REVOKED");
    assertThat(role(a, edu)).isEqualTo("MEMBER ACTIVE");
  }

  /** Scenario 3: an ADMIN made OWNER may grant everything; every invitation stays valid. */
  @Test
  void promotingAnAdminToOwnerKeepsTheirInvitations() throws SQLException {
    IssuedInvitation member = invite(a, edu, MembershipRole.MEMBER);

    demote(a, edu, MembershipRole.OWNER);

    assertThat(status(member)).isEqualTo("PENDING");
    assertThat(auditRows(member)).isEmpty();
  }

  /**
   * Scenarios 4 to 6: an OWNER made ADMIN loses only the invitations that need an OWNER to grant;
   * the ones an ADMIN may grant stay pending and can still be accepted.
   */
  @Test
  void anOwnerMadeAdminLosesOnlyOwnerInvitations() throws SQLException {
    AuthenticatedIdentity bia = register("bia");
    scenario.grant(a, bia.identityId(), MembershipRole.OWNER);
    Recipient forOwner = recipient("dona");
    Recipient forMember = recipient("membro");
    IssuedInvitation ownerInvitation = invite(a, bia, forOwner, MembershipRole.OWNER);
    IssuedInvitation memberInvitation = invite(a, bia, forMember, MembershipRole.MEMBER);

    demote(a, bia, MembershipRole.ADMIN);

    assertThat(status(ownerInvitation)).isEqualTo("REVOKED");
    assertThat(status(memberInvitation)).isEqualTo("PENDING");
    accept.execute(forMember.command(memberInvitation.token()));
    assertThat(status(memberInvitation)).isEqualTo("ACCEPTED");
  }

  /**
   * Scenarios 8 to 10: authority regained later does not bring an old invitation back. The old
   * token is refused as not pending; a new invitation to the same address works normally.
   */
  @Test
  void regainingTheRoleDoesNotRestoreARevokedInvitation() throws SQLException {
    Recipient bruno = recipient("bruno");
    IssuedInvitation old = invite(a, edu, bruno, MembershipRole.MEMBER);

    demote(a, edu, MembershipRole.MEMBER);
    demote(a, edu, MembershipRole.ADMIN);

    assertThat(status(old)).isEqualTo("REVOKED");
    assertThatThrownBy(() -> accept.execute(bruno.command(old.token())))
        .isInstanceOf(InvitationNotPendingException.class);
    IssuedInvitation fresh = invite(a, edu, bruno, MembershipRole.MEMBER);
    accept.execute(bruno.command(fresh.token()));
    assertThat(status(old)).isEqualTo("REVOKED");
    assertThat(status(fresh)).isEqualTo("ACCEPTED");
  }

  /**
   * Scenarios 11 and 12: history is untouched. An accepted invitation stays accepted; one revoked
   * by hand stays revoked with its single manual event and receives no second one.
   */
  @Test
  void acceptedAndAlreadyRevokedInvitationsKeepTheirHistory() throws SQLException {
    Recipient carla = recipient("carla");
    IssuedInvitation accepted = invite(a, edu, carla, MembershipRole.MEMBER);
    accept.execute(carla.command(accepted.token()));
    IssuedInvitation revokedByHand = invite(a, edu, MembershipRole.VIEWER);
    revoke.execute(
        new RevokeInvitationCommand(resolver.resolve(ana, a), revokedByHand.invitation().id()));

    remove.execute(new RemoveMemberCommand(resolver.resolve(ana, a), edu.identityId()));

    assertThat(status(accepted)).isEqualTo("ACCEPTED");
    assertThat(auditRows(accepted))
        .doesNotContain(ON_LOSS + " " + ana.identityId() + " invitation");
    assertThat(status(revokedByHand)).isEqualTo("REVOKED");
    assertThat(auditRows(revokedByHand))
        .containsExactly("invitation.revoked " + ana.identityId() + " invitation");
  }

  /**
   * Scenario 13: an invitation whose validity has ended keeps that meaning: it is not turned into
   * an administrative revocation, and it still cannot be used.
   */
  @Test
  void anExpiredInvitationIsNeitherRevokedNorUsable() throws SQLException {
    Recipient davi = recipient("davi");
    IssuedInvitation expired = invite(a, edu, davi, MembershipRole.MEMBER);
    clock.advance(Invitation.VALIDITY.plus(Duration.ofSeconds(1)));

    remove.execute(new RemoveMemberCommand(resolver.resolve(ana, a), edu.identityId()));

    assertThat(status(expired)).isEqualTo("PENDING");
    assertThat(auditRows(expired)).isEmpty();
    assertThatThrownBy(() -> accept.execute(davi.command(expired.token())))
        .isInstanceOf(InvitationNotPendingException.class);
  }

  /**
   * Scenarios 14, 15 and 23: only the issuer's invitations in this organization change. Another
   * administrator's stay pending, and the same issuer's invitations in organization B, served by
   * the same single connection right after, are untouched.
   */
  @Test
  void otherIssuersAndOtherOrganizationsAreUntouched() throws SQLException {
    AuthenticatedIdentity fabio = register("fabio");
    scenario.grant(a, fabio.identityId(), MembershipRole.ADMIN);
    IssuedInvitation edusInA = invite(a, edu, MembershipRole.MEMBER);
    IssuedInvitation fabiosInA = invite(a, fabio, MembershipRole.MEMBER);
    IssuedInvitation edusInB = invite(b, edu, MembershipRole.MEMBER);

    remove.execute(new RemoveMemberCommand(resolver.resolve(ana, a), edu.identityId()));
    IssuedInvitation anotherInB = invite(b, edu, MembershipRole.VIEWER);

    assertThat(status(edusInA)).isEqualTo("REVOKED");
    assertThat(status(fabiosInA)).isEqualTo("PENDING");
    assertThat(status(edusInB)).isEqualTo("PENDING");
    assertThat(status(anotherInB)).isEqualTo("PENDING");
    assertThat(role(b, edu)).isEqualTo("ADMIN ACTIVE");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ? and action = ?",
                b.value(),
                ON_LOSS))
        .isEqualTo("0");
  }

  // ----------------------------------------------------------------- atomicity and safeguards

  /**
   * Scenarios 19, 20 and 25: when the audit of the revocations fails after writing, the role
   * change, the revocations and every event roll back together; the same change then succeeds.
   */
  @Test
  void aFailingAuditRollsEverythingBackAndTheChangeCanBeRetried() throws SQLException {
    IssuedInvitation member = invite(a, edu, MembershipRole.MEMBER);
    String trailBefore = trail(a);
    RecordAuditEventsUseCase failing =
        records -> {
          auditBatch.execute(records);
          throw new IllegalStateException("audit failure injected after the insert");
        };
    ChangeMemberRoleUseCase failingChange =
        new DefaultChangeMemberRoleUseCase(
            guard,
            transactions,
            memberships,
            audit,
            new IssuedInvitationRevocation(guard, invitations, failing, clock),
            roleChanged);

    assertThatThrownBy(() ->
            failingChange.execute(
                new ChangeMemberRoleCommand(
                    resolver.resolve(ana, a), edu.identityId(), MembershipRole.MEMBER)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(role(a, edu)).isEqualTo("ADMIN ACTIVE");
    assertThat(status(member)).isEqualTo("PENDING");
    assertThat(trail(a)).isEqualTo(trailBefore);

    demote(a, edu, MembershipRole.MEMBER);
    assertThat(status(member)).isEqualTo("REVOKED");
    assertThat(auditRows(member)).containsExactly(ON_LOSS + " " + ana.identityId() + " invitation");
  }

  /** Scenario 21: the last OWNER cannot step down, so nothing of theirs is revoked either. */
  @Test
  void theLastOwnerCannotStepDownAndKeepsTheirInvitations() throws SQLException {
    IssuedInvitation owners = invite(a, ana, MembershipRole.OWNER);

    assertThatThrownBy(() -> demote(a, ana, MembershipRole.ADMIN))
        .isInstanceOf(LastOwnerException.class);
    assertThat(status(owners)).isEqualTo("PENDING");
    assertThat(role(a, ana)).isEqualTo("OWNER ACTIVE");
  }

  /**
   * Scenario 24: two hundred pending invitations of one issuer are revoked by one statement and
   * audited by one statement, each exactly once.
   */
  @Test
  void manyPendingInvitationsAreRevokedAndAuditedEachExactlyOnce() throws SQLException {
    List<IssuedInvitation> issued = new ArrayList<>();
    for (int index = 0; index < 200; index++) {
      issued.add(invite(a, edu, MembershipRole.MEMBER));
    }

    remove.execute(new RemoveMemberCommand(resolver.resolve(ana, a), edu.identityId()));

    assertThat(
            text(
                "select count(*)::text from public.invitations"
                    + " where tenant_id = ? and invited_by = ? and status = 'REVOKED'",
                a.value(),
                edu.identityId().value()))
        .isEqualTo("200");
    assertThat(
            text(
                "select count(*)::text || ' ' || count(distinct resource_id)::text"
                    + " from public.audit_events where tenant_id = ? and action = ?",
                a.value(),
                ON_LOSS))
        .isEqualTo("200 200");
  }

  // ------------------------------------------------------------------------------------ helpers

  private record Recipient(AuthenticatedIdentity identity, String email) {

    AcceptInvitationCommand command(String token) {
      return new AcceptInvitationCommand(
          identity, new ProviderEmail(Optional.of(email), true), token);
    }
  }

  private void demote(TenantId tenant, AuthenticatedIdentity member, MembershipRole role) {
    changeRole.execute(
        new ChangeMemberRoleCommand(resolver.resolve(ana, tenant), member.identityId(), role));
  }

  private IssuedInvitation invite(
      TenantId tenant, AuthenticatedIdentity issuer, MembershipRole role) {
    return invite(tenant, issuer, recipient("alvo"), role);
  }

  private IssuedInvitation invite(
      TenantId tenant, AuthenticatedIdentity issuer, Recipient to, MembershipRole role) {
    return create.execute(
        new CreateInvitationCommand(
            resolver.resolve(issuer, tenant), InvitationEmail.of(to.email()), role));
  }

  private Recipient recipient(String label) {
    return new Recipient(
        register(label),
        label + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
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
   * The audit trail of an organization may never hold a token, a token hash or an address: the
   * events name the invitation by its identifier only.
   */
  private static void assertNothingSensitiveInTheTrail(
      TenantId tenant, List<IssuedInvitation> issued) throws SQLException {
    String trail = trail(tenant);
    for (IssuedInvitation invitation : issued) {
      assertThat(trail).doesNotContain(invitation.token()).doesNotContain("@");
    }
    assertThat(
            text(
                "select count(*)::text from public.audit_events e join public.invitations i"
                    + " on i.tenant_id = e.tenant_id"
                    + " where e.tenant_id = ? and position(encode(i.token_hash, 'hex') in"
                    + " e.resource_id || e.action || coalesce(e.correlation_id, '')) > 0",
                tenant.value()))
        .isEqualTo("0");
  }

  private static String status(IssuedInvitation invitation) throws SQLException {
    return text("select status from public.invitations where id = ?", invitation.invitation().id());
  }

  private static String role(TenantId tenant, AuthenticatedIdentity member) throws SQLException {
    return text(
        "select role || ' ' || status from public.memberships where tenant_id = ? and identity_id = ?",
        tenant.value(),
        member.identityId().value());
  }

  private static List<String> auditRows(IssuedInvitation invitation) throws SQLException {
    String rows =
        text(
            "select coalesce(string_agg(action || ' ' || actor_identity_id || ' ' || resource_type,"
                + " '|' order by occurred_at, action), '') from public.audit_events"
                + " where resource_id = ? and action like 'invitation.revoked%'",
            invitation.invitation().id().toString());
    return rows.isEmpty() ? List.of() : List.of(rows.split("\\|"));
  }

  private static String trail(TenantId tenant) throws SQLException {
    return text(
        "select coalesce(string_agg(action || ':' || resource_id || ':' || actor_identity_id"
            + " || ':' || coalesce(correlation_id, ''), ',' order by id), '')"
            + " from public.audit_events where tenant_id = ?",
        tenant.value());
  }

  private static String text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return String.valueOf(rows.getString(1));
      }
    }
  }
}
