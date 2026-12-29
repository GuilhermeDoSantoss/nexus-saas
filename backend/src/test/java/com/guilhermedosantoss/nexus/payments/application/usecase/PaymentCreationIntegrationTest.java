package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedPaymentGateway;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Starting a purchase on PostgreSQL, as the runtime role (PAY-03): the real plan lock, membership
 * lock, store and audit trail, with a provider that the test controls. What is proven here is what
 * the unit test cannot: that nothing is held while the provider answers, that simultaneous
 * purchases make one charge, and that a purchase that fails leaves nothing.
 *
 * <p>Every reading of the outcome is the superuser's. The runtime pool of this context has four
 * connections, and one test depends on it being smaller than the purchases it starts.
 */
@IntegrationTest
class PaymentCreationIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);

  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private LockProPlanOfferUseCase planOffer;
  @Autowired private IsPaidPlanInForceUseCase paidPlanInForce;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private PaymentStore store;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private HikariDataSource pool;

  private final ControlledGateway provider = new ControlledGateway();

  private TenantAccessScenario scenario;
  private ProjectQuotaScenario plans;
  private CreatePaymentUseCase create;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private TenantAccess access;

  @BeforeEach
  void anOrganizationOnFree() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    plans = new ProjectQuotaScenario(scenario, startFreePlan);
    create = useCase(audit);
    a = plans.organizationOnFree("Contratação");
    owner = owner(a);
    access = resolver.resolve(owner, a);
  }

  // ------------------------------------------------------------------------- the three steps

  /**
   * At the moment that the provider is called: the payment is already there for everybody, no
   * transaction is open on this thread and the plan state of the organization is not locked.
   */
  @Test
  void theProviderIsCalledWithThePaymentStoredAndNothingLocked() throws SQLException {
    List<String> seen = new ArrayList<>();
    provider.whenAsked(payment -> {
      seen.add(
          "transaction open: " + TransactionSynchronizationManager.isActualTransactionActive());
      seen.addAll(read(() -> PaymentFixture.of(a)));
      // Refused at once if anybody held the row.
      seen.addAll(
          read(() ->
              PaymentFixture.texts(
                  "select 'plan state is free' from public.usage where tenant_id = ?"
                      + " for update nowait",
                  a.value())));
      return provider.simulated(payment);
    });

    PaymentDetails pix = create.execute(command(PaymentMethod.PIX));

    assertThat(seen)
        .containsExactly("transaction open: false", "PIX CREATED 4990 0", "plan state is free");
    assertThat(pix.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(pix.pixCode()).isPresent();
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a)).containsExactly(event("payment.created", pix));
    assertThat(
            PaymentFixture.texts(
                "select provider from public.payments where tenant_id = ?", a.value()))
        .containsExactly("SIMULATED");
  }

  /**
   * More purchases than connections, all waiting for the provider at the same time, and the
   * application still serves everybody else. With one connection held by each, this would not end.
   */
  @Test
  void aSlowProviderHoldsNoConnection() throws Exception {
    int purchases = pool.getMaximumPoolSize() + 2;
    List<TenantAccess> buyers = new ArrayList<>();
    for (int i = 0; i < purchases; i++) {
      TenantId tenant = plans.organizationOnFree("Provedor lento");
      buyers.add(resolver.resolve(owner(tenant), tenant));
    }
    CountDownLatch allWaiting = new CountDownLatch(purchases);
    CountDownLatch answer = new CountDownLatch(1);
    provider.whenAsked(payment -> {
      allWaiting.countDown();
      await(answer);
      return provider.simulated(payment);
    });
    ExecutorService threads = Executors.newFixedThreadPool(purchases);
    try {
      List<Future<PaymentDetails>> pending =
          buyers.stream()
              .map(buyer -> threads.submit(() -> create.execute(command(buyer, PaymentMethod.PIX))))
              .toList();
      await(allWaiting);

      // The same organization goes on working while its own purchase waits.
      createProject.execute(new CreateProjectCommand(buyers.getFirst(), "Enquanto espera", null));

      answer.countDown();
      for (Future<PaymentDetails> purchase : pending) {
        assertThat(result(purchase).status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
      }
    } finally {
      answer.countDown();
      threads.shutdownNow();
    }
  }

  /** Each answer of the provider, all the way to the row, its history and the trail. */
  @ParameterizedTest
  @CsvSource({
    "APPROVED,     PIX,         AWAITING_PAYMENT, 'CREATED,AWAITING_PAYMENT', ",
    "APPROVED,     CREDIT_CARD, PROCESSING,       'CREATED,PROCESSING',       ",
    "DECLINED,     DEBIT_CARD,  DECLINED,         'CREATED,DECLINED',         payment.declined",
    "UNRECOGNIZED, PIX,         PROCESSING,       'CREATED,PROCESSING',       ",
    "TIMEOUT,      CREDIT_CARD, PROCESSING,       'CREATED,PROCESSING',       ",
    "UNAVAILABLE,  PIX,         CANCELED,         'CREATED,CANCELED',         payment.canceled"
  })
  void eachAnswerOfTheProviderIsStored(
      SimulatedScenario answer,
      PaymentMethod method,
      PaymentStatus status,
      String history,
      String finalEvent)
      throws SQLException {
    provider.scenario = answer;

    PaymentDetails payment = create.execute(command(method));

    assertThat(payment.status()).isEqualTo(status);
    assertThat(
            PaymentFixture.texts(
                "select string_agg(to_status, ',' order by version)"
                    + " from public.payment_status_changes where tenant_id = ?",
                a.value()))
        .containsExactly(history);
    assertThat(PaymentFixture.audited(a))
        .isEqualTo(
            finalEvent == null
                ? List.of(event("payment.created", payment))
                : List.of(event("payment.created", payment), event(finalEvent, payment)));
  }

  /**
   * A notification moved the payment while the answer was on its way: the code, which exists only
   * in the answer, is still stored.
   */
  @Test
  void anAnswerOvertakenByANotificationStillBringsItsCode() throws SQLException {
    provider.whenAsked(payment -> {
      ChargeOutcome.AwaitingPayer answer =
          (ChargeOutcome.AwaitingPayer) provider.simulated(payment);
      Payment notified =
          payment
              .identifyAs(answer.reference())
              .orElseThrow()
              .awaitPayer(answer.deadline())
              .orElseThrow();
      transactions.run(
          access.context(),
          () -> assertThat(store.update(notified, Optional.empty(), 0)).isPresent());
      return answer;
    });

    PaymentDetails pix = create.execute(command(PaymentMethod.PIX));

    assertThat(pix.pixCode()).isPresent();
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 2");
  }

  /**
   * Somebody holds the payment for longer than the bounded wait of the database, so the answer
   * cannot be stored. The request does not say that nothing happened, and the payment keeps
   * blocking another charge.
   */
  @Test
  void anAnswerThatCannotBeStoredLeavesThePurchaseBlocked() throws SQLException {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      provider.whenAsked(payment -> {
        lock(holder, "select 1 from public.payments where tenant_id = ? for update");
        return provider.simulated(payment);
      });

      assertThatThrownBy(() -> create.execute(command(PaymentMethod.CREDIT_CARD)))
          .isInstanceOf(ChargeResultNotStoredException.class);
      holder.rollback();
    }

    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CREATED 4990 0");
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(create.execute(command(PaymentMethod.CREDIT_CARD)).resultPending()).isTrue();
    assertThat(provider.charges()).isEqualTo(1);
  }

  // ------------------------------------------------------------------------- one charge at a time

  /** The double click, the retry of a proxy: one key, eight times at once, one charge. */
  @RepeatedTest(3)
  void oneRequestSentEightTimesAtOnceIsOneCharge() throws Exception {
    CreatePaymentCommand same = command(PaymentMethod.PIX);

    List<PaymentDetails> answers = simultaneously(8, i -> create.execute(same));

    assertThat(answers).extracting(PaymentDetails::id).containsOnly(answers.getFirst().id());
    assertThat(provider.charges()).isEqualTo(1);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a)).hasSize(1);
  }

  /** Two tabs, two owners: each has a key of its own, and the organization still pays once. */
  @RepeatedTest(3)
  void eightPurchasesOfTheSameMethodAtOnceAreOneCharge() throws Exception {
    AuthenticatedIdentity second = owner(a);
    List<TenantAccess> owners = List.of(access, resolver.resolve(second, a));

    List<PaymentDetails> answers =
        simultaneously(
            8, i -> create.execute(command(owners.get(i % 2), PaymentMethod.CREDIT_CARD)));

    assertThat(answers).extracting(PaymentDetails::id).containsOnly(answers.getFirst().id());
    assertThat(provider.charges()).isEqualTo(1);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
  }

  /**
   * Two methods at once can legitimately end as two charges, one given up for the other. What never
   * happens is two that can still be paid, or a charge asked for without its payment.
   */
  @RepeatedTest(5)
  void twoMethodsAtOnceNeverLeaveTwoOpenCharges() throws Exception {
    List<String> outcomes =
        simultaneously(
            8,
            i -> {
              try {
                create.execute(command(i % 2 == 0 ? PaymentMethod.PIX : PaymentMethod.CREDIT_CARD));
                return "answered";
              } catch (PaymentInProgressException refused) {
                return "in progress";
              }
            });

    assertThat(outcomes).contains("answered");
    List<String> payments = PaymentFixture.of(a);
    assertThat(payments).hasSize(provider.charges());
    assertThat(payments)
        .filteredOn(payment -> !payment.contains("CANCELED"))
        .hasSize(1)
        .allMatch(payment ->
            payment.startsWith("PIX AWAITING_PAYMENT")
                || payment.startsWith("CREDIT_CARD PROCESSING"));
  }

  /** The other organization is not made to wait, and its charge is its own. */
  @Test
  void twoOrganizationsBuyAtTheSameTime() throws Exception {
    TenantId b = plans.organizationOnFree("Outra compradora");
    TenantAccess ownerOfB = resolver.resolve(owner(b), b);

    List<PaymentDetails> answers =
        simultaneously(
            2, i -> create.execute(command(i == 0 ? access : ownerOfB, PaymentMethod.PIX)));

    assertThat(answers).extracting(PaymentDetails::id).doesNotHaveDuplicates();
    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(PaymentFixture.of(b)).hasSize(1);
  }

  // ---------------------------------------------------------------------------- nothing is left

  /**
   * The confirmation of an earlier payment, which locks the plan state first as the purchase does,
   * is committed while the purchase waits: it is seen, and nobody is charged for a second period.
   */
  @Test
  void aPurchaseThatWaitedForAConfirmationSeesTheNewPeriod() throws Exception {
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection confirmation = PostgresTestDatabase.shared().connectAsSuperuser()) {
      confirmation.setAutoCommit(false);
      lock(confirmation, "select 1 from public.usage where tenant_id = ? for update");
      Future<PaymentDetails> purchase =
          thread.submit(() -> create.execute(command(PaymentMethod.PIX)));
      awaitLockWaiter();
      try (PreparedStatement period =
          confirmation.prepareStatement(
              "insert into public.subscriptions (tenant_id, id, plan_code, status, starts_at,"
                  + " ends_at) values (?, gen_random_uuid(), 'PRO', 'ACTIVE', now(),"
                  + " now() + interval '30 days')")) {
        period.setObject(1, a.value());
        period.executeUpdate();
      }
      confirmation.commit();

      assertThatThrownBy(() -> result(purchase)).hasCauseInstanceOf(PaidPlanInForceException.class);
    } finally {
      thread.shutdownNow();
    }
    assertNothingHappened();
  }

  /** The Pix that would have given way is still there: the refusal undoes the whole step. */
  @Test
  void aRefusedPurchaseKeepsThePixThatItWouldHaveGivenUp() throws SQLException {
    create.execute(command(PaymentMethod.PIX));
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));

    assertThatThrownBy(() -> create.execute(command(PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaidPlanInForceException.class);

    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(PaymentFixture.audited(a)).hasSize(1);
    assertThat(provider.charges()).isEqualTo(1);
  }

  /** Resolved as OWNER, and no longer one when the purchase is stored. */
  @Test
  void whoLostTheRoleMeanwhileBuysNothing() throws SQLException {
    owner(a);
    TenantAccessScenario.changeRole(a, owner.identityId(), "ADMIN");
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);

    TenantAccessScenario.revoke(a, owner.identityId());
    assertThatThrownBy(() -> create.execute(command(PaymentMethod.PIX)))
        .isInstanceOf(TenantNotFoundException.class);
    assertNothingHappened();
  }

  /** The trail and the payment are stored together or not at all, and nobody is charged. */
  @Test
  void aFailingAuditLeavesNoPaymentAndARetryWorks() throws SQLException {
    CreatePaymentCommand command = command(PaymentMethod.PIX);
    CreatePaymentUseCase failing =
        useCase(record -> {
          audit.execute(record);
          throw new IllegalStateException("audit failure injected after the insert");
        });

    assertThatThrownBy(() -> failing.execute(command)).isInstanceOf(IllegalStateException.class);
    assertNothingHappened();

    assertThat(create.execute(command).status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  // ------------------------------------------------------------------------------- the provider

  /** The simulated provider, with whatever the test does while it answers. */
  private static final class ControlledGateway implements PaymentGateway {

    private final AtomicInteger charges = new AtomicInteger();
    private volatile SimulatedScenario scenario = SimulatedScenario.APPROVED;
    private volatile Function<Payment, ChargeOutcome> answer = this::simulated;

    void whenAsked(Function<Payment, ChargeOutcome> answer) {
      this.answer = answer;
    }

    ChargeOutcome simulated(Payment payment) {
      return new SimulatedPaymentGateway(scenario, Clock.systemUTC()).requestCharge(payment);
    }

    int charges() {
      return charges.get();
    }

    @Override
    public PaymentProvider provider() {
      return PaymentProvider.SIMULATED;
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment) {
      charges.incrementAndGet();
      return answer.apply(payment);
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("Starting a purchase never asks what happened to a charge");
    }
  }

  private CreatePaymentUseCase useCase(RecordAuditEventUseCase trail) {
    return new DefaultCreatePaymentUseCase(
        guard,
        transactions,
        planOffer,
        paidPlanInForce,
        membershipRole,
        store,
        Optional.of(provider),
        trail);
  }

  private CreatePaymentCommand command(PaymentMethod method) {
    return command(access, method);
  }

  private static CreatePaymentCommand command(TenantAccess buyer, PaymentMethod method) {
    return new CreatePaymentCommand(buyer, "compra-" + UUID.randomUUID(), PaidPlan.PRO, method);
  }

  private AuthenticatedIdentity owner(TenantId tenant) {
    String subject = "compradora-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private String event(String action, PaymentDetails payment) {
    PaymentId id = payment.id();
    return action + " " + id + " " + owner.identityId();
  }

  private void assertNothingHappened() throws SQLException {
    assertThat(provider.charges()).isZero();
    assertThat(PaymentFixture.of(a)).isEmpty();
    assertThat(PaymentFixture.audited(a)).isEmpty();
  }

  // -------------------------------------------------------------------------------- concurrency

  private void lock(Connection connection, String query) {
    try (PreparedStatement statement = connection.prepareStatement(query)) {
      statement.setObject(1, a.value());
      statement.executeQuery().close();
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  /** PostgreSQL itself says that the purchase is waiting: no sleep decides anything. */
  private static void awaitLockWaiter() throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (PaymentFixture.texts(
            "select 'waiting' from pg_stat_activity where wait_event_type = 'Lock'"
                + " and query like '%from public.usage%for update%'")
        .isEmpty()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The purchase never waited for the plan state");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private static <T> List<T> simultaneously(int times, Function<Integer, T> work) throws Exception {
    ExecutorService threads = Executors.newFixedThreadPool(times);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<T>> pending =
          IntStream.range(0, times)
              .mapToObj(i ->
                  threads.submit(() -> {
                    await(start);
                    return work.apply(i);
                  }))
              .toList();
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> one : pending) {
        results.add(result(one));
      }
      return results;
    } finally {
      threads.shutdownNow();
    }
  }

  private static <T> T result(Future<T> future) throws Exception {
    return future.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)) {
        throw new AssertionError("Nothing happened within the limit");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  /** A reading of the test inside the provider's answer, where nothing checked can be thrown. */
  private static <T> T read(Callable<T> reading) {
    try {
      return reading.call();
    } catch (Exception failure) {
      throw new AssertionError(failure);
    }
  }
}
