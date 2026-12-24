package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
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
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Revocation on authority loss ({@code GOV-33}) racing the other operations on invitations and
 * memberships, each on its own transaction and connection, started together at a barrier.
 *
 * <p>Every operation that touches invitations or memberships of an organization first locks the
 * membership rows of the actor, the target and every active OWNER, ordered by identity; every
 * organization has an active OWNER, so they serialize on those rows and never hold an invitation
 * lock while waiting for a membership one. Each test asserts the persisted state against the orders
 * of execution that are valid; none relies on a particular order winning. The acceptance racing a
 * demotion or a removal is proved by {@code InvitationAcceptanceConcurrencyIntegrationTest}.
 */
@IntegrationTest
class IssuedInvitationRevocationConcurrencyIntegrationTest {

  private static final String ON_LOSS = "invitation.revoked_on_authority_loss";

  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private CreateInvitationUseCase create;
  @Autowired private RevokeInvitationUseCase revoke;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase remove;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity ana;
  private AuthenticatedIdentity bia;
  private AuthenticatedIdentity edu;

  /** Organization A with two OWNERs, Ana and Bia, and an ADMIN, Edu. */
  @BeforeEach
  void anOrganizationWithTwoOwnersAndAnAdmin() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Autoridade concorrente");
    ana = register("ana");
    bia = register("bia");
    edu = register("edu");
    scenario.grant(a, ana.identityId(), MembershipRole.OWNER);
    scenario.grant(a, bia.identityId(), MembershipRole.OWNER);
    scenario.grant(a, edu.identityId(), MembershipRole.ADMIN);
  }

  /**
   * Scenario 16: Edu issues an invitation while Ana demotes Edu to MEMBER. Valid orders: the
   * invitation first, then the demotion revokes it; or the demotion first, then Edu's request,
   * authorized with a role Edu no longer has, is refused. Either way no invitation of Edu stays
   * pending.
   */
  @Test
  void anInvitationIssuedWhileItsIssuerIsDemotedNeverStaysPending() throws Exception {
    TenantAccess edusAccess = resolver.resolve(edu, a);
    TenantAccess anasAccess = resolver.resolve(ana, a);
    String email = "acc33-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  create.execute(
                      new CreateInvitationCommand(
                          edusAccess, InvitationEmail.of(email), MembershipRole.MEMBER));
                  return null;
                },
                () -> {
                  changeRole.execute(
                      new ChangeMemberRoleCommand(
                          anasAccess, edu.identityId(), MembershipRole.MEMBER));
                  return null;
                }));

    assertThat(outcomes.get(1)).isNull();
    assertThat(pendingOf(edu)).isZero();
    long issued = count("select count(*) from public.invitations where email = ?", email);
    if (outcomes.get(0) == null) {
      assertThat(issued).isEqualTo(1);
      assertThat(
              count(
                  "select count(*) from public.audit_events e join public.invitations i"
                      + " on i.id::text = e.resource_id where i.email = ? and e.action = ?",
                  email,
                  ON_LOSS))
          .isEqualTo(1);
    } else {
      assertThat(outcomes.get(0)).isInstanceOf(MembershipChangedConcurrentlyException.class);
      assertThat(issued).isZero();
    }
  }

  /**
   * Scenario 18: Bia revokes Edu's invitation by hand while Ana removes Edu. Exactly one of the two
   * revokes it, so the invitation carries exactly one revocation event: the manual one, or the one
   * of the authority loss, never both.
   */
  @Test
  void aManualAndAnAutomaticRevocationNeverBothHappen() throws Exception {
    IssuedInvitation issued = invite(edu, MembershipRole.MEMBER);
    TenantAccess biasAccess = resolver.resolve(bia, a);
    TenantAccess anasAccess = resolver.resolve(ana, a);

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  revoke.execute(new RevokeInvitationCommand(biasAccess, issued.invitation().id()));
                  return null;
                },
                () -> {
                  remove.execute(new RemoveMemberCommand(anasAccess, edu.identityId()));
                  return null;
                }));

    assertThat(outcomes.get(1)).isNull();
    assertThat(status(issued)).isEqualTo("REVOKED");
    long manual = events(issued, "invitation.revoked");
    long automatic = events(issued, ON_LOSS);
    assertThat(manual + automatic).isEqualTo(1);
    if (outcomes.get(0) == null) {
      assertThat(manual).isEqualTo(1);
    } else {
      assertThat(outcomes.get(0)).isInstanceOf(InvitationNotPendingException.class);
      assertThat(automatic).isEqualTo(1);
    }
  }

  /**
   * Two OWNERs change Edu at once: Ana demotes Edu to MEMBER while Bia removes Edu. Whatever the
   * order, Edu ends removed and each of Edu's invitations is revoked exactly once.
   */
  @Test
  void twoOwnersChangingTheSameAdminRevokeEachInvitationOnce() throws Exception {
    List<IssuedInvitation> issued =
        List.of(invite(edu, MembershipRole.MEMBER), invite(edu, MembershipRole.VIEWER));
    TenantAccess anasAccess = resolver.resolve(ana, a);
    TenantAccess biasAccess = resolver.resolve(bia, a);

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  changeRole.execute(
                      new ChangeMemberRoleCommand(
                          anasAccess, edu.identityId(), MembershipRole.MEMBER));
                  return null;
                },
                () -> {
                  remove.execute(new RemoveMemberCommand(biasAccess, edu.identityId()));
                  return null;
                }));

    assertThat(outcomes.get(1)).isNull();
    assertThat(
            text(
                "select status from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                edu.identityId().value()))
        .isEqualTo("REVOKED");
    for (IssuedInvitation invitation : issued) {
      assertThat(status(invitation)).isEqualTo("REVOKED");
      assertThat(events(invitation, ON_LOSS)).isEqualTo(1);
    }
  }

  /**
   * Scenario 5 of the concurrency analysis: Edu is demoted in A while issuing an invitation in B.
   * Nothing is shared between the two organizations: both succeed, and B's invitation is pending.
   */
  @Test
  void aDemotionInOneOrganizationDoesNotBlockOrTouchAnother() throws Exception {
    TenantId b = scenario.organization("Autoridade concorrente B");
    scenario.grant(b, ana.identityId(), MembershipRole.OWNER);
    scenario.grant(b, edu.identityId(), MembershipRole.ADMIN);
    TenantAccess edusAccessToB = resolver.resolve(edu, b);
    TenantAccess anasAccessToA = resolver.resolve(ana, a);
    String email = "acc33-b-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  create.execute(
                      new CreateInvitationCommand(
                          edusAccessToB, InvitationEmail.of(email), MembershipRole.MEMBER));
                  return null;
                },
                () -> {
                  changeRole.execute(
                      new ChangeMemberRoleCommand(
                          anasAccessToA, edu.identityId(), MembershipRole.VIEWER));
                  return null;
                }));

    assertThat(outcomes).containsOnlyNulls();
    assertThat(
            text(
                "select status from public.invitations where tenant_id = ? and email = ?",
                b.value(),
                email))
        .isEqualTo("PENDING");
  }

  // ------------------------------------------------------------------------------------ helpers

  /** Runs every task on its own thread; all start together at a barrier. Returns their failures. */
  private static List<Throwable> together(List<Callable<Void>> tasks) throws Exception {
    CyclicBarrier start = new CyclicBarrier(tasks.size());
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
    try {
      List<Future<Throwable>> futures = new ArrayList<>();
      for (Callable<Void> task : tasks) {
        futures.add(
            pool.submit(() -> {
              start.await(30, TimeUnit.SECONDS);
              return catchThrowable(task::call);
            }));
      }
      List<Throwable> outcomes = new ArrayList<>();
      for (Future<Throwable> future : futures) {
        outcomes.add(future.get(60, TimeUnit.SECONDS));
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }

  private IssuedInvitation invite(AuthenticatedIdentity issuer, MembershipRole role) {
    String email = "acc33-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    return create.execute(
        new CreateInvitationCommand(resolver.resolve(issuer, a), InvitationEmail.of(email), role));
  }

  private AuthenticatedIdentity register(String label) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private long pendingOf(AuthenticatedIdentity issuer) throws SQLException {
    return count(
        "select count(*) from public.invitations"
            + " where tenant_id = ? and invited_by = ? and status = 'PENDING'",
        a.value(),
        issuer.identityId().value());
  }

  private static String status(IssuedInvitation invitation) throws SQLException {
    return text("select status from public.invitations where id = ?", invitation.invitation().id());
  }

  private static long events(IssuedInvitation invitation, String action) throws SQLException {
    return count(
        "select count(*) from public.audit_events where resource_id = ? and action = ?",
        invitation.invitation().id().toString(),
        action);
  }

  private static long count(String sql, Object... parameters) throws SQLException {
    return Long.parseLong(text(sql.replace("count(*)", "count(*)::text"), parameters));
  }

  private static String text(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getString(1);
      }
    }
  }
}
