package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultSystemTenantAccess;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges.AnnouncedCharge;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Uma vez da reconciliação (PAY-06) com dublês que registram o que fazem: que a próxima consulta é
 * gravada e confirmada antes de o provedor ser consultado, e quando não há próxima. Que só um de
 * dois trabalhadores toma uma consulta é provado no PostgreSQL em {@code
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
  private List<AnnouncedCharge> announced = List.of();
  private Supplier<ConfirmationOutcome> answer = () -> ConfirmationOutcome.UNCHANGED;
  private final Map<ProviderReference, ConfirmationOutcome> answersAboutTheAnnounced =
      new HashMap<>();
  private final Map<ProviderReference, RuntimeException> failuresAboutTheAnnounced =
      new HashMap<>();
  private Optional<RuntimeException> failureToRead = Optional.empty();
  private Optional<RuntimeException> failureToPutOff = Optional.empty();

  private final ReconcilePaymentUseCase reconcile =
      new DefaultReconcilePaymentUseCase(
          new DefaultSystemTenantAccess(),
          new RecordingRunner(),
          new RecordingQueue(),
          new RecordingAnnouncements(),
          storeWithThePayment(),
          command -> {
            assertThat(events.lastIndexOf("commit"))
                .as("no transaction is open")
                .isGreaterThan(events.lastIndexOf("begin"));
            assertThat(command.paymentId()).isEqualTo(PAYMENT);
            assertThat(command.context()).isEqualTo(new TenantContext(TENANT, Optional.empty()));
            if (command.notified().isPresent()) {
              assertThat(command.located()).isEmpty();
              events.add("ask about the announced " + command.notified().get().value());
              if (failuresAboutTheAnnounced.containsKey(command.notified().get())) {
                throw failuresAboutTheAnnounced.get(command.notified().get());
              }
              return answersAboutTheAnnounced.getOrDefault(
                  command.notified().get(), ConfirmationOutcome.UNCHANGED);
            }
            events.add(
                command.located().map(charge -> "ask about " + charge.value()).orElse("ask")
                    + (command.mayHaveAnotherCharge() ? ", which may have another charge" : ""));
            return answer.get();
          });

  @Test
  void theNextCheckIsWrittenDownBeforeAsking() {
    given(PaymentStatus.AWAITING_PAYMENT);

    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .containsExactly(
            "begin", "take", "find", "next check at 2026-12-29T12:02:00Z", "commit", "ask");
  }

  /**
   * A consulta já tinha sido confirmada no banco, então ninguém precisa consertar nada depois da
   * falha.
   */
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

  /** Nada foi gravado, e o pagamento viria em primeiro lugar em toda rodada. */
  @Test
  void aPaymentThatCannotBeReadIsPutOffAndNotAskedAbout() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    failureToRead = Optional.of(failure);

    assertThatThrownBy(() -> reconcile.execute(DUE)).isSameAs(failure).hasNoSuppressedExceptions();

    assertThat(events)
        .containsExactly("begin", "take", "find", "begin", "put off for PT1M", "commit");
  }

  /** A primeira falha diz o que aconteceu; a segunda, sozinha, a esconderia. */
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

  /** Foi confirmado depois de encontrado, por outro que também pergunta ao provedor. */
  @Test
  void aPaymentWithNothingElseToFindOutIsNotAskedAbout() {
    given(PaymentStatus.CONFIRMED);

    assertThat(reconcile.execute(DUE)).isEmpty();

    assertThat(events).containsExactly("begin", "take", "find", "no next check", "commit");
  }

  /** Seja qual for a resposta, era a última coisa que alguém queria saber. */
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

  /** Ainda pode haver dinheiro ali, sem ninguém ver. */
  @Test
  void theLastLookIsRepeatedUntilItIsAnswered() {
    given(PaymentStatus.EXPIRED);
    taken = Optional.of(LAST_LOOK);
    answer = () -> ConfirmationOutcome.NOT_KNOWN;

    assertThat(reconcile.execute(DUE)).contains(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).endsWith("next check at 2026-12-31T13:00:00Z", "commit", "ask");
  }

  /** O que uma pessoa achou vai junto com a pergunta, e a espera recomeça a partir dali. */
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

  // --------------------------------------------------------------------- o que o provedor anunciou

  /**
   * Pode ser a cobrança que se perdeu, então pergunta-se por ela antes de decidir qualquer outra
   * coisa.
   */
  @Test
  void theAnnouncedChargesAreAskedAboutFirstAndEachAnswerIsWrittenDown() {
    given(PaymentStatus.PROCESSING, Optional.empty());
    announced(FIRST_ANNOUNCED, SECOND_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.UNCHANGED);
    answersAboutTheAnnounced.put(SECOND_ANNOUNCED, ConfirmationOutcome.ACTIVATED);

    assertThat(reconcile.execute(DUE))
        .containsExactly(
            ConfirmationOutcome.UNCHANGED,
            ConfirmationOutcome.ACTIVATED,
            ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .containsExactly(
            "begin",
            "take",
            "find",
            "next check at 2026-12-29T12:02:00Z",
            "commit",
            "ask about the announced ANNOUNCED-1",
            "begin",
            "answered about ANNOUNCED-1",
            "commit",
            "ask about the announced ANNOUNCED-2",
            "begin",
            "answered about ANNOUNCED-2",
            "commit",
            "ask");
  }

  /** O Pix seria dado como não pago com o dinheiro dele, talvez, a caminho. */
  @Test
  void aPaymentThatDoesNotKnowItsChargeWaitsForTheAnswerAboutTheAnnouncedOne() {
    given(PaymentStatus.PROCESSING, Optional.empty());
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);

    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.NOT_KNOWN);

    assertThat(events).endsWith("commit", "ask about the announced ANNOUNCED-1");
  }

  /** Uma pessoa disse qual é a cobrança. O relógio continua sem decidir nada se não for aquela. */
  @Test
  void theLocatedChargeIsAskedAboutWhileTheAnnouncedOneHasNoAnswer() {
    given(PaymentStatus.PROCESSING, Optional.empty());
    located = Optional.of(new LocatedCharge(new ProviderReference("LOCATED-1"), CREATED_AT));
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);

    assertThat(reconcile.execute(DUE))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .endsWith(
            "ask about the announced ANNOUNCED-1",
            "ask about LOCATED-1, which may have another charge");
  }

  /** A organização não consegue comprar, e uma pessoa não consegue encerrar um Pix. */
  @Test
  void thePaymentWaitsForTheAnnouncedChargeForADayAndNoLonger() {
    given(PaymentStatus.PROCESSING, Optional.empty());
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);
    Instant aDayLater = CREATED_AT.plus(Duration.ofDays(1));

    taken = Optional.of(aDayLater.minusNanos(1));
    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.NOT_KNOWN);

    taken = Optional.of(aDayLater);
    assertThat(reconcile.execute(DUE))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.UNCHANGED);
    assertThat(events).last().isEqualTo("ask");
  }

  /** São sobre outro dinheiro. O pagamento é olhado de novo, como depois de qualquer falha. */
  @Test
  void aQuestionThatFailsDoesNotSilenceTheOthersAndTheFirstFailureIsTheOneReported() {
    given(PaymentStatus.EXPIRED);
    taken = Optional.of(LAST_LOOK);
    announced(FIRST_ANNOUNCED, SECOND_ANNOUNCED);
    IllegalArgumentException first = new IllegalArgumentException("synthetic failure");
    IllegalStateException another = new IllegalStateException("another synthetic failure");
    failuresAboutTheAnnounced.put(FIRST_ANNOUNCED, first);
    answer =
        () -> {
          throw another;
        };

    assertThatThrownBy(() -> reconcile.execute(DUE))
        .isSameAs(first)
        .hasSuppressedException(another);

    assertThat(events)
        .endsWith(
            "ask about the announced ANNOUNCED-1",
            "ask about the announced ANNOUNCED-2",
            "begin",
            "answered about ANNOUNCED-2",
            "commit",
            "ask");
  }

  /** A que falhou pode ser a cobrança que o pagamento não conhece. */
  @Test
  void aFailedQuestionIsNotAnAnswerEither() {
    given(PaymentStatus.PROCESSING, Optional.empty());
    announced(FIRST_ANNOUNCED);
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    failuresAboutTheAnnounced.put(FIRST_ANNOUNCED, failure);

    assertThatThrownBy(() -> reconcile.execute(DUE)).isSameAs(failure).hasNoSuppressedExceptions();

    assertThat(events).last().isEqualTo("ask about the announced ANNOUNCED-1");
  }

  /** Aquela é uma segunda cobrança: o pagamento segue com a sua. */
  @Test
  void aPaymentThatKnowsItsChargeDoesNotWaitForTheAnswerAboutAnother() {
    given(PaymentStatus.AWAITING_PAYMENT);
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);

    assertThat(reconcile.execute(DUE))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.UNCHANGED);

    assertThat(events).endsWith("ask about the announced ANNOUNCED-1", "ask");
  }

  @Test
  void theOwnChargeOfThePaymentIsNotAskedAboutTwice() {
    given(PaymentStatus.AWAITING_PAYMENT);
    announced(OWN);

    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(events)
        .endsWith("ask about the announced CHARGE-1", "begin", "answered about CHARGE-1", "commit");
  }

  /** Dele mesmo não há mais nada a perguntar: o anúncio é o único motivo para estar aqui. */
  @Test
  void aConfirmedPaymentIsAskedOnlyAboutWhatWasAnnouncedUntilThereIsAnAnswer() {
    given(PaymentStatus.CONFIRMED);
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);

    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.NOT_KNOWN);
    assertThat(events).endsWith("commit", "ask about the announced ANNOUNCED-1");

    events.clear();
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(reconcile.execute(DUE)).containsExactly(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(events)
        .containsExactly(
            "begin",
            "take",
            "find",
            "next check at 2026-12-29T12:02:00Z",
            "commit",
            "ask about the announced ANNOUNCED-1",
            "begin",
            "answered about ANNOUNCED-1",
            "commit",
            "begin",
            "finish unless changed since 2026-12-29T12:02:00Z",
            "commit");
  }

  /** Uma pergunta sem resposta basta para que o pagamento seja olhado de novo. */
  @Test
  void theLastLookDoesNotEndWhileOneOfTheAnswersIsMissing() {
    given(PaymentStatus.EXPIRED);
    taken = Optional.of(LAST_LOOK);
    announced(FIRST_ANNOUNCED);
    answersAboutTheAnnounced.put(FIRST_ANNOUNCED, ConfirmationOutcome.NOT_KNOWN);

    assertThat(reconcile.execute(DUE))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.UNCHANGED);

    assertThat(events).endsWith("ask about the announced ANNOUNCED-1", "ask");
  }

  /** A espera recomeça a partir do anúncio mais novo, e não do mais antigo. */
  @Test
  void theWaitIsCountedFromTheLastAnnouncement() {
    given(PaymentStatus.CONFIRMED);
    Instant last = CREATED_AT.plus(Duration.ofDays(3));
    announced =
        List.of(
            new AnnouncedCharge(FIRST_ANNOUNCED, last.minusSeconds(3600)),
            new AnnouncedCharge(SECOND_ANNOUNCED, last));
    taken = Optional.of(last.plusSeconds(180));

    reconcile.execute(DUE);

    assertThat(events).contains("next check at " + last.plusSeconds(360));
  }

  private static final ProviderReference OWN = new ProviderReference("CHARGE-1");
  private static final ProviderReference FIRST_ANNOUNCED = new ProviderReference("ANNOUNCED-1");
  private static final ProviderReference SECOND_ANNOUNCED = new ProviderReference("ANNOUNCED-2");

  private void announced(ProviderReference... charges) {
    announced = Stream.of(charges).map(charge -> new AnnouncedCharge(charge, CREATED_AT)).toList();
  }

  private void given(PaymentStatus status) {
    given(status, Optional.of(OWN));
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
            // Quando ele mudou pela última vez não diz nada sobre há quanto tempo existe.
            CREATED_AT.plusSeconds(45));
  }

  /** Responde o pagamento a {@code find} e falha em qualquer outro método. */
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

    @Override
    public void reopen(TenantId tenantId, PaymentId paymentId, Duration pause) {
      throw new AssertionError("Nothing new was announced here");
    }

    private void theOneThatIsDue(TenantId tenantId, PaymentId paymentId) {
      assertThat(new DuePayment(tenantId, paymentId)).isEqualTo(DUE);
    }
  }

  private final class RecordingAnnouncements implements NotifiedCharges {

    @Override
    public List<AnnouncedCharge> unanswered(TenantId tenantId, PaymentId paymentId) {
      assertThat(new DuePayment(tenantId, paymentId)).isEqualTo(DUE);
      return announced;
    }

    @Override
    public List<AnnouncedCharge> unsettled(TenantId tenantId) {
      throw new AssertionError("Only a purchase wants to know");
    }

    @Override
    public void answered(
        TenantId tenantId, PaymentId paymentId, ProviderReference charge, Instant askedAt) {
      assertThat(new DuePayment(tenantId, paymentId)).isEqualTo(DUE);
      assertThat(askedAt).as("what was announced later is another question").isEqualTo(takenAt());
      events.add("answered about " + charge.value());
    }

    @Override
    public Optional<DuePayment> paymentOf(PaymentProvider provider, ProviderReference charge) {
      throw new AssertionError("The payment was already found");
    }

    @Override
    public Optional<DuePayment> paymentOf(PaymentProvider provider, PaymentId paymentId) {
      throw new AssertionError("The payment was already found");
    }

    @Override
    public boolean announce(
        TenantId tenantId, PaymentId paymentId, ProviderReference charge, int most) {
      throw new AssertionError("Only the provider announces");
    }

    private Instant takenAt() {
      return taken.orElseThrow();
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
