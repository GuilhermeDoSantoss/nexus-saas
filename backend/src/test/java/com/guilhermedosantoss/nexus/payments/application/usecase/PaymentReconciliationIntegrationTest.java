package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.await;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.ControlledPaymentGateway;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The reconciliation on PostgreSQL, as the runtime role (PAY-06): who takes a check when several
 * workers want it, what is left behind by one that stops halfway, how a payment without an outcome
 * ends, and what each payment is waiting for afterwards. Everything is real except the provider,
 * which the test controls. The routine that does this by itself is off in this context: each test
 * says when a payment is reconciled.
 *
 * <p>The database is shared with the other tests, whose payments may be due as well. So the tests
 * about the list of what is due look for their own payments in it, never at the whole of it.
 */
@IntegrationTest
class PaymentReconciliationIntegrationTest {

  @Autowired private PermissionGuard guard;
  @Autowired private SystemTenantAccess systemAccess;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private LockProPlanOfferUseCase planOffer;
  @Autowired private IsPaidPlanInForceUseCase paidPlanInForce;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private LockProjectQuotaUseCase planState;
  @Autowired private ActivateSubscriptionUseCase activation;
  @Autowired private PaymentStore store;
  @Autowired private PaymentCheckQueue checks;
  @Autowired private PaymentDivergenceLog divergences;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private final ControlledPaymentGateway provider = new ControlledPaymentGateway();
  private final AtomicInteger asked = new AtomicInteger();

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario plans;
  private CreatePaymentUseCase create;
  private ReconcilePaymentUseCase reconcile;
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
            membershipRole,
            store,
            Optional.of(provider),
            audit);
    reconcile =
        new DefaultReconcilePaymentUseCase(
            systemAccess,
            transactions,
            checks,
            store,
            new DefaultConfirmPaymentUseCase(
                transactions,
                store,
                divergences,
                Optional.of(provider),
                planState,
                activation,
                audit));
    provider.whenAsked(reference -> {
      asked.incrementAndGet();
      return provider.simulated(reference);
    });
    a = plans.organizationOnFree("Reconciliação");
    owner = owner(a);
  }

  // ------------------------------------------------------------------------------ what is due when

  /** By then the request that created it has ended, and the payer may have paid. */
  @Test
  void aPaymentIsBornWithItsFirstCheckAMinuteLater() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);

    assertThat(nextCheck(payment).orElseThrow())
        .isCloseTo(createdAt(payment).plusSeconds(60), within(5, ChronoUnit.SECONDS));
    assertThat(lastCheck(payment)).isEmpty();
    assertThat(checks.due(100)).doesNotContain(due(a, payment));
    assertThat(reconcile.execute(due(a, payment))).as("too early").isEmpty();
    assertThat(asked).hasValue(0);
  }

  /** Of every organization, the longest wait first, and never more than a round can treat. */
  @Test
  void whatIsDueComesInTheOrderOfTheWaitAndWithinALimit() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    IdentityId ownerOfB = owner(b).context().identityId();
    List<DuePayment> expected = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      boolean even = i % 2 == 0;
      TenantId tenant = even ? a : b;
      IdentityId buyer = even ? owner.context().identityId() : ownerOfB;
      PaymentId payment = new PaymentId(PaymentFixture.declined(tenant, buyer));
      // Older than anything that another test, here or elsewhere, may have left.
      update(
          "update public.payment_checks set next_check_at = timestamptz '2000-01-01 UTC'"
              + " + make_interval(secs => ?) where payment_id = ?",
          (double) i,
          payment.value());
      expected.add(due(tenant, payment));
    }
    try {
      assertThat(checks.due(3)).isEqualTo(expected.subList(0, 3));
      assertThat(new DefaultFindDuePaymentsUseCase(checks).execute())
          .isEqualTo(expected.subList(0, 20));
      assertThat(checks.due(1000))
          .as("the function's own limit")
          .isEqualTo(expected.subList(0, 100));
    } finally {
      update(
          "update public.payment_checks set next_check_at = null where next_check_at < timestamptz"
              + " '2001-01-01 UTC'");
    }
  }

  // --------------------------------------------------------------------------------- money comes

  /** Nobody of the organization is there, and it may even be suspended. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aDuePaymentThatWasPaidActivatesProAndIsNotAskedAboutAgain(PaymentMethod method)
      throws SQLException {
    PaymentId payment = buy(method);
    TenantAccessScenario.suspend(a);
    passed(payment, Duration.ofMinutes(1));
    assertThat(checks.due(100)).contains(due(a, payment));

    assertThat(reconcile.execute(due(a, payment))).contains(ConfirmationOutcome.ACTIVATED);

    assertThat(PaymentFixture.of(a)).containsExactly(method + " CONFIRMED 4990 2");
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(events()).contains("payment.confirmed SYSTEM", "subscription.activated SYSTEM");

    isDue(payment);
    assertThat(reconcile.execute(due(a, payment))).isEmpty();
    assertThat(nextCheck(payment)).as("nothing else to find out").isEmpty();
    assertThat(asked).hasValue(1);
  }

  // ------------------------------------------------------------------------------- several workers

  /** Several instances of the application were told the same payment. One of them asks. */
  @RepeatedTest(5)
  void twelveWorkersAreOneQuestion() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(1));

    List<Optional<ConfirmationOutcome>> outcomes =
        simultaneously(12, i -> reconcile.execute(due(a, payment)));

    assertThat(outcomes).filteredOn(Optional::isPresent).hasSize(1);
    assertThat(asked).hasValue(1);
    assertThat(paidPeriods(a)).hasSize(1);
  }

  /** Whoever arrives while the check is being taken goes on, instead of waiting for its end. */
  @Test
  void aCheckBeingTakenIsNotWaitedFor() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(1));
    Instant before = nextCheck(payment).orElseThrow();
    CountDownLatch taken = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService threads = Executors.newSingleThreadExecutor();
    try {
      Future<Optional<Instant>> first =
          threads.submit(() ->
              transactions.execute(
                  owner.context(),
                  () -> {
                    Optional<Instant> mine = checks.take(a, payment);
                    taken.countDown();
                    await(release);
                    return mine;
                  }));
      await(taken);

      assertThat(reconcile.execute(due(a, payment))).isEmpty();
      transactions.run(
          owner.context(), () -> checks.bringForward(a, payment, Duration.ofSeconds(15)));

      release.countDown();
      assertThat(result(first)).isPresent();
    } finally {
      release.countDown();
      threads.shutdownNow();
    }
    assertThat(asked).hasValue(0);
    assertThat(nextCheck(payment)).contains(before);
  }

  /**
   * A worker so slow that the next check came before its answer: both have the same money in hand,
   * and the locks of the confirmation leave one period.
   */
  @Test
  void anAnswerThatArrivesAfterTheNextCheckActivatesNothingTwice() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(1));
    CountDownLatch bothAsked = new CountDownLatch(2);
    CountDownLatch firstAsked = new CountDownLatch(1);
    provider.whenAsked(reference -> {
      firstAsked.countDown();
      bothAsked.countDown();
      await(bothAsked);
      return provider.simulated(reference);
    });
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      Future<Optional<ConfirmationOutcome>> slow =
          threads.submit(() -> reconcile.execute(due(a, payment)));
      await(firstAsked);
      isDue(payment);
      Future<Optional<ConfirmationOutcome>> next =
          threads.submit(() -> reconcile.execute(due(a, payment)));

      assertThat(List.of(result(slow).orElseThrow(), result(next).orElseThrow()))
          .containsExactlyInAnyOrder(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.UNCHANGED);
    } finally {
      threads.shutdownNow();
    }
    assertThat(paidPeriods(a)).hasSize(1);
    assertThat(events()).containsOnlyOnce("payment.confirmed SYSTEM");
  }

  /** It stopped between asking and storing the answer. Nothing has to be released or repaired. */
  @Test
  void aWorkerThatStopsHalfwayOnlyDelaysThePayment() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(5));
    provider.whenAsked(reference -> {
      throw new IllegalStateException("the application stopped here");
    });

    assertThatThrownBy(() -> reconcile.execute(due(a, payment)))
        .hasMessage("the application stopped here");

    assertThat(nextCheck(payment).orElseThrow())
        .as("as long again as it has existed")
        .isCloseTo(Instant.now().plus(Duration.ofMinutes(5)), within(10, ChronoUnit.SECONDS));
    assertThat(checks.due(100))
        .as("it does not get ahead of the others")
        .doesNotContain(due(a, payment));
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");

    provider.whenAsked(provider::simulated);
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment))).contains(ConfirmationOutcome.ACTIVATED);
  }

  /**
   * The payment cannot be read, so its check could not be taken and nothing of it was stored. It
   * still loses its place in the queue: otherwise a few like it would fill every round.
   */
  @Test
  void aPaymentThatCannotBeReadDoesNotStayAheadOfTheOthers() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    isDue(payment);
    PaymentStore unreadable =
        (PaymentStore)
            Proxy.newProxyInstance(
                PaymentStore.class.getClassLoader(),
                new Class<?>[] {PaymentStore.class},
                (proxy, method, arguments) -> {
                  throw new IllegalStateException("the stored payment cannot be read");
                });
    ReconcilePaymentUseCase reconcileUnreadable =
        new DefaultReconcilePaymentUseCase(
            systemAccess,
            transactions,
            checks,
            unreadable,
            command -> {
              throw new AssertionError("Nothing is asked about a payment that cannot be read");
            });

    assertThatThrownBy(() -> reconcileUnreadable.execute(due(a, payment)))
        .hasMessage("the stored payment cannot be read");

    assertThat(nextCheck(payment).orElseThrow())
        .isCloseTo(Instant.now().plus(Duration.ofMinutes(1)), within(10, ChronoUnit.SECONDS));
    assertThat(checks.due(100)).doesNotContain(due(a, payment));
  }

  /** Another worker took it meanwhile, and what that one wrote down stands. */
  @Test
  void puttingOffDoesNotTouchACheckThatIsNoLongerDue() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    Instant scheduled = nextCheck(payment).orElseThrow();

    transactions.run(
        systemAccess.contextOf(a), () -> checks.putOff(a, payment, Duration.ofMinutes(30)));

    assertThat(nextCheck(payment)).contains(scheduled);
  }

  // ------------------------------------------------------------------------------------ no money

  /** Two minutes after the deadline and still unpaid: the organization can buy again. */
  @Test
  void aPixThatNobodyPaidExpiresAndFreesTheOrganization() throws SQLException {
    provider.whenAsked(reference -> new ChargeObservation.Pending());
    PaymentId pix = buy(PaymentMethod.PIX);

    passed(pix, Duration.ofMinutes(31));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.UNCHANGED);
    assertThat(nextCheck(pix).orElseThrow())
        .as("exactly when it can be given as unpaid")
        .isEqualTo(deadline(pix).plus(Duration.ofMinutes(2)));

    passed(pix, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(historyOf(pix)).containsExactly("CREATED", "AWAITING_PAYMENT", "EXPIRED");
    assertThat(events()).contains("payment.expired SYSTEM");
    buy(PaymentMethod.CREDIT_CARD);
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX EXPIRED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
  }

  /** The code to pay was in the answer that was lost: the clock is enough, and nobody is asked. */
  @Test
  void aPixWhoseAnswerWasLostExpiresByTheClock() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId pix = buy(PaymentMethod.PIX);

    passed(pix, Duration.ofMinutes(5));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.NOT_KNOWN);
    passed(pix, Duration.ofMinutes(27));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(historyOf(pix)).containsExactly("CREATED", "PROCESSING", "EXPIRED");
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).isEmpty();
    assertThat(nextCheck(pix)).as("nobody can be asked about it").isEmpty();
    assertThat(asked).hasValue(0);
  }

  /** It may have been charged. It is asked about for ever and closed by nobody but a person. */
  @Test
  void aCardWhoseAnswerWasLostIsNeverClosedByTime() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    passed(card, Duration.ofDays(30));

    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.NOT_KNOWN);

    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
    assertThat(nextCheck(card).orElseThrow())
        .isCloseTo(Instant.now().plus(Duration.ofHours(1)), within(10, ChronoUnit.SECONDS));
  }

  // ---------------------------------------------------------------------------------- late money

  /** Given up here for a card that was refused, and paid afterwards: somebody has to hear of it. */
  @Test
  void aPixPaidAfterItWasGivenUpIsFoundAndActivatesNothing() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    passed(pix, Duration.ofMinutes(10));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD DECLINED 4990 1");
    assertThat(
            PaymentFixture.texts(
                "select reason from public.payment_divergences where payment_id = ?", pix.value()))
        .containsExactly("LATE_PAYMENT");
    assertThat(paidPeriods(a)).isEmpty();
  }

  /** One day after the deadline, and only after an answer. */
  @Test
  void theWatchOverAnUnpaidPixEndsWithItsLastAnswer() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    provider.whenAsked(reference -> new ChargeObservation.Unknown());
    passed(pix, Duration.ofMinutes(30).plusHours(24));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.NOT_KNOWN);
    assertThat(nextCheck(pix)).as("money could be there, unseen").isPresent();

    provider.whenAsked(reference -> new ChargeObservation.Canceled());
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.UNCHANGED);
    assertThat(nextCheck(pix)).isEmpty();
  }

  // ------------------------------------------------------------------------------ somebody waits

  /** However often it is read, the provider is asked at most once in every pause. */
  @Test
  void somebodyWaitingBringsTheNextCheckForwardAndNeverPostponesIt() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);

    bringForward(payment);
    assertThat(nextCheck(payment).orElseThrow())
        .as("never asked about yet: now")
        .isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));

    provider.whenAsked(reference -> new ChargeObservation.Pending());
    assertThat(reconcile.execute(due(a, payment))).contains(ConfirmationOutcome.UNCHANGED);
    Instant justAsked = lastCheck(payment).orElseThrow();
    assertThat(nextCheck(payment)).contains(justAsked.plusSeconds(60));
    for (int i = 0; i < 3; i++) {
      bringForward(payment);
      assertThat(nextCheck(payment)).contains(justAsked.plusSeconds(15));
    }

    isDue(payment);
    Instant already = nextCheck(payment).orElseThrow();
    bringForward(payment);
    assertThat(nextCheck(payment)).as("it was already due").contains(already);

    update(
        "update public.payment_checks set next_check_at = null where payment_id = ?",
        payment.value());
    bringForward(payment);
    assertThat(nextCheck(payment)).as("nothing else to find out").isEmpty();
  }

  // ------------------------------------------------------------------------------------- isolation

  /** Two identifiers that do not belong together, as if the list had been tampered with. */
  @Test
  void aCheckIsOnlyTakenInTheOrganizationOfItsPayment() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    PaymentId ofB = buy(owner(b), PaymentMethod.PIX);
    passed(ofB, Duration.ofMinutes(1));
    Instant before = nextCheck(ofB).orElseThrow();

    assertThat(reconcile.execute(due(a, ofB))).isEmpty();
    transactions.run(owner.context(), () -> checks.finish(a, ofB));
    transactions.run(owner.context(), () -> checks.bringForward(a, ofB, Duration.ZERO));

    assertThat(nextCheck(ofB)).contains(before);
    assertThat(asked).hasValue(0);
    // Outside a transaction of that organization there is no question at all.
    assertThatThrownBy(() -> checks.take(b, ofB))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.execute(owner.context(), () -> checks.take(b, ofB)))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  // ---------------------------------------------------------------------------------- the scenario

  private static DuePayment due(TenantId tenant, PaymentId payment) {
    return new DuePayment(tenant, payment);
  }

  private void bringForward(PaymentId payment) {
    transactions.run(
        new TenantContext(a, Optional.empty()),
        () -> checks.bringForward(a, payment, DefaultGetPaymentUseCase.PAUSE));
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

  /**
   * Time passes for the payment, which is due afterwards. The triggers are off for this one change:
   * they refuse, with reason, to move the dates of a payment.
   */
  private static void passed(PaymentId payment, Duration time) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      try (var statement = superuser.createStatement()) {
        statement.execute("set session_replication_role = replica");
      }
      try (PreparedStatement statement =
          superuser.prepareStatement(
              "update public.payments set created_at = created_at - make_interval(secs => ?),"
                  + " expires_at = expires_at - make_interval(secs => ?) where id = ?")) {
        statement.setDouble(1, time.toSeconds());
        statement.setDouble(2, time.toSeconds());
        statement.setObject(3, payment.value());
        assertThat(statement.executeUpdate()).isEqualTo(1);
      }
    }
    isDue(payment);
  }

  /** Due for so long that it comes before anything that another test left behind. */
  private static void isDue(PaymentId payment) throws SQLException {
    update(
        "update public.payment_checks set next_check_at = timestamptz '2001-01-01 UTC'"
            + " where payment_id = ?",
        payment.value());
  }

  private static void update(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isPositive();
    }
  }

  // ------------------------------------------------------------------------------- reading back

  private static Optional<Instant> nextCheck(PaymentId payment) throws SQLException {
    return instant("select next_check_at from public.payment_checks where payment_id = ?", payment);
  }

  private static Optional<Instant> lastCheck(PaymentId payment) throws SQLException {
    return instant("select checked_at from public.payment_checks where payment_id = ?", payment);
  }

  private static Instant createdAt(PaymentId payment) throws SQLException {
    return instant("select created_at from public.payments where id = ?", payment).orElseThrow();
  }

  private static Instant deadline(PaymentId payment) throws SQLException {
    return instant("select expires_at from public.payments where id = ?", payment).orElseThrow();
  }

  private static Optional<Instant> instant(String sql, PaymentId payment) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      statement.setObject(1, payment.value());
      try (var rows = statement.executeQuery()) {
        assertThat(rows.next()).isTrue();
        return Optional.ofNullable(rows.getObject(1, OffsetDateTime.class))
            .map(OffsetDateTime::toInstant);
      }
    }
  }

  private static List<String> historyOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select to_status from public.payment_status_changes where payment_id = ? order by version",
        payment.value());
  }

  /** The payments of the PRO periods of {@code tenant}. */
  private static List<String> paidPeriods(TenantId tenant) throws SQLException {
    return PaymentFixture.texts(
        "select payment_id from public.subscriptions where tenant_id = ? and plan_code = 'PRO'",
        tenant.value());
  }

  /** What was recorded in A about payments and plans, and by whom. */
  private List<String> events() throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', action, actor_kind) from public.audit_events"
            + " where tenant_id = ? and resource_type in ('payment', 'subscription')"
            + " order by occurred_at, action",
        a.value());
  }
}
