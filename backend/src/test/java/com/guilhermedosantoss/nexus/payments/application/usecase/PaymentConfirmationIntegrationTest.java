package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.await;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.GetEntitlementSummaryUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.ObservedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.ControlledPaymentGateway;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Confirmação de um pagamento no PostgreSQL, com a role de runtime (PAY-04): o pagamento, o período
 * PRO e a trilha são uma transação só, e, cheguem quantas confirmações chegarem, começa um único
 * período. O estado do plano, o repositório, a ativação e a trilha são os reais; o provedor é
 * controlado pelo teste.
 *
 * <p>Toda leitura do resultado é feita pelo superusuário. O pool de runtime deste contexto tem
 * quatro conexões, e um teste depende de ele ser menor do que as confirmações que inicia.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentConfirmationIntegrationTest {

  private static final String CONFIRMED = "payment.confirmed SYSTEM";
  private static final String ACTIVATED = "subscription.activated SYSTEM";
  private static final String DIVERGENT = "payment.divergence_detected SYSTEM";

  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private LockProPlanOfferUseCase planOffer;
  @Autowired private IsPaidPlanInForceUseCase paidPlanInForce;
  @Autowired private RecordEndedPeriodsUseCase endedPeriods;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private LockProjectQuotaUseCase planState;
  @Autowired private ActivateSubscriptionUseCase activation;
  @Autowired private GetEntitlementSummaryUseCase entitlements;
  @Autowired private PaymentStore store;
  @Autowired private NotifiedCharges announcements;
  @Autowired private PaymentCheckQueue checks;
  @Autowired private PaymentDivergenceLog divergences;
  @Autowired private PaymentContradictionLog contradictions;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private HikariDataSource pool;

  private final ControlledPaymentGateway provider = new ControlledPaymentGateway();

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario plans;
  private CreatePaymentUseCase create;
  private ConfirmPaymentUseCase confirm;
  private TenantId a;
  private TenantAccess owner;

  @BeforeEach
  void anOrganizationOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    plans = new ProjectQuotaScenario(scenario, startFreePlan);
    confirm = confirming(activation, audit);
    create =
        new DefaultCreatePaymentUseCase(
            guard,
            transactions,
            planOffer,
            paidPlanInForce,
            endedPeriods,
            membershipRole,
            store,
            announcements,
            checks,
            Optional.of(provider),
            audit,
            confirm);
    a = plans.organizationOnFree("Confirmação");
    owner = owner(a);
  }

  // ----------------------------------------------------------------------- um pagamento confirmado

  /** Da compra aos cinquenta projetos, com tudo o que é escrito no caminho. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aPaidChargeIsAConfirmedPaymentAndThirtyDaysOfPro(PaymentMethod method) throws SQLException {
    PaymentId payment = buy(method);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(PaymentFixture.of(a)).containsExactly(method + " CONFIRMED 4990 2");
    // Um só instante para os dois: o período começa quando o pagamento é confirmado, até o
    // microssegundo.
    assertThat(
            PaymentFixture.texts(
                "select concat_ws(' ', s.plan_code, s.status, s.ends_at - s.starts_at,"
                    + " case when s.starts_at = p.confirmed_at then 'from the confirmation' end)"
                    + " from public.subscriptions s join public.payments p"
                    + " on (p.tenant_id, p.id) = (s.tenant_id, s.payment_id)"
                    + " where s.tenant_id = ? and p.id = ?",
                a.value(),
                payment.value()))
        .containsExactly("PRO ACTIVE 30 days from the confirmation");
    assertThat(trail())
        .containsExactly(
            "payment.created IDENTITY " + owner.context().identityId(), CONFIRMED, ACTIVATED);
    assertThat(
            PaymentFixture.texts(
                "select pix_code from public.payments where id = ?", payment.value()))
        .as("the code is erased with the outcome")
        .containsExactly((String) null);
    EntitlementSummary plan = entitlements.execute(owner);
    assertThat(plan.plan()).isEqualTo(PlanCode.PRO);
    assertThat(plan.activeProjectLimit()).isEqualTo(50);
  }

  /** Cada evento nomeia aquilo de que trata, e o que todos leem não nomeia o pagamento. */
  @Test
  void theEventsNameThePaymentAndThePeriod() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    confirm(payment);

    assertThat(resourceOf("payment.confirmed")).containsExactly("payment " + payment);
    assertThat(resourceOf("subscription.activated"))
        .isEqualTo(
            PaymentFixture.texts(
                "select 'subscription ' || id from public.subscriptions"
                    + " where tenant_id = ? and plan_code = 'PRO'",
                a.value()));
  }

  /** No momento em que o provedor é consultado, nada está aberto e nada está bloqueado. */
  @Test
  void theProviderIsAskedWithNothingOpenAndNothingLocked() {
    PaymentId payment = buy(PaymentMethod.PIX);
    List<Object> seen = new ArrayList<>();
    provider.whenAsked(reference -> {
      seen.add(TransactionSynchronizationManager.isActualTransactionActive());
      // Recusado na hora se alguém segurasse uma das duas linhas.
      seen.addAll(
          read(
              "select 'free' from public.usage u join public.payments p using (tenant_id)"
                  + " where u.tenant_id = ? for update nowait"));
      return provider.simulated(reference);
    });

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(seen).containsExactly(false, "free");
  }

  /**
   * Mais confirmações do que conexões, todas esperando o provedor ao mesmo tempo, e a aplicação
   * continua atendendo todos os demais. Com uma conexão presa em cada uma, isto não terminaria.
   */
  @Test
  void aSlowProviderHoldsNoConnection() throws Exception {
    int confirmations = pool.getMaximumPoolSize() + 2;
    List<ConfirmPaymentCommand> commands = new ArrayList<>();
    for (int i = 0; i < confirmations; i++) {
      TenantId tenant = plans.organizationOnFree("Consulta lenta");
      commands.add(command(tenant, buy(owner(tenant), PaymentMethod.PIX)));
    }
    CountDownLatch allWaiting = new CountDownLatch(confirmations);
    CountDownLatch answer = new CountDownLatch(1);
    provider.whenAsked(reference -> {
      allWaiting.countDown();
      await(answer);
      return provider.simulated(reference);
    });
    ExecutorService threads = Executors.newFixedThreadPool(confirmations);
    try {
      List<Future<ConfirmationOutcome>> pending =
          commands.stream().map(command -> threads.submit(() -> confirm.execute(command))).toList();
      await(allWaiting);

      createProject.execute(new CreateProjectCommand(owner, "Enquanto espera", null));

      answer.countDown();
      for (Future<ConfirmationOutcome> confirmation : pending) {
        assertThat(result(confirmation)).isEqualTo(ConfirmationOutcome.ACTIVATED);
      }
    } finally {
      answer.countDown();
      threads.shutdownNow();
    }
  }

  // --------------------------------------------------------------------------- um período, e só um

  /**
   * A notificação, a repetição dela, a reconciliação e alguém olhando a página, todos com a mesma
   * resposta em mãos ao mesmo tempo. Um deles ativa; os outros encontram feito.
   */
  @RepeatedTest(5)
  void twelveConfirmationsAtOnceAreOneActivation() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    CountDownLatch allAsked = new CountDownLatch(12);
    provider.whenAsked(reference -> {
      allAsked.countDown();
      await(allAsked);
      return provider.simulated(reference);
    });

    List<ConfirmationOutcome> outcomes = simultaneously(12, i -> confirm(payment));

    assertThat(outcomes)
        .hasSize(12)
        .containsOnlyOnce(ConfirmationOutcome.ACTIVATED)
        .containsOnly(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.UNCHANGED);
    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /** Mais tarde o pagamento nem é consultado, e nada é escrito de novo. */
  @Test
  void aConfirmationRepeatedLaterChangesNothing() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    confirm(payment);
    provider.whenAsked(reference -> {
      throw new AssertionError("A confirmed payment is not asked about");
    });

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertActivatedOnce("CREDIT_CARD CONFIRMED 4990 2");
  }

  /**
   * O plano terminou, a rotina da plataforma ainda não rodou e a organização compra de novo: a
   * compra registra o fim, então quem lê a trilha encontra o plano que terminou antes do que
   * começou. São de duas transações, porque dois eventos de uma só têm o mesmo instante.
   */
  @Test
  void whoBuysAgainReadsThatThePlanEndedBeforeTheNextBegan() throws SQLException {
    Instant now = Instant.now();
    UUID ended =
        ProjectQuotaScenario.paidPeriod(
            a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(
            PaymentFixture.texts(
                "select concat_ws(' ', e.action, s.payment_id = ?) from public.audit_events e"
                    + " join public.subscriptions s on s.id::text = e.resource_id"
                    + " where e.tenant_id = ? and e.resource_type = 'subscription'"
                    + " order by e.occurred_at",
                payment.value(),
                a.value()))
        .containsExactly("subscription.expired f", "subscription.activated t");
    assertThat(
            PaymentFixture.texts(
                "select count(distinct occurred_at) from public.audit_events"
                    + " where tenant_id = ? and resource_type = 'subscription'",
                a.value()))
        .containsExactly("2");
    assertThat(
            PaymentFixture.texts(
                "select resource_id from public.audit_events"
                    + " where tenant_id = ? and action = 'subscription.expired'",
                a.value()))
        .containsExactly(ended.toString());
  }

  /**
   * Há um período em vigor e outro pagamento é confirmado: o dinheiro foi recebido e fica
   * registrado assim, não há segundo período, e alguém precisa devolvê-lo.
   */
  @Test
  void aPaymentWithAPeriodInForceIsConfirmedAndBuysNothing(CapturedOutput output)
      throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);

    assertThat(statusOf(payment)).containsExactly("CONFIRMED");
    assertThat(paidPeriods()).hasSize(1).doesNotContain(payment.toString());
    assertThat(divergencesOf(payment)).containsExactly("DUPLICATE_PAYMENT 4990 BRL");
    assertThat(trail()).contains(CONFIRMED, DIVERGENT).doesNotContain(ACTIVATED);
    // O nível está na mesma linha: um aviso é aquilo por que alguém é chamado.
    assertThat(output.getAll().lines())
        .filteredOn(line -> line.contains("Payment " + payment + " received money that"))
        .singleElement()
        .asString()
        .contains(" WARN ", "somebody has to look at: DUPLICATE_PAYMENT");
  }

  // ---------------------------------------------------------------------------------- tudo ou nada

  /**
   * A falha ocorre quando o período e o evento dele são escritos, ou quando tudo já foi: nada disso
   * fica, e o pagamento é confirmado na próxima vez que alguém perguntar.
   */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aFailureAfterAnyOfTheWritesUndoesTheOthers(boolean afterThePeriod) throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    ActivateSubscriptionUseCase failingActivation =
        command -> {
          Boolean activated = activation.execute(command);
          failIf(afterThePeriod);
          return activated;
        };
    RecordAuditEventUseCase failingTrail =
        record -> {
          audit.execute(record);
          failIf(!afterThePeriod);
        };

    assertThatThrownBy(
            () -> confirming(failingActivation, failingTrail).execute(command(a, payment)))
        .isInstanceOf(IllegalStateException.class);

    assertNothingWasDecided();
    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);
    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /**
   * O mesmo para um pagamento que não compra nada: a confirmação e o registro da divergência são um
   * fato só, ou haveria dinheiro a devolver de que ninguém sabe.
   */
  @Test
  void aFailureUndoesAPaymentThatBuysNothing() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    RecordAuditEventUseCase failingTrail =
        record -> {
          audit.execute(record);
          failIf(record.action() == AuditAction.PAYMENT_DIVERGENCE_DETECTED);
        };

    assertThatThrownBy(() -> confirming(activation, failingTrail).execute(command(a, payment)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(statusOf(payment)).containsExactly("AWAITING_PAYMENT");
    assertThat(divergencesOf(payment)).isEmpty();
    assertThat(trail()).hasSize(1);
    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);
    assertThat(divergencesOf(payment)).containsExactly("DUPLICATE_PAYMENT 4990 BRL");
  }

  /**
   * Quem abrisse uma transação em volta da confirmação a seguraria enquanto o provedor pensa. A
   * transação do tenant seria unida em silêncio; quem recusa é o gateway.
   */
  @Test
  void aConfirmationInsideATransactionIsRefusedBeforeTheProviderIsAsked() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    provider.whenAsked(reference -> {
      throw new AssertionError("The provider was asked with a transaction open");
    });
    ConfirmPaymentCommand command = command(a, payment);

    assertThatThrownBy(
            () -> transactions.execute(command.context(), () -> confirm.execute(command)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("A transaction is open");

    assertNothingWasDecided();
  }

  /**
   * Alguém segura o pagamento por mais tempo do que a espera limitada: a confirmação desiste com
   * uma falha transitória, com o estado do plano liberado e nada escrito.
   */
  @Test
  void aPaymentHeldByAnotherTransactionIsAPassingFailure() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      hold(holder, "select 1 from public.payments where tenant_id = ? for update");

      assertThatThrownBy(() -> confirm(payment)).isInstanceOf(TransientDataAccessException.class);
      holder.rollback();
    }

    assertNothingWasDecided();
    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);
  }

  // ------------------------------------------------------------------ compras, projetos, suspensão

  /**
   * A pessoa proprietária troca o Pix por um cartão enquanto o Pix está sendo confirmado (R-20). As
   * duas requisições perguntam ao provedor, e uma só escreve a resposta; seja qual for, o período
   * começa uma vez e o cartão nunca é cobrado.
   */
  @RepeatedTest(5)
  void aConfirmationAgainstAChangeOfMethodNeverChargesTwice() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);

    List<String> outcomes =
        simultaneously(
            2,
            i -> {
              if (i == 0) {
                return confirm(pix).name();
              }
              try {
                buy(PaymentMethod.CREDIT_CARD);
                return "charged";
              } catch (PaidPlanInForceException refused) {
                return "refused";
              }
            });

    assertThat(outcomes.getFirst()).isIn("ACTIVATED", "UNCHANGED");
    assertThat(outcomes.getLast()).isEqualTo("refused");
    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /**
   * O provedor mostrou o Pix pago a uma confirmação e, antes de ela conseguir escrever, cancelado a
   * quem trocava de método. Vale o que é verdade sob o lock: o Pix está encerrado, e o dinheiro é
   * atrasado. Ele não se perde nem ativa um segundo período.
   */
  @Test
  void aPixClosedAfterTheProviderShowedItsMoneyIsLateMoney() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAsked(reference -> {
      ChargeObservation paid = provider.simulated(reference);
      provider.whenAskedAbout(ChargeObservation.Canceled::new);
      buy(PaymentMethod.CREDIT_CARD);
      return paid;
    });

    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
    assertThat(divergencesOf(pix)).containsExactly("LATE_PAYMENT 4990 BRL");
    assertThat(paidPeriods()).isEmpty();
  }

  /** A compra espera a confirmação e enxerga o período que ela deixou. */
  @Test
  void aPurchaseThatWaitedForTheConfirmationIsRefused() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);

    assertThatThrownBy(() -> afterWaitingForTheConfirmationOf(pix, () -> buy(PaymentMethod.PIX)))
        .hasCauseInstanceOf(PaidPlanInForceException.class);

    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /** Um projeto pedido no limite do FREE, enquanto o PRO está sendo ativado, é criado. */
  @Test
  void aProjectThatWaitedForTheConfirmationFindsTheNewLimit() throws Exception {
    ProjectQuotaScenario.occupy(a, owner.context().identityId(), 5);
    PaymentId pix = buy(PaymentMethod.PIX);

    afterWaitingForTheConfirmationOf(
        pix, () -> createProject.execute(new CreateProjectCommand(owner, "Sexto projeto", null)));

    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(6);
    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /**
   * A resposta a uma compra é guardada por uma transação que bloqueia o pagamento e não o estado do
   * plano. Uma confirmação que chega nesse meio-tempo espera por ela e decide sobre o que ela
   * escreveu.
   */
  @Test
  void aConfirmationDecidesOnWhatTheLastTransactionWrote() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    ExecutorService threads = Executors.newSingleThreadExecutor();
    try (Connection writer = PostgresTestDatabase.shared().connectAsSuperuser()) {
      writer.setAutoCommit(false);
      hold(
          writer,
          "update public.payments set status = 'PROCESSING' where tenant_id = ? returning id");
      Future<ConfirmationOutcome> confirmation = threads.submit(() -> confirm(payment));
      awaitLockWaiter("%from public.payments%for update%");
      writer.commit();

      assertThat(result(confirmation)).isEqualTo(ConfirmationOutcome.ACTIVATED);
    } finally {
      threads.shutdownNow();
    }
    assertThat(historyOf(payment))
        .containsExactly("CREATED", "AWAITING_PAYMENT", "PROCESSING", "CONFIRMED");
    assertActivatedOnce("PIX CONFIRMED 4990 3");
  }

  /**
   * A resposta à criação se perdeu e a referência da cobrança chegou por outro caminho: o pagamento
   * ainda está CREATED quando é confirmado, e o histórico dele não pula nenhum passo.
   */
  @Test
  void aPaymentThatWasNeverHeardAboutIsProcessingBeforeItIsConfirmed() throws SQLException {
    PaymentId payment = createdWithItsReference(PaymentMethod.CREDIT_CARD);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(historyOf(payment)).containsExactly("CREATED", "PROCESSING", "CONFIRMED");
    assertThat(paidPeriods()).containsExactly(payment.toString());
  }

  /** A organização está no limite do FREE: recusada antes da confirmação, atendida depois dela. */
  @Test
  void theSixthProjectIsCreatedAsSoonAsThePaymentIsConfirmed() throws SQLException {
    ProjectQuotaScenario.occupy(a, owner.context().identityId(), 5);
    PaymentId payment = buy(PaymentMethod.PIX);
    CreateProjectCommand sixth = new CreateProjectCommand(owner, "Sexto projeto", null);
    assertThatThrownBy(() -> createProject.execute(sixth))
        .isInstanceOf(ProjectQuotaExceededException.class);

    confirm(payment);
    createProject.execute(sixth);

    assertThat(ProjectQuotaScenario.counter(a)).isEqualTo(6);
  }

  /** O que foi pago é entregue, e a suspensão, que é sobre outra coisa, permanece. */
  @Test
  void aSuspendedOrganizationGetsItsPeriodAndStaysSuspended() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    TenantAccessScenario.suspend(a);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertActivatedOnce("PIX CONFIRMED 4990 2");
    assertThat(PaymentFixture.texts("select status from public.tenants where id = ?", a.value()))
        .containsExactly("SUSPENDED");
  }

  // -------------------------------------------------------------------------------- outro dinheiro

  /** O provedor cancelou o Pix, o cartão feito em seguida foi recusado, e o dinheiro apareceu. */
  @Test
  void aLatePaymentIsRecordedOnceAndActivatesNothing() throws SQLException {
    PaymentId pix = canceledPixThatWillShowMoney();

    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(statusOf(pix)).containsExactly("CANCELED");
    assertThat(divergencesOf(pix)).containsExactly("LATE_PAYMENT 4990 BRL");
    assertThat(trail()).containsOnlyOnce(DIVERGENT).doesNotContain(CONFIRMED, ACTIVATED);
    assertThat(paidPeriods()).isEmpty();
  }

  /** Duas confirmações que veem o mesmo dinheiro atrasado são uma divergência e um evento. */
  @RepeatedTest(3)
  void eightConfirmationsOfTheSameLateMoneyAreOneDivergence() throws Exception {
    PaymentId pix = canceledPixThatWillShowMoney();

    List<ConfirmationOutcome> outcomes = simultaneously(8, i -> confirm(pix));

    assertThat(outcomes).containsOnlyOnce(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(divergencesOf(pix)).hasSize(1);
    assertThat(trail()).containsOnlyOnce(DIVERGENT);
  }

  /** O preço é o nosso. Um provedor que mostra outro não confirma nada. */
  @ParameterizedTest
  @CsvSource({"4989, BRL", "4991, BRL", "4990, USD"})
  void anotherAmountOrCurrencyConfirmsNothing(long cents, String currency) throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(
            new ReceivedMoney(
                payment, reference, new Money(cents, Currency.getInstance(currency)))));

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(statusOf(payment)).containsExactly("AWAITING_PAYMENT");
    assertThat(divergencesOf(payment)).containsExactly("AMOUNT_MISMATCH " + cents + " " + currency);
    assertThat(paidPeriods()).isEmpty();
  }

  /** O provedor mostra a cobrança como de outro pagamento. Ninguém sabe de quem é o dinheiro. */
  @Test
  void moneyOfAnotherPaymentChangesNothing() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(
            new ReceivedMoney(PaymentId.generate(), reference, Money.brl(4990))));

    assertThatThrownBy(() -> confirm(payment)).isInstanceOf(IllegalArgumentException.class);

    assertNothingWasDecided();
  }

  // ---------------------------------------------------------------------------------- sem dinheiro

  /** Cada resposta sem dinheiro, até a linha, o histórico dela e a trilha. */
  @ParameterizedTest
  @CsvSource({
    "DECLINED, PIX,         false, CLOSED_UNPAID, DECLINED,         payment.declined SYSTEM",
    "DECLINED, CREDIT_CARD, false, CLOSED_UNPAID, DECLINED,         payment.declined SYSTEM",
    "CANCELED, CREDIT_CARD, false, CLOSED_UNPAID, CANCELED,         payment.canceled SYSTEM",
    "CANCELED, PIX,         false, CLOSED_UNPAID, CANCELED,         payment.canceled SYSTEM",
    "CANCELED, PIX,         true,  CLOSED_UNPAID, EXPIRED,          payment.expired SYSTEM",
    "PENDING,  PIX,         true,  UNCHANGED,     AWAITING_PAYMENT, ",
    "UNKNOWN,  CREDIT_CARD, false, NOT_KNOWN,     PROCESSING,       "
  })
  void anAnswerWithoutMoneyActivatesNothing(
      String shown,
      PaymentMethod method,
      boolean pastTheDeadline,
      ConfirmationOutcome outcome,
      String status,
      String event)
      throws SQLException {
    PaymentId payment = buy(method);
    if (pastTheDeadline) {
      endTheDeadline(payment);
    }
    provider.whenAskedAbout(charged ->
        switch (shown) {
          case "DECLINED" -> new ChargeObservation.Declined(charged);
          case "CANCELED" -> new ChargeObservation.Canceled(charged);
          case "PENDING" -> new ChargeObservation.Pending(charged);
          default -> new ChargeObservation.Unknown();
        });

    assertThat(confirm(payment)).isEqualTo(outcome);

    assertThat(statusOf(payment)).containsExactly(status);
    assertThat(historyOf(payment)).hasSize(event == null ? 2 : 3).endsWith(status);
    assertThat(trail()).hasSize(event == null ? 1 : 2);
    if (event != null) {
      assertThat(trail()).contains(event);
    }
    assertThat(paidPeriods()).isEmpty();
  }

  /** Expirou aqui só porque o provedor encerrou a cobrança; a organização pode comprar de novo. */
  @Test
  void anUnpaidChargeFreesTheOrganizationToBuyAgain() throws SQLException {
    PaymentId first = buy(PaymentMethod.CREDIT_CARD);
    provider.whenAskedAbout(ChargeObservation.Declined::new);
    confirm(first);

    PaymentId second = buy(PaymentMethod.CREDIT_CARD);
    provider.whenAsked(provider::simulated);

    assertThat(confirm(second)).isEqualTo(ConfirmationOutcome.ACTIVATED);
    assertThat(PaymentFixture.of(a))
        .containsExactly("CREDIT_CARD DECLINED 4990 2", "CREDIT_CARD CONFIRMED 4990 2");
  }

  // ------------------------------------------------------------------------------------ isolamento

  /** O pagamento de B, pedido no contexto de A, não existe, e ninguém é consultado. */
  @Test
  void aPaymentOfAnotherOrganizationDoesNotExist() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    PaymentId ofB = buy(owner(b), PaymentMethod.PIX);
    provider.whenAsked(reference -> {
      throw new AssertionError("A payment that does not exist is not asked about");
    });

    assertThatThrownBy(() -> confirm.execute(command(a, ofB)))
        .isInstanceOf(PaymentNotFoundException.class);

    assertThat(PaymentFixture.of(b)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(trail()).isEmpty();
  }

  /**
   * Duas organizações pagam ao mesmo tempo: nenhuma espera a outra, e cada uma recebe o que é seu.
   */
  @Test
  void twoOrganizationsAreActivatedIndependently() throws Exception {
    TenantId b = plans.organizationOnFree("Outra compradora");
    List<ConfirmPaymentCommand> both =
        List.of(
            command(a, buy(PaymentMethod.PIX)),
            command(b, buy(owner(b), PaymentMethod.CREDIT_CARD)));
    CountDownLatch bothInside = new CountDownLatch(2);
    ConfirmPaymentUseCase together =
        confirming(
            command -> {
              // Só é possível se cada uma segura os próprios locks enquanto a outra segura os dela.
              bothInside.countDown();
              await(bothInside);
              return activation.execute(command);
            },
            audit);

    assertThat(simultaneously(2, i -> together.execute(both.get(i))))
        .containsOnly(ConfirmationOutcome.ACTIVATED);

    assertActivatedOnce("PIX CONFIRMED 4990 2");
    assertThat(PaymentFixture.of(b)).containsExactly("CREDIT_CARD CONFIRMED 4990 2");
  }

  // ------------------------------------------------------------------------------------ o provedor

  private static void failIf(boolean now) {
    if (now) {
      throw new IllegalStateException("failure injected after the write");
    }
  }

  private ConfirmPaymentUseCase confirming(
      ActivateSubscriptionUseCase activating, RecordAuditEventUseCase trail) {
    return new DefaultConfirmPaymentUseCase(
        transactions,
        store,
        divergences,
        contradictions,
        // Como em produção, onde nenhum gateway é alcançado sem este em volta dele.
        Optional.of(new ObservedPaymentGateway(provider, new SimpleMeterRegistry())),
        planState,
        activating,
        trail);
  }

  /**
   * Executa {@code request} enquanto a confirmação de {@code payment} está parada logo antes de o
   * período começar, e só deixa a confirmação seguir quando o PostgreSQL diz que a requisição está
   * esperando o estado do plano. Assim a requisição sempre decide depois dela, nunca por sorte.
   */
  private <T> T afterWaitingForTheConfirmationOf(PaymentId payment, Callable<T> request)
      throws Exception {
    CountDownLatch activating = new CountDownLatch(1);
    CountDownLatch requestWaiting = new CountDownLatch(1);
    ConfirmPaymentUseCase slow =
        confirming(
            command -> {
              activating.countDown();
              await(requestWaiting);
              return activation.execute(command);
            },
            audit);
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      Future<ConfirmationOutcome> confirmation =
          threads.submit(() -> slow.execute(command(a, payment)));
      await(activating);
      Future<T> requested = threads.submit(request);
      awaitLockWaiter("%from public.usage%for update%");
      requestWaiting.countDown();

      assertThat(result(confirmation)).isEqualTo(ConfirmationOutcome.ACTIVATED);
      return result(requested);
    } finally {
      requestWaiting.countDown();
      threads.shutdownNow();
    }
  }

  /** Um pagamento cuja referência é conhecida e que nenhuma resposta tirou da criação. */
  private PaymentId createdWithItsReference(PaymentMethod method) {
    Payment created =
        Payment.create(
            a,
            owner.context().identityId(),
            new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
            method,
            Optional.empty());
    ProviderReference reference =
        provider.requestCharge(created, SyntheticPayer.DOCUMENT).chargeReference().orElseThrow();
    transactions.execute(
        owner.context(),
        () -> {
          StoredPayment stored =
              store
                  .insert(
                      created,
                      PaymentProvider.SIMULATED,
                      IdempotencyKey.of("compra-" + UUID.randomUUID()),
                      PurchaseFingerprint.of(PaidPlan.PRO, method))
                  .orElseThrow();
          return store
              .update(
                  created.identifyAs(reference).orElseThrow(), Optional.empty(), stored.version())
              .orElseThrow();
        });
    return created.id();
  }

  private ConfirmationOutcome confirm(PaymentId payment) {
    return confirm.execute(command(a, payment));
  }

  /** Ninguém em particular: quem dispara uma confirmação não é o autor dela. */
  private static ConfirmPaymentCommand command(TenantId tenant, PaymentId payment) {
    return new ConfirmPaymentCommand(
        new TenantContext(tenant, new IdentityId(UUID.randomUUID())), payment);
  }

  /** Um Pix que deu lugar a um cartão recusado, e que o provedor mostra pago dali em diante. */
  private PaymentId canceledPixThatWillShowMoney() {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Canceled::new);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    provider.whenAsked(provider::simulated);
    return pix;
  }

  private PaymentId buy(PaymentMethod method) {
    return buy(owner, method);
  }

  private PaymentId buy(TenantAccess buyer, PaymentMethod method) {
    return create
        .execute(
            new CreatePaymentCommand(
                buyer,
                "compra-" + UUID.randomUUID(),
                PaidPlan.PRO,
                method,
                SyntheticPayer.DOCUMENT))
        .id();
  }

  private TenantAccess owner(TenantId tenant) {
    String subject = "proprietaria-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return resolver.resolve(
        new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject), tenant);
  }

  // -------------------------------------------------------------------------- leitura do resultado

  /** Um pagamento confirmado, um período, um evento de cada, e nada a devolver. */
  private void assertActivatedOnce(String payment) throws SQLException {
    assertThat(PaymentFixture.of(a)).containsExactly(payment);
    assertThat(paidPeriods()).hasSize(1);
    assertThat(trail()).hasSize(3).containsOnlyOnce(CONFIRMED).containsOnlyOnce(ACTIVATED);
    assertThat(
            PaymentFixture.texts(
                "select reason from public.payment_divergences where tenant_id = ?", a.value()))
        .isEmpty();
  }

  /** Como a compra deixou: o Pix espera por quem paga e o plano é o FREE. */
  private void assertNothingWasDecided() throws SQLException {
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(paidPeriods()).isEmpty();
    assertThat(trail()).hasSize(1).allMatch(event -> event.startsWith("payment.created"));
  }

  /** Os pagamentos dos períodos PRO de A. */
  private List<String> paidPeriods() throws SQLException {
    return PaymentFixture.texts(
        "select payment_id from public.subscriptions where tenant_id = ? and plan_code = 'PRO'",
        a.value());
  }

  private static List<String> statusOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts("select status from public.payments where id = ?", payment.value());
  }

  /** Todos os estados que o pagamento teve, como o próprio banco os registrou. */
  private static List<String> historyOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select to_status from public.payment_status_changes where payment_id = ? order by version",
        payment.value());
  }

  private static List<String> divergencesOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', reason, amount_cents, currency) from public.payment_divergences"
            + " where payment_id = ? order by detected_at",
        payment.value());
  }

  /** O que foi registrado em A sobre pagamentos e planos, e quem o fez. */
  private List<String> trail() throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', action, actor_kind, actor_identity_id) from public.audit_events"
            + " where tenant_id = ? and resource_type in ('payment', 'subscription')"
            + " order by occurred_at, action",
        a.value());
  }

  private List<String> resourceOf(String action) throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', resource_type, resource_id) from public.audit_events"
            + " where tenant_id = ? and action = ?",
        a.value(),
        action);
  }

  /** Uma leitura dentro da resposta do provedor, onde nenhuma exceção verificada pode sair. */
  private List<String> read(String sql) {
    try {
      return PaymentFixture.texts(sql, a.value());
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  /** Os trinta minutos do Pix terminaram, sem esperar por eles. */
  private static void endTheDeadline(PaymentId payment) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "update public.payments set expires_at = now() - interval '1 second'"
                    + " where id = ?")) {
      statement.setObject(1, payment.value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
  }

  private void hold(Connection holder, String query) throws SQLException {
    try (PreparedStatement statement = holder.prepareStatement(query)) {
      statement.setObject(1, a.value());
      statement.executeQuery().close();
    }
  }
}
