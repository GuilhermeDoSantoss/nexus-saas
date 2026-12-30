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
 * Confirming a payment on PostgreSQL, as the runtime role (PAY-04): the payment, the PRO period and
 * the trail are one transaction, and however many confirmations arrive, one period begins. The plan
 * state, the store, the activation and the trail are the real ones; the provider is controlled by
 * the test.
 *
 * <p>Every reading of the outcome is the superuser's. The runtime pool of this context has four
 * connections, and one test depends on it being smaller than the confirmations it starts.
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
  @Autowired private PaymentDivergenceLog divergences;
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
    create =
        new DefaultCreatePaymentUseCase(
            guard,
            transactions,
            planOffer,
            paidPlanInForce,
            endedPeriods,
            membershipRole,
            store,
            Optional.of(provider),
            audit);
    confirm = confirming(activation, audit);
    a = plans.organizationOnFree("Confirmação");
    owner = owner(a);
  }

  // ------------------------------------------------------------------------- one confirmed payment

  /** From the purchase to the fifty projects, with everything that is written on the way. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aPaidChargeIsAConfirmedPaymentAndThirtyDaysOfPro(PaymentMethod method) throws SQLException {
    PaymentId payment = buy(method);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(PaymentFixture.of(a)).containsExactly(method + " CONFIRMED 4990 2");
    // One instant for both: the period begins when the payment is confirmed, to the microsecond.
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

  /**
   * Each event names what it is about, and the one that everybody reads does not name the payment.
   */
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

  /** At the moment that the provider is asked, nothing is open and nothing is locked. */
  @Test
  void theProviderIsAskedWithNothingOpenAndNothingLocked() {
    PaymentId payment = buy(PaymentMethod.PIX);
    List<Object> seen = new ArrayList<>();
    provider.whenAsked(reference -> {
      seen.add(TransactionSynchronizationManager.isActualTransactionActive());
      // Refused at once if anybody held either row.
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
   * More confirmations than connections, all waiting for the provider at the same time, and the
   * application still serves everybody else. With one connection held by each, this would not end.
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

  // ---------------------------------------------------------------------- one period, and only one

  /**
   * The notification, its repetition, the reconciliation and somebody looking at the page, all with
   * the same answer in hand at the same time. One of them activates; the others find it done.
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

  /** Later on, the payment is not even asked about, and nothing is written again. */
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
   * The plan ended, the platform's routine did not run yet, and the organization buys again: the
   * purchase records the end, so whoever reads the trail finds the plan that ended before the one
   * that began. They are of two transactions, because two events of one have the same instant.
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
   * A period is in force and another payment is confirmed: the money was received and is recorded
   * as such, there is no second period, and somebody has to give it back.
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
    // The level is on the same line: a warning is what somebody is called for.
    assertThat(output.getAll().lines())
        .filteredOn(line -> line.contains("Payment " + payment + " received money that"))
        .singleElement()
        .asString()
        .contains(" WARN ", "somebody has to look at: DUPLICATE_PAYMENT");
  }

  // -------------------------------------------------------------------------------- all or nothing

  /**
   * The failure comes when the period and its event are written, or when everything is: nothing of
   * it stays, and the payment is confirmed the next time that somebody asks.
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
   * The same for a payment that buys nothing: its confirmation and the record of its divergence are
   * one fact, or there would be money to give back that nobody knows about.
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
   * A caller that opened a transaction around the confirmation would hold it while the provider
   * thinks. The tenant transaction would be joined in silence; the gateway is what refuses.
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
   * Somebody holds the payment for longer than the bounded wait: the confirmation gives up as a
   * transient failure, with the plan state released and nothing written.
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

  // --------------------------------------------------------------- purchases, projects, suspension

  /**
   * The owner gives up the Pix for a card while the Pix is being confirmed. Either the period
   * begins and the card is never charged, or the Pix was already given up and its money is a
   * divergence. Never a period and an open charge, never money that nobody knows about.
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

    if (outcomes.contains("ACTIVATED")) {
      assertThat(outcomes).containsExactly("ACTIVATED", "refused");
      assertActivatedOnce("PIX CONFIRMED 4990 2");
    } else {
      assertThat(outcomes).containsExactly("DIVERGENCE_RECORDED", "charged");
      assertThat(PaymentFixture.of(a))
          .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
      assertThat(divergencesOf(pix)).containsExactly("LATE_PAYMENT 4990 BRL");
      assertThat(paidPeriods()).isEmpty();
    }
  }

  /**
   * The provider already said that the Pix was paid, and the owner gives it up for a card before
   * the confirmation gets to write anything. What is true under the lock wins: the money is late.
   */
  @Test
  void aPixGivenUpAfterTheProviderAnsweredIsLateMoney() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAsked(reference -> {
      ChargeObservation paid = provider.simulated(reference);
      buy(PaymentMethod.CREDIT_CARD);
      return paid;
    });

    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
    assertThat(divergencesOf(pix)).containsExactly("LATE_PAYMENT 4990 BRL");
    assertThat(paidPeriods()).isEmpty();
  }

  /** The purchase waits for the confirmation, and sees the period that it left. */
  @Test
  void aPurchaseThatWaitedForTheConfirmationIsRefused() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);

    assertThatThrownBy(() -> afterWaitingForTheConfirmationOf(pix, () -> buy(PaymentMethod.PIX)))
        .hasCauseInstanceOf(PaidPlanInForceException.class);

    assertActivatedOnce("PIX CONFIRMED 4990 2");
  }

  /** A project asked for at the limit of FREE, while the PRO is being activated, is created. */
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
   * The answer to a purchase is stored by a transaction that locks the payment and not the plan
   * state. A confirmation that arrives meanwhile waits for it, and decides on what it wrote.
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
   * The answer to the creation was lost and the reference of the charge arrived in another way: the
   * payment is still CREATED when it is confirmed, and its history does not skip a step.
   */
  @Test
  void aPaymentThatWasNeverHeardAboutIsProcessingBeforeItIsConfirmed() throws SQLException {
    PaymentId payment = createdWithItsReference(PaymentMethod.CREDIT_CARD);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertThat(historyOf(payment)).containsExactly("CREATED", "PROCESSING", "CONFIRMED");
    assertThat(paidPeriods()).containsExactly(payment.toString());
  }

  /** The organization is at the limit of FREE: refused before the confirmation, served after it. */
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

  /** What was paid for is delivered, and the suspension, which is about something else, stays. */
  @Test
  void aSuspendedOrganizationGetsItsPeriodAndStaysSuspended() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    TenantAccessScenario.suspend(a);

    assertThat(confirm(payment)).isEqualTo(ConfirmationOutcome.ACTIVATED);

    assertActivatedOnce("PIX CONFIRMED 4990 2");
    assertThat(PaymentFixture.texts("select status from public.tenants where id = ?", a.value()))
        .containsExactly("SUSPENDED");
  }

  // ----------------------------------------------------------------------------------- other money

  /** The Pix was given up here, for a card that was refused, and then it was paid. */
  @Test
  void aLatePaymentIsRecordedOnceAndActivatesNothing() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);

    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(confirm(pix)).isEqualTo(ConfirmationOutcome.UNCHANGED);

    assertThat(statusOf(pix)).containsExactly("CANCELED");
    assertThat(divergencesOf(pix)).containsExactly("LATE_PAYMENT 4990 BRL");
    assertThat(trail()).containsOnlyOnce(DIVERGENT).doesNotContain(CONFIRMED, ACTIVATED);
    assertThat(paidPeriods()).isEmpty();
  }

  /** Two confirmations that see the same late money are one divergence and one event. */
  @RepeatedTest(3)
  void eightConfirmationsOfTheSameLateMoneyAreOneDivergence() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);

    List<ConfirmationOutcome> outcomes = simultaneously(8, i -> confirm(pix));

    assertThat(outcomes).containsOnlyOnce(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(divergencesOf(pix)).hasSize(1);
    assertThat(trail()).containsOnlyOnce(DIVERGENT);
  }

  /** The price is ours. A provider that shows another one confirms nothing. */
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

  /** The provider shows the charge as another payment's. Nobody knows whose money it is. */
  @Test
  void moneyOfAnotherPaymentChangesNothing() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(
            new ReceivedMoney(PaymentId.generate(), reference, Money.brl(4990))));

    assertThatThrownBy(() -> confirm(payment)).isInstanceOf(IllegalArgumentException.class);

    assertNothingWasDecided();
  }

  // -------------------------------------------------------------------------------------- no money

  /** Each answer without money, all the way to the row, its history and the trail. */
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

  /** Expired here only because the provider closed the charge; the organization can buy again. */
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

  // ------------------------------------------------------------------------------------- isolation

  /** The payment of B, asked about in the context of A, does not exist, and nobody is asked. */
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

  /** Two organizations pay at the same time: neither waits for the other, and each gets its own. */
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
              // Only possible if each of them holds its locks while the other holds its own.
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

  // ------------------------------------------------------------------------------- the provider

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
        // As in production, where no gateway is reached without this one around it.
        Optional.of(new ObservedPaymentGateway(provider, new SimpleMeterRegistry())),
        planState,
        activating,
        trail);
  }

  /**
   * Runs {@code request} while the confirmation of {@code payment} is stopped just before its
   * period begins, and lets the confirmation go on only when PostgreSQL says that the request is
   * waiting for the plan state. So the request always decides after it, never by luck.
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

  /** A payment whose reference is known and that no answer has moved from its creation. */
  private PaymentId createdWithItsReference(PaymentMethod method) {
    Payment created =
        Payment.create(
            a,
            owner.context().identityId(),
            new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
            method,
            Optional.empty());
    ProviderReference reference = provider.requestCharge(created).chargeReference().orElseThrow();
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

  /** Nobody in particular: whoever triggers a confirmation is not its author. */
  private static ConfirmPaymentCommand command(TenantId tenant, PaymentId payment) {
    return new ConfirmPaymentCommand(
        new TenantContext(tenant, new IdentityId(UUID.randomUUID())), payment);
  }

  private PaymentId buy(PaymentMethod method) {
    return buy(owner, method);
  }

  private PaymentId buy(TenantAccess buyer, PaymentMethod method) {
    return create
        .execute(
            new CreatePaymentCommand(buyer, "compra-" + UUID.randomUUID(), PaidPlan.PRO, method))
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

  // ------------------------------------------------------------------------------- reading back

  /** One payment confirmed, one period, one event of each, and nothing to give back. */
  private void assertActivatedOnce(String payment) throws SQLException {
    assertThat(PaymentFixture.of(a)).containsExactly(payment);
    assertThat(paidPeriods()).hasSize(1);
    assertThat(trail()).hasSize(3).containsOnlyOnce(CONFIRMED).containsOnlyOnce(ACTIVATED);
    assertThat(
            PaymentFixture.texts(
                "select reason from public.payment_divergences where tenant_id = ?", a.value()))
        .isEmpty();
  }

  /** As the purchase left it: the Pix waits for its payer and the plan is FREE. */
  private void assertNothingWasDecided() throws SQLException {
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(paidPeriods()).isEmpty();
    assertThat(trail()).hasSize(1).allMatch(event -> event.startsWith("payment.created"));
  }

  /** The payments of the PRO periods of A. */
  private List<String> paidPeriods() throws SQLException {
    return PaymentFixture.texts(
        "select payment_id from public.subscriptions where tenant_id = ? and plan_code = 'PRO'",
        a.value());
  }

  private static List<String> statusOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts("select status from public.payments where id = ?", payment.value());
  }

  /** Every status that the payment had, as the database itself recorded them. */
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

  /** What was recorded in A about payments and plans, and who did it. */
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

  /** A reading inside the provider's answer, where nothing checked can be thrown. */
  private List<String> read(String sql) {
    try {
      return PaymentFixture.texts(sql, a.value());
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  /** The thirty minutes of the Pix are over, without waiting for them. */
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
