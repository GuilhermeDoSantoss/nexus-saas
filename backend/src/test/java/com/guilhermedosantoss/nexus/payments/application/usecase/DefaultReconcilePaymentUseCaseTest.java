package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultSystemTenantAccess;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.LocatedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.TakenCheck;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * One turn of the reconciliation (PAY-06) with recording stand-ins: that the next check is written
 * down and committed before the provider is asked, and when there is no next one. That only one of
 * two workers takes a check is proven against PostgreSQL in {@code
 * PaymentReconciliationIntegrationTest}.
 */
class DefaultReconcilePaymentUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final PaymentId PAYMENT = PaymentId.generate();
  private static final DuePayment DUE = new DuePayment(TENANT, PAYMENT);
  private static final Instant CREATED_AT = Instant.parse("2026-12-29T12:00:00Z");
  private static final Instant DEADLINE = CREATED_AT.plus(Duration.ofMinutes(30));
  private static final Instant LAST_LOOK = DEADLINE.plus(Duration.ofHours(24));

  private final List<String> events = new ArrayList<>();
  private StoredPayment stored;
  private Optional<Instant> taken = Optional.of(CREATED_AT.plusSeconds(60));
  private Optional<LocatedCharge> located = Optional.empty();
  private Supplier<ConfirmationOutcome> answer = () -> ConfirmationOutcome.UNCHANGED;
  private Optional<RuntimeException> failureToRead = Optional.empty();
  private Optional<RuntimeException> failureToPutOff = Optional.empty();

  private final ReconcilePaymentUseCase reconcile =
      new DefaultReconcilePaymentUseCase(
          new DefaultSystemTenantAccess(),
          new RecordingRunner(),
          new RecordingQueue(),
          storeWithThePayment(),
          command -> {
            assertThat(events).last().as("no transaction is open").isEqualTo("commit");
            assertThat(command.paymentId()).isEqualTo(PAYMENT);
            assertThat(command.context()).isEqualTo(new TenantContext(TENANT, Optional.empty()));
            events.add(
                command.located().map(charge -> "ask about " + charge.value()).orElse("ask"));
            return answer.get();
          });

  @Test
  void theNextCheckIsWrittenDownBeforeAsking() {
    given(PaymentStatus.AWAITING_PAYMENT);

    assertThat(reconcile.execute(DUE)).contains(ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .containsExactly(
            "begin", "take", "find", "next check at 2026-12-29T12:02:00Z", "commit", "ask");
  }

  /** The check was committed, so nobody has to repair anything after a failure. */
  @Test
  void aFailureReachesTheCallerWithTheNextCheckAlreadyWritten() {
    given(PaymentStatus.AWAITING_PAYMENT);
    IllegalArgumentException failure = new IllegalArgumentException("synthetic failure");
    answer =
        () -> {
          throw failure;
        };

    assertThatThrownBy(() -> reconcile.execute(DUE)).isSameAs(failure);

    assertThat(events).endsWith("next check at 2026-12-29T12:02:00Z", "commit", "ask");
  }

  /** Nothing was written down, and the payment would come first in every round. */
  @Test
  void aPaymentThatCannotBeReadIsPutOffAndNotAskedAbout() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    failureToRead = Optional.of(failure);

    assertThatThrownBy(() -> reconcile.execute(DUE)).isSameAs(failure).hasNoSuppressedExceptions();

    assertThat(events)
        .containsExactly("begin", "take", "find", "begin", "put off for PT1M", "commit");
  }

  /** The first failure says what happened; the second one alone would hide it. */
  @Test
  void theFirstFailureIsTheOneReportedWhenNothingCanBeWritten() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    IllegalStateException another = new IllegalStateException("another synthetic failure");
    failureToRead = Optional.of(failure);
    failureToPutOff = Optional.of(another);

    assertThatThrownBy(() -> reconcile.execute(DUE))
        .isSameAs(failure)
        .hasSuppressedException(another);
  }

  @Test
  void aCheckThatAnotherWorkerTookIsLeftToIt() {
    given(PaymentStatus.AWAITING_PAYMENT);
    taken = Optional.empty();

    assertThat(reconcile.execute(DUE)).isEmpty();

    assertThat(events).containsExactly("begin", "take", "commit");
  }

  /** It was confirmed since it was found, by whatever else asks the provider. */
  @Test
  void aPaymentWithNothingElseToFindOutIsNotAskedAbout() {
    given(PaymentStatus.CONFIRMED);

    assertThat(reconcile.execute(DUE)).isEmpty();

    assertThat(events).containsExactly("begin", "take", "find", "no next check", "commit");
  }

  /** Whatever the answer is, it is the last thing that anybody wanted to know. */
  @ParameterizedTest
  @EnumSource(
      value = ConfirmationOutcome.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = "NOT_KNOWN")
  void theLastLookEndsWithAnAnswer(ConfirmationOutcome answered) {
    given(PaymentStatus.EXPIRED);
    taken = Optional.of(LAST_LOOK);
    answer = () -> answered;

    assertThat(reconcile.execute(DUE)).contains(answered);

    assertThat(events)
        .containsExactly(
            "begin",
            "take",
            "find",
            "next check at 2026-12-31T13:00:00Z",
            "commit",
            "ask",
            "begin",
            "finish unless changed since 2026-12-31T13:00:00Z",
            "commit");
  }

  /** Money may still be there, unseen. */
  @Test
  void theLastLookIsRepeatedUntilItIsAnswered() {
    given(PaymentStatus.EXPIRED);
    taken = Optional.of(LAST_LOOK);
    answer = () -> ConfirmationOutcome.NOT_KNOWN;

    assertThat(reconcile.execute(DUE)).contains(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).endsWith("next check at 2026-12-31T13:00:00Z", "commit", "ask");
  }

  /** What a person found goes along with the question, and the wait starts again from then. */
  @Test
  void theChargeThatAPersonLocatedIsTheOneToAskAbout() {
    given(PaymentStatus.CANCELED, Optional.empty());
    Instant said = CREATED_AT.plus(Duration.ofDays(9));
    located = Optional.of(new LocatedCharge(new ProviderReference("LOCATED-1"), said));
    taken = Optional.of(said.plusSeconds(120));

    assertThat(reconcile.execute(DUE)).contains(ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .containsExactly(
            "begin",
            "take",
            "find",
            "next check at " + said.plusSeconds(240),
            "commit",
            "ask about LOCATED-1");
  }

  private void given(PaymentStatus status) {
    given(status, Optional.of(new ProviderReference("CHARGE-1")));
  }

  private void given(PaymentStatus status, Optional<ProviderReference> reference) {
    Payment payment =
        Payment.stored(
            TENANT,
            PAYMENT,
            new IdentityId(UUID.randomUUID()),
            new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
            PaymentMethod.PIX,
            status,
            Optional.of(DEADLINE),
            reference,
            status == PaymentStatus.CONFIRMED ? Optional.of(CREATED_AT) : Optional.empty());
    stored =
        new StoredPayment(
            payment,
            PaymentProvider.SIMULATED,
            PurchaseFingerprint.of(PaidPlan.PRO, PaymentMethod.PIX),
            Optional.empty(),
            0,
            CREATED_AT,
            // When it last changed says nothing about how long it has existed.
            CREATED_AT.plusSeconds(45));
  }

  /** Answers the payment to {@code find} and fails on every other method. */
  private PaymentStore storeWithThePayment() {
    return (PaymentStore)
        Proxy.newProxyInstance(
            PaymentStore.class.getClassLoader(),
            new Class<?>[] {PaymentStore.class},
            (proxy, method, arguments) -> {
              if (!method.getName().equals("find")) {
                throw new AssertionError("Taking a check never calls " + method.getName());
              }
              assertThat(arguments).containsExactly(TENANT, PAYMENT);
              events.add("find");
              failureToRead.ifPresent(failure -> {
                throw failure;
              });
              return Optional.of(stored);
            });
  }

  private final class RecordingQueue implements PaymentCheckQueue {

    @Override
    public Optional<TakenCheck> take(TenantId tenantId, PaymentId paymentId) {
      theOneThatIsDue(tenantId, paymentId);
      events.add("take");
      return taken.map(at -> new TakenCheck(at, located));
    }

    @Override
    public void schedule(
        TenantId tenantId, PaymentId paymentId, Instant takenAt, Optional<Instant> next) {
      theOneThatIsDue(tenantId, paymentId);
      assertThat(takenAt).isEqualTo(taken.orElseThrow());
      events.add(next.map(instant -> "next check at " + instant).orElse("no next check"));
    }

    @Override
    public void putOff(TenantId tenantId, PaymentId paymentId, Duration pause) {
      theOneThatIsDue(tenantId, paymentId);
      failureToPutOff.ifPresent(failure -> {
        throw failure;
      });
      events.add("put off for " + pause);
    }

    @Override
    public void finish(TenantId tenantId, PaymentId paymentId, Instant scheduled) {
      theOneThatIsDue(tenantId, paymentId);
      events.add("finish unless changed since " + scheduled);
    }

    @Override
    public List<DuePayment> due(int limit) {
      throw new AssertionError("The payment was already found");
    }

    @Override
    public void bringForward(TenantId tenantId, PaymentId paymentId, Duration pause) {
      throw new AssertionError("Nobody is waiting here");
    }

    private void theOneThatIsDue(TenantId tenantId, PaymentId paymentId) {
      assertThat(new DuePayment(tenantId, paymentId)).isEqualTo(DUE);
    }
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context.tenantId()).isEqualTo(TENANT);
      assertThat(context.identity()).as("nobody is behind this work").isEmpty();
      events.add("begin");
      T result = work.get();
      events.add("commit");
      return result;
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("Taking a check writes");
    }
  }
}
