package com.guilhermedosantoss.nexus.organizations.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationInviterNotAuthorizedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotPendingException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * O aceite de convites sob concorrência real ({@code ACC-04}, FR-ACC-06), no PostgreSQL.
 *
 * <p>O pool da aplicação sobe para 24 conexões só nesta classe, para cada uma das 20 tentativas
 * simultâneas rodar numa conexão própria, em vez de esperar na fila das 4 do contexto de teste
 * compartilhado. Toda tentativa espera numa barreira e parte junto com as outras; nenhuma lê antes
 * para depois decidir: o resultado é decidido por locks de linha, e cada teste confere o estado
 * gravado com as ordens de execução válidas, e não só as exceções.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class InvitationAcceptanceConcurrencyIntegrationTest {

  private static final int ATTEMPTS = 20;

  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private MembershipRepository memberships;
  @Autowired private OrganizationRepository organizations;
  @Autowired private IdentityRegistry identities;
  @Autowired private CreateInvitationUseCase create;
  @Autowired private RevokeInvitationUseCase revoke;
  @Autowired private AcceptInvitationUseCase accept;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private RemoveMemberUseCase removeMember;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity ana;

  @BeforeEach
  void anOrganizationWithAnOwner() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Concorrência");
    ana = register("ana");
    scenario.grant(a, ana.identityId(), MembershipRole.OWNER);
  }

  /**
   * Vinte aceites simultâneos de um convite: um consumo, uma membership, um evento de auditoria.
   */
  @Test
  void twentySimultaneousAcceptancesHaveExactlyOneWinner() throws Exception {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(a, ana, bruno, MembershipRole.MEMBER);
    List<Callable<Void>> attempts = new ArrayList<>();
    for (int index = 0; index < ATTEMPTS; index++) {
      attempts.add(() -> {
        accept.execute(bruno.command(issued.token()));
        return null;
      });
    }

    List<Throwable> outcomes = together(attempts);

    assertThat(outcomes).filteredOn(failure -> failure == null).hasSize(1);
    assertThat(outcomes)
        .filteredOn(failure -> failure != null)
        .hasSize(ATTEMPTS - 1)
        .allSatisfy(
            failure -> assertThat(failure).isInstanceOf(InvitationNotPendingException.class));
    assertThat(
            count(
                "select count(*) from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                bruno.identity.identityId().value()))
        .isEqualTo(1);
    assertThat(
            text(
                "select status || ' ' || accepted_by from public.invitations where id = ?",
                issued.invitation().id()))
        .isEqualTo("ACCEPTED " + bruno.identity.identityId());
    assertThat(
            count(
                "select count(*) from public.audit_events where tenant_id = ? and action = 'invitation.accepted'",
                a.value()))
        .isEqualTo(1);
  }

  /** Um aceite e uma revogação no mesmo instante: uma das duas ordens válidas, nunca as duas. */
  @Test
  void anAcceptanceAndARevocationNeverBothSucceed() throws Exception {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(a, ana, bruno, MembershipRole.MEMBER);
    var ownerAccess = resolver.resolve(ana, a);

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  accept.execute(bruno.command(issued.token()));
                  return null;
                },
                () -> {
                  revoke.execute(
                      new RevokeInvitationCommand(ownerAccess, issued.invitation().id()));
                  return null;
                }));

    String status =
        text("select status from public.invitations where id = ?", issued.invitation().id());
    long joined =
        count(
            "select count(*) from public.memberships where tenant_id = ? and identity_id = ?",
            a.value(),
            bruno.identity.identityId().value());
    assertThat(outcomes).filteredOn(failure -> failure == null).hasSize(1);
    assertThat(outcomes.stream().filter(failure -> failure != null).findFirst().orElseThrow())
        .isInstanceOf(InvitationNotPendingException.class);
    if (status.equals("ACCEPTED")) {
      assertThat(outcomes.get(0)).isNull();
      assertThat(joined).isEqualTo(1);
    } else {
      assertThat(status).isEqualTo("REVOKED");
      assertThat(outcomes.get(1)).isNull();
      assertThat(joined).isZero();
    }
  }

  /**
   * Um aceite e um convite novo para o mesmo endereço no mesmo instante. Ordens válidas: o aceite
   * primeiro, depois um convite pendente novo; ou o novo convite recusado por já haver um pendente,
   * e depois o aceite. O aceite sempre dá certo.
   */
  @Test
  void anAcceptanceAndAReinvitationEndInAValidOrder() throws Exception {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(a, ana, bruno, MembershipRole.MEMBER);

    List<Throwable> outcomes =
        together(
            List.of(
                () -> {
                  accept.execute(bruno.command(issued.token()));
                  return null;
                },
                () -> {
                  invite(a, ana, bruno, MembershipRole.ADMIN);
                  return null;
                }));

    assertThat(outcomes.get(0)).isNull();
    long pending =
        count(
            "select count(*) from public.invitations where tenant_id = ? and email = ? and status = 'PENDING'",
            a.value(),
            bruno.email);
    if (outcomes.get(1) == null) {
      assertThat(pending).isEqualTo(1);
    } else {
      assertThat(outcomes.get(1)).isInstanceOf(InvitationAlreadyPendingException.class);
      assertThat(pending).isZero();
    }
    assertThat(
            text(
                "select role from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                bruno.identity.identityId().value()))
        .isEqualTo("MEMBER");
  }

  /**
   * Uma suspensão que segura a linha da organização faz o aceite esperar no lock compartilhado
   * dele; confirmada a suspensão, o aceite a vê e não admite ninguém. A espera é observada em
   * pg_stat_activity, e não suposta com um sleep.
   */
  @Test
  void anAcceptanceWaitsForAConcurrentSuspensionAndThenRefuses() throws Exception {
    Recipient bruno = recipient("bruno");
    IssuedInvitation issued = invite(a, ana, bruno, MembershipRole.MEMBER);

    try (Connection suspension = PostgresTestDatabase.shared().connectAsSuperuser()) {
      suspension.setAutoCommit(false);
      try (PreparedStatement statement =
          suspension.prepareStatement(
              "update public.tenants set status = 'SUSPENDED', suspended_at = now(),"
                  + " suspension_reason = 'TERMS_VIOLATION' where id = ?")) {
        statement.setObject(1, a.value());
        statement.executeUpdate();
      }
      CompletableFuture<Throwable> acceptance =
          CompletableFuture.supplyAsync(
              () -> catchThrowable(() -> accept.execute(bruno.command(issued.token()))));
      awaitABackendWaitingForALock();
      assertThat(acceptance).isNotDone();
      suspension.commit();

      assertThat(acceptance.get(30, TimeUnit.SECONDS)).isInstanceOf(TenantSuspendedException.class);
    }
    assertThat(text("select status from public.invitations where id = ?", issued.invitation().id()))
        .isEqualTo("PENDING");
    assertThat(
            count(
                "select count(*) from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                bruno.identity.identityId().value()))
        .isZero();
  }

  /**
   * Um aceite e o rebaixamento de quem convidou (um ADMIN que vira VIEWER e não pode mais convidar)
   * no mesmo instante, os dois pelos casos de uso reais. Eles travam a linha de membership de quem
   * convidou, então um espera o outro. Ordens válidas: o aceite primeiro, depois o rebaixamento (os
   * dois dão certo, o convite aceito continua aceito); ou o rebaixamento primeiro, que revoga o
   * convite ({@code GOV-33}), e depois o aceite recusado por não estar mais pendente. O
   * rebaixamento sempre dá certo.
   */
  @Test
  void anAcceptanceAndTheInvitersDemotionEndInAValidOrder() throws Exception {
    InviterRace race = anInvitationFromAnAdmin();

    List<Throwable> outcomes =
        together(
            List.of(
                race.acceptance(),
                () -> {
                  changeRole.execute(
                      new ChangeMemberRoleCommand(
                          resolver.resolve(ana, a),
                          race.inviter().identityId(),
                          MembershipRole.VIEWER));
                  return null;
                }));

    assertThat(outcomes.get(1)).isNull();
    race.assertAValidOrder(outcomes.get(0), Refusal.REVOKED_ON_AUTHORITY_LOSS);
  }

  /** A mesma disputa, com a remoção de quem convidou no lugar de um rebaixamento. */
  @Test
  void anAcceptanceAndTheInvitersRemovalEndInAValidOrder() throws Exception {
    InviterRace race = anInvitationFromAnAdmin();

    List<Throwable> outcomes =
        together(
            List.of(
                race.acceptance(),
                () -> {
                  removeMember.execute(
                      new RemoveMemberCommand(
                          resolver.resolve(ana, a), race.inviter().identityId()));
                  return null;
                }));

    assertThat(outcomes.get(1)).isNull();
    race.assertAValidOrder(outcomes.get(0), Refusal.REVOKED_ON_AUTHORITY_LOSS);
  }

  /**
   * A ordem que as disputas acima não conseguem forçar: uma mudança de quem convidou que segura a
   * linha de membership dele faz o aceite esperá-la (observado em pg_stat_activity); confirmada, o
   * aceite lê de novo quem convidou e recusa. A mudança é feita diretamente em SQL, por fora da
   * administração de membros e, portanto, da revogação da {@code GOV-33}: quem recusa é a
   * conferência do próprio aceite sobre quem convidou, a defesa mantida para mudanças assim.
   * Mostrado para um rebaixamento e para uma remoção.
   */
  @Test
  void anAcceptanceWaitsForTheInvitersChangeAndThenRefuses() throws Exception {
    for (String change :
        List.of(
            "update public.memberships set role = 'VIEWER' where tenant_id = ? and identity_id = ?",
            "update public.memberships set status = 'REVOKED', revoked_at = now()"
                + " where tenant_id = ? and identity_id = ?")) {
      InviterRace race = anInvitationFromAnAdmin();

      try (Connection inviterChange = PostgresTestDatabase.shared().connectAsSuperuser()) {
        inviterChange.setAutoCommit(false);
        try (PreparedStatement statement = inviterChange.prepareStatement(change)) {
          statement.setObject(1, a.value());
          statement.setObject(2, race.inviter().identityId().value());
          statement.executeUpdate();
        }
        CompletableFuture<Throwable> acceptance =
            CompletableFuture.supplyAsync(() -> catchThrowable(() -> race.acceptance().call()));
        awaitABackendWaitingForALock();
        assertThat(acceptance).isNotDone();
        inviterChange.commit();

        race.assertAValidOrder(acceptance.get(30, TimeUnit.SECONDS), Refusal.INVITER_CHECK);
        assertThat(acceptance.get()).isNotNull();
      }
    }
  }

  /** Dez organizações, dez aceites de uma vez: nenhum lock é compartilhado, todos dão certo. */
  @Test
  void acceptancesInDifferentOrganizationsDoNotBlockEachOther() throws Exception {
    List<Callable<Void>> attempts = new ArrayList<>();
    List<TenantId> tenants = new ArrayList<>();
    List<Recipient> people = new ArrayList<>();
    for (int index = 0; index < 10; index++) {
      TenantId tenant = scenario.organization("Paralela " + index);
      AuthenticatedIdentity owner = register("dono" + index);
      scenario.grant(tenant, owner.identityId(), MembershipRole.OWNER);
      Recipient person = recipient("pessoa" + index);
      IssuedInvitation issued = invite(tenant, owner, person, MembershipRole.MEMBER);
      tenants.add(tenant);
      people.add(person);
      attempts.add(() -> {
        accept.execute(person.command(issued.token()));
        return null;
      });
    }

    assertThat(together(attempts)).containsOnlyNulls();
    for (int index = 0; index < 10; index++) {
      assertThat(
              resolver.resolve(people.get(index).identity, tenants.get(index)).context().tenantId())
          .isEqualTo(tenants.get(index));
    }
  }

  // ------------------------------------------------------------------------------------ auxiliares

  /** Por que um aceite recusado foi recusado, e como o convite tem de ficar depois. */
  private enum Refusal {
    /** A administração de membros revogou o convite antes ({@code GOV-33}). */
    REVOKED_ON_AUTHORITY_LOSS,
    /**
     * Quem convidou mudou por fora da administração de membros; a própria conferência do aceite
     * recusou.
     */
    INVITER_CHECK
  }

  /** Um ADMIN novo da organização convida uma pessoa nova como MEMBER. */
  private InviterRace anInvitationFromAnAdmin() {
    AuthenticatedIdentity edu = register("edu");
    scenario.grant(a, edu.identityId(), MembershipRole.ADMIN);
    Recipient bruno = recipient("bruno");
    return new InviterRace(accept, edu, bruno, invite(a, edu, bruno, MembershipRole.MEMBER));
  }

  /**
   * Um convite cujo autor muda enquanto ele é aceito, com os dois resultados válidos, conferidos
   * nas linhas gravadas: aceito (um convite ACCEPTED, uma membership, um evento de aceite, nenhuma
   * revogação) ou recusado (nenhuma membership, nenhum evento de aceite, e o convite como a recusa
   * exige).
   */
  private record InviterRace(
      AcceptInvitationUseCase accept,
      AuthenticatedIdentity inviter,
      Recipient recipient,
      IssuedInvitation issued) {

    Callable<Void> acceptance() {
      return () -> {
        accept.execute(recipient.command(issued.token()));
        return null;
      };
    }

    void assertAValidOrder(Throwable acceptanceOutcome, Refusal refusal) throws SQLException {
      UUID invitation = issued.invitation().id();
      long joined =
          count(
              "select count(*) from public.memberships where identity_id = ?",
              recipient.identity.identityId().value());
      long audited =
          count(
              "select count(*) from public.audit_events"
                  + " where action = 'invitation.accepted' and resource_id = ?",
              invitation.toString());
      long revokedOnLoss =
          count(
              "select count(*) from public.audit_events"
                  + " where action = 'invitation.revoked_on_authority_loss' and resource_id = ?",
              invitation.toString());
      String status = text("select status from public.invitations where id = ?", invitation);
      if (acceptanceOutcome == null) {
        assertThat(status).isEqualTo("ACCEPTED");
        assertThat(joined).isEqualTo(1);
        assertThat(audited).isEqualTo(1);
        assertThat(revokedOnLoss).isZero();
        return;
      }
      assertThat(joined).isZero();
      assertThat(audited).isZero();
      if (refusal == Refusal.REVOKED_ON_AUTHORITY_LOSS) {
        assertThat(acceptanceOutcome).isInstanceOf(InvitationNotPendingException.class);
        assertThat(status).isEqualTo("REVOKED");
        assertThat(revokedOnLoss).isEqualTo(1);
      } else {
        assertThat(acceptanceOutcome).isInstanceOf(InvitationInviterNotAuthorizedException.class);
        assertThat(status).isEqualTo("PENDING");
        assertThat(revokedOnLoss).isZero();
      }
    }
  }

  private record Recipient(AuthenticatedIdentity identity, String email) {

    AcceptInvitationCommand command(String token) {
      return new AcceptInvitationCommand(
          identity, new ProviderEmail(Optional.of(email), true), token);
    }
  }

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

  /** Consulta pg_stat_activity até uma sessão da role de runtime esperar por um lock. */
  private static void awaitABackendWaitingForALock() throws Exception {
    Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (Instant.now().isBefore(deadline)) {
      if (count(
              "select count(*) from pg_stat_activity where usename = ? and wait_event_type = 'Lock'",
              PostgresTestDatabase.RUNTIME_ROLE)
          > 0) {
        return;
      }
      Thread.onSpinWait();
    }
    throw new AssertionError("No runtime session waited for a row lock");
  }

  private Recipient recipient(String label) {
    return new Recipient(
        register(label),
        label + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
  }

  private IssuedInvitation invite(
      TenantId tenant, AuthenticatedIdentity inviter, Recipient to, MembershipRole role) {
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
