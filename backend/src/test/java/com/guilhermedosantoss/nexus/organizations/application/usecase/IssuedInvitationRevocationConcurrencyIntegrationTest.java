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
 * A revogação na perda de autoridade ({@code GOV-33}) disputando com as outras operações sobre
 * convites e memberships, cada uma na própria transação e conexão, iniciadas juntas numa barreira.
 *
 * <p>Toda operação que toca convites ou memberships de uma organização trava antes as linhas de
 * membership do autor, do alvo e de todo OWNER ativo, na ordem da identidade; toda organização tem
 * um OWNER ativo, então elas se serializam nessas linhas e nunca seguram um lock de convite
 * enquanto esperam um de membership. Cada teste confere o estado gravado com as ordens de execução
 * válidas; nenhum depende de uma ordem específica vencer. O aceite disputando com um rebaixamento
 * ou uma remoção está provado em {@code InvitationAcceptanceConcurrencyIntegrationTest}.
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

  /** A organização A com dois OWNERs, Ana e Bia, e um ADMIN, Edu. */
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
   * Cenário 16: Edu emite um convite enquanto Ana o rebaixa para MEMBER. Ordens válidas: o convite
   * primeiro, e o rebaixamento o revoga; ou o rebaixamento primeiro, e o pedido de Edu, autorizado
   * com um papel que ele não tem mais, é recusado. Nos dois casos, nenhum convite de Edu continua
   * pendente.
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
   * Cenário 18: Bia revoga à mão o convite de Edu enquanto Ana remove Edu. Exatamente uma das duas
   * o revoga, então o convite leva exatamente um evento de revogação: o manual ou o da perda de
   * autoridade, nunca os dois.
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
   * Dois OWNERs mudam Edu ao mesmo tempo: Ana o rebaixa para MEMBER enquanto Bia o remove. Seja
   * qual for a ordem, Edu termina removido, e cada convite dele é revogado exatamente uma vez.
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
   * Cenário 5 da análise de concorrência: Edu é rebaixado em A enquanto emite um convite em B. Nada
   * é compartilhado entre as duas organizações: os dois dão certo, e o convite de B está pendente.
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

  // ------------------------------------------------------------------------------------ auxiliares

  /**
   * Roda cada tarefa na própria thread; todas partem juntas de uma barreira. Devolve as falhas
   * delas.
   */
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
