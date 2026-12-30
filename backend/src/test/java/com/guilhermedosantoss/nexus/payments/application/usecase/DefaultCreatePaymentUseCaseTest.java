package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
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
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.InvalidIdempotencyKeyException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Início de uma compra (PAY-03) com a matriz de permissões e o agregado reais, e com dublês que
 * registram o que fazem no lugar dos outros módulos, do repositório e do provedor: a ordem dos
 * passos, que o provedor só é chamado entre duas transações, o que cada resposta faz ao pagamento e
 * o que uma falha em cada ponto deixa para trás. O comportamento do banco é provado no PostgreSQL
 * em {@code PaymentCreationIntegrationTest}.
 */
class DefaultCreatePaymentUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final Instant NOW = Instant.parse("2026-12-29T14:30:00Z");
  private static final Instant ASKED_DEADLINE = NOW.plus(Duration.ofMinutes(30));
  private static final Instant PROVIDER_DEADLINE = NOW.plus(Duration.ofMinutes(29));
  private static final ProviderReference REFERENCE = new ProviderReference("CHARGE-1");
  private static final PixCode CODE = new PixCode("codigo de teste");
  private static final String KEY = "chave-de-teste-0001";
  private static final String ANOTHER_KEY = "chave-de-teste-0002";

  private final List<String> events = new ArrayList<>();
  private final InMemoryStore store = new InMemoryStore();
  private Optional<TenantRole> roleAtCommit = Optional.of(TenantRole.OWNER);
  private boolean paidPlanInForce;
  private RuntimeException auditFailure;
  private Function<Payment, ChargeOutcome> provider =
      payment -> new ChargeOutcome.AwaitingPayer(REFERENCE, CODE, PROVIDER_DEADLINE);
  private Payment asked;

  private final CreatePaymentUseCase create = useCase(Optional.of(new RecordingGateway()));

  // -------------------------------------------------------------------------------- os três passos

  /** A intenção é gravada antes de o provedor saber dela, e a resposta depois. */
  @Test
  void theProviderIsCalledBetweenTwoTransactions() {
    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock plan state",
            "find by key",
            "find open",
            "insert CREATED",
            "read plan in force",
            "record ended periods",
            "lock membership",
            "audit payment.created",
            "commit",
            "ask provider",
            "begin",
            "find",
            "update AWAITING_PAYMENT",
            "commit");
    assertThat(payment.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(payment.pixCode()).contains(CODE);
    assertThat(payment.expiresAt()).as("the provider's deadline").contains(PROVIDER_DEADLINE);
    assertThat(payment.confirmedAt()).isEmpty();
  }

  /** O preço, a moeda e o período são os do catálogo; quem pede é quem chamou. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void theProviderIsAskedForWhatTheCatalogSays(PaymentMethod method) {
    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);

    PaymentDetails payment = create.execute(command(KEY, method));

    assertThat(asked.terms().price()).isEqualTo(Money.brl(4990));
    assertThat(asked.terms().periodDays()).isEqualTo(30);
    assertThat(asked.terms().plan()).isEqualTo(PaidPlan.PRO);
    assertThat(asked.method()).isEqualTo(method);
    assertThat(asked.tenantId()).isEqualTo(TENANT);
    assertThat(asked.requestedBy()).isEqualTo(CALLER);
    assertThat(asked.id()).isEqualTo(payment.id());
    // Trinta minutos a partir do instante do banco, e só para o que alguém precisa pagar.
    assertThat(asked.expiresAt())
        .isEqualTo(
            method == PaymentMethod.PIX ? Optional.of(ASKED_DEADLINE) : Optional.<Instant>empty());
    assertThat(store.only().provider()).isEqualTo(PaymentProvider.SIMULATED);
  }

  // ---------------------------------------------------------------------- recusado antes de cobrar

  @ParameterizedTest
  @EnumSource(value = TenantRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OWNER")
  void onlyAnOwnerBuysAndTheOthersAreRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> create.execute(command(role, KEY, PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void aMalformedKeyIsRefusedBeforeAnyTransaction() {
    assertThatThrownBy(() -> create.execute(command("curta", PaymentMethod.PIX)))
        .isInstanceOf(InvalidIdempotencyKeyException.class);
    assertThat(events).isEmpty();
  }

  /** Sem provedor nada é guardado, então a mesma requisição é segura quando houver um. */
  @Test
  void withoutAProviderNothingIsStored() {
    CreatePaymentUseCase withoutProvider = useCase(Optional.empty());

    assertThatThrownBy(() -> withoutProvider.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PurchasesUnavailableException.class);
    assertThat(events).isEmpty();
  }

  /**
   * O plano é lido depois de o pagamento ser guardado: guardar pode ter esperado uma confirmação.
   */
  @Test
  void aPaidPeriodInForceUndoesThePurchaseBeforeTheProviderIsCalled() {
    paidPlanInForce = true;

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PaidPlanInForceException.class);
    assertThat(events).endsWith("insert CREATED", "read plan in force", "rolled back");
    assertThat(asked).isNull();
  }

  @Test
  void aMembershipRevokedDuringTheRequestBuysNothing() {
    roleAtCommit = Optional.empty();

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  @Test
  void aRoleLostDuringTheRequestBuysNothing() {
    roleAtCommit = Optional.of(TenantRole.ADMIN);

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  @Test
  void aFailingAuditRollsBackAndTheProviderIsNotCalled() {
    auditFailure = new IllegalStateException("audit failure injected");

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isSameAs(auditFailure);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  // ------------------------------------------------------------------------------ o que já existia

  /** A repetição responde com o pagamento como ele está agora, e ninguém é cobrado de novo. */
  @Test
  void theSameKeyAndPurchaseAnswerTheOriginalWithoutTheProvider() {
    PaymentDetails first = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();

    PaymentDetails second = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(second).isEqualTo(first);
    assertThat(events)
        .containsExactly("begin", "lock plan state", "find by key", "lock membership", "commit");
  }

  /** A chave é uma única tentativa para sempre, mesmo quando a cobrança dela terminou mal. */
  @Test
  void theSameKeyAnswersTheOriginalAlsoAfterItWasDeclined() {
    provider = payment -> new ChargeOutcome.Declined(Optional.of(REFERENCE));
    PaymentDetails first = create.execute(command(KEY, PaymentMethod.CREDIT_CARD));
    startOver();

    PaymentDetails second = create.execute(command(KEY, PaymentMethod.CREDIT_CARD));

    assertThat(second.id()).isEqualTo(first.id());
    assertThat(second.status()).isEqualTo(PaymentStatus.DECLINED);
    assertThat(asked).isNull();
  }

  @Test
  void theSameKeyForAnotherPurchaseIsRefused() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentKeyReusedException.class);
    assertThat(asked).isNull();
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** Quem deixou de ser OWNER também não vê o pagamento por meio da repetição. */
  @Test
  void aRepetitionAlsoNeedsTheRoleHeldNow() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    roleAtCommit = Optional.of(TenantRole.MEMBER);

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);
    // Recusado como quem não tem o papel, antes de saber que a chave foi usada.
    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PermissionDeniedException.class);
  }

  /** Outra chave, mesmo método, cobrança ainda aberta: a compra é retomada (ADR-007, seção 5). */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void anOpenChargeOfTheSameMethodIsResumed(PaymentMethod method) {
    provider = payment -> new ChargeOutcome.Unknown();
    PaymentDetails first = create.execute(command(KEY, method));
    startOver();

    PaymentDetails second = create.execute(command(ANOTHER_KEY, method));

    assertThat(second.id()).isEqualTo(first.id());
    assertThat(asked).isNull();
    assertThat(store.payments).hasSize(1);
  }

  /**
   * Um Pix depois do prazo ainda é a cobrança aberta, com o prazo para o cliente comparar: ele pode
   * ter sido pago no último segundo, e só o provedor sabe. Ouvir isso, e liberar a organização, é
   * trabalho da reconciliação (PAY-06). Até lá ninguém é cobrado de novo.
   */
  @Test
  void aPixPastItsDeadlineIsStillTheOpenCharge() {
    provider = payment -> new ChargeOutcome.AwaitingPayer(REFERENCE, CODE, NOW.minusSeconds(1));
    PaymentDetails first = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();

    PaymentDetails second = create.execute(command(ANOTHER_KEY, PaymentMethod.PIX));

    assertThat(second.id()).isEqualTo(first.id());
    assertThat(second.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(second.expiresAt()).contains(NOW.minusSeconds(1));
    assertThat(asked).isNull();
  }

  /** Um Pix que espera por quem paga dá lugar ao outro método, e a trilha diz isso. */
  @Test
  void aWaitingPixIsGivenUpForAnotherMethod() {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    provider = payment -> new ChargeOutcome.InProgress(new ProviderReference("CHARGE-2"));

    PaymentDetails card = create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD));

    assertThat(card.id()).isNotEqualTo(pix.id());
    assertThat(card.status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(store.of(pix.id()).payment().status()).isEqualTo(PaymentStatus.CANCELED);
    assertThat(events)
        .containsSubsequence(
            "update CANCELED",
            "insert CREATED",
            "lock membership",
            "audit payment.canceled",
            "audit payment.created");
  }

  /** Ninguém sabe se o cartão foi cobrado: outro método poderia cobrar duas vezes. */
  @Test
  void aChargeWithoutAResultBlocksAnotherMethod() {
    provider = payment -> new ChargeOutcome.Unknown();
    create.execute(command(KEY, PaymentMethod.CREDIT_CARD));
    startOver();

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(asked).isNull();
    assertThat(store.payments).hasSize(1);
  }

  /** O Pix mudou enquanto era abandonado, e pode ter sido pago: nada é criado. */
  @Test
  void aPixThatChangesWhileBeingGivenUpBlocksThePurchase() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    store.beforeNextUpdate = () -> store.touch();

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.DEBIT_CARD)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  /** As constraints do banco têm a última palavra, acredite este código no que acreditar. */
  @Test
  void aPaymentThatTheDatabaseDoesNotAcceptIsNotCharged() {
    store.refuseInserts = true;

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(asked).isNull();
  }

  // ----------------------------------------------------------------------- o que cada resposta faz

  static Stream<Arguments> answers() {
    return Stream.of(
        Arguments.of(
            PaymentMethod.CREDIT_CARD,
            new ChargeOutcome.InProgress(REFERENCE),
            PaymentStatus.PROCESSING,
            true,
            null),
        Arguments.of(
            PaymentMethod.DEBIT_CARD,
            new ChargeOutcome.Declined(Optional.of(REFERENCE)),
            PaymentStatus.DECLINED,
            true,
            "audit payment.declined"),
        Arguments.of(
            PaymentMethod.PIX,
            new ChargeOutcome.Declined(Optional.empty()),
            PaymentStatus.DECLINED,
            false,
            "audit payment.declined"),
        Arguments.of(
            PaymentMethod.PIX,
            new ChargeOutcome.NotCreated(),
            PaymentStatus.CANCELED,
            false,
            "audit payment.canceled"),
        Arguments.of(
            PaymentMethod.PIX, new ChargeOutcome.Unknown(), PaymentStatus.PROCESSING, false, null));
  }

  /** Só a resposta que encerrou o pagamento é um evento da organização. */
  @ParameterizedTest
  @MethodSource("answers")
  void eachAnswerMovesThePayment(
      PaymentMethod method,
      ChargeOutcome answer,
      PaymentStatus expected,
      boolean referenceKnown,
      String audited) {
    provider = payment -> answer;

    PaymentDetails payment = create.execute(command(KEY, method));

    assertThat(payment.status()).isEqualTo(expected);
    assertThat(payment.pixCode()).isEmpty();
    assertThat(store.only().payment().providerReference().isPresent()).isEqualTo(referenceKnown);
    List<String> afterTheAnswer = events.subList(events.indexOf("ask provider"), events.size());
    if (audited == null) {
      assertThat(afterTheAnswer).noneMatch(event -> event.startsWith("audit"));
    } else {
      assertThat(afterTheAnswer).containsOnlyOnce(audited);
    }
  }

  /**
   * Um defeito do gateway pode ocorrer depois de a cobrança ser feita: o pagamento fica em dúvida e
   * a requisição falha com o próprio defeito.
   */
  @Test
  void aFailingGatewayLeavesThePaymentInDoubt() {
    RuntimeException defect = new IllegalArgumentException("defect injected");
    provider =
        payment -> {
          throw defect;
        };

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isSameAs(defect);
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.PROCESSING);
  }

  /** Nenhuma das duas falhas esconde a outra, e o pagamento continua aberto. */
  @Test
  void aFailingGatewayWhoseDoubtCannotBeStoredReportsBoth() {
    RuntimeException defect = new IllegalArgumentException("defect injected");
    RuntimeException unavailable = new IllegalStateException("database failure injected");
    provider =
        payment -> {
          store.findFailure = unavailable;
          throw defect;
        };

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isSameAs(defect)
        .hasSuppressedException(unavailable);
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.CREATED);
  }

  /** A cobrança pode existir, então a resposta nunca diz que nada aconteceu. */
  @Test
  void anAnswerThatCannotBeStoredIsReportedAsSuch() {
    RuntimeException unavailable = new IllegalStateException("database failure injected");
    provider =
        payment -> {
          store.findFailure = unavailable;
          return new ChargeOutcome.InProgress(REFERENCE);
        };

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(ChargeResultNotStoredException.class)
        .hasCause(unavailable);
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.CREATED);
  }

  // ------------------------------------------------------------- mudou enquanto a resposta viajava

  /** O que uma notificação poderia ter feito antes de a resposta ser guardada. */
  @Test
  void theAnswerIsAppliedAgainToThePaymentAsItIsNow() {
    store.beforeNextUpdate = () -> store.touch();

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(payment.pixCode()).contains(CODE);
    assertThat(events).filteredOn("find"::equals).hasSize(2);
  }

  @Test
  void aPaymentThatNeverStopsChangingIsReported() {
    store.beforeEveryUpdate = () -> store.touch();

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(ChargeResultNotStoredException.class);
    assertThat(events).filteredOn("find"::equals).hasSize(3);
  }

  /** O código do Pix só existe na resposta: sem ele ninguém conseguiria pagar. */
  @Test
  void theCodeIsStoredEvenWhenThePaymentAlreadyWaitsForThePayer() {
    whileTheProviderAnswers(
        payment -> payment.identifyAs(REFERENCE).orElseThrow().awaitPayer(PROVIDER_DEADLINE));

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.pixCode()).contains(CODE);
    assertThat(payment.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  static Stream<ChargeOutcome> answersWithoutAFact() {
    return Stream.of(
        new ChargeOutcome.Unknown(),
        new ChargeOutcome.NotCreated(),
        new ChargeOutcome.InProgress(REFERENCE));
  }

  /** Uma resposta que sabe menos do que se soube nesse meio-tempo não desfaz nada. */
  @ParameterizedTest
  @MethodSource("answersWithoutAFact")
  void anAnswerWithoutAFactDoesNotUndoWhatWasLearnedMeanwhile(ChargeOutcome answer) {
    whileTheProviderAnswers(
        payment -> payment.identifyAs(REFERENCE).orElseThrow().awaitPayer(PROVIDER_DEADLINE));
    Function<Payment, ChargeOutcome> learning = provider;
    provider =
        payment -> {
          learning.apply(payment);
          return answer;
        };

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(events).filteredOn(event -> event.startsWith("update")).isEmpty();
  }

  /**
   * A confirmação veio de perguntar ao provedor pela cobrança: nenhuma resposta mais velha a
   * desfaz.
   */
  @ParameterizedTest
  @MethodSource("everyAnswer")
  void noAnswerChangesAConfirmedPayment(ChargeOutcome answer) {
    provider =
        payment -> {
          Payment processing =
              payment.identifyAs(REFERENCE).orElseThrow().startProcessing().orElseThrow();
          Settlement settlement =
              processing.settle(
                  new ReceivedMoney(payment.id(), REFERENCE, payment.terms().price()), NOW);
          store.replace(((Settlement.Confirmed) settlement).payment());
          return answer;
        };

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(payment.confirmedAt()).contains(NOW);
    assertThat(events).filteredOn(event -> event.startsWith("update")).isEmpty();
  }

  static Stream<ChargeOutcome> everyAnswer() {
    return Stream.concat(
        answersWithoutAFact(),
        Stream.of(
            new ChargeOutcome.AwaitingPayer(REFERENCE, CODE, PROVIDER_DEADLINE),
            new ChargeOutcome.Declined(Optional.of(REFERENCE)),
            new ChargeOutcome.Declined(Optional.empty())));
  }

  /**
   * A referência é necessária mesmo com o pagamento encerrado: ainda pode chegar dinheiro por ele.
   */
  @Test
  void aFinishedPaymentStillLearnsItsReference() {
    whileTheProviderAnswers(Payment::cancelVerified);

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.status()).isEqualTo(PaymentStatus.CANCELED);
    assertThat(store.only().payment().providerReference()).contains(REFERENCE);
    assertThat(events).doesNotContain("audit payment.canceled");
  }

  // ------------------------------------------------------------------------------------- os dublês

  private void whileTheProviderAnswers(Function<Payment, Optional<Payment>> change) {
    Function<Payment, ChargeOutcome> answer = provider;
    provider =
        payment -> {
          store.replace(change.apply(payment).orElseThrow());
          return answer.apply(payment);
        };
  }

  /** A mesma organização, outra requisição. */
  private void startOver() {
    events.clear();
    asked = null;
  }

  private static CreatePaymentCommand command(String key, PaymentMethod method) {
    return command(TenantRole.OWNER, key, method);
  }

  private static CreatePaymentCommand command(TenantRole role, String key, PaymentMethod method) {
    return new CreatePaymentCommand(
        new TenantAccess(new TenantContext(TENANT, CALLER), role), key, PaidPlan.PRO, method);
  }

  private CreatePaymentUseCase useCase(Optional<PaymentGateway> gateway) {
    return new DefaultCreatePaymentUseCase(
        new DefaultPermissionGuard(RolePermissionMatrix.standard()),
        new RecordingRunner(),
        (LockProPlanOfferUseCase)
            context -> {
              events.add("lock plan state");
              return new PlanOffer(Money.brl(4990), 30, NOW);
            },
        (IsPaidPlanInForceUseCase)
            context -> {
              events.add("read plan in force");
              return paidPlanInForce;
            },
        (RecordEndedPeriodsUseCase) context -> events.add("record ended periods"),
        (LockMembershipRoleUseCase)
            context -> {
              events.add("lock membership");
              return roleAtCommit;
            },
        store,
        gateway,
        (RecordAuditEventUseCase)
            record -> {
              events.add("audit " + record.action().code());
              if (auditFailure != null) {
                throw auditFailure;
              }
            });
  }

  private final class RecordingGateway implements PaymentGateway {

    @Override
    public PaymentProvider provider() {
      return PaymentProvider.SIMULATED;
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment) {
      assertThat(events).last().as("no transaction is open").isEqualTo("commit");
      events.add("ask provider");
      asked = payment;
      return provider.apply(payment);
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("Starting a purchase never asks what happened to a charge");
    }
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context.tenantId()).isEqualTo(TENANT);
      events.add("begin");
      try {
        T result = work.get();
        events.add("commit");
        return result;
      } catch (RuntimeException failure) {
        events.add("rolled back");
        throw failure;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("A purchase never runs a read-only transaction");
    }
  }

  /**
   * O contrato do repositório sobre uma lista: uma versão por pagamento, e a atualização exige a
   * atual.
   */
  private final class InMemoryStore implements PaymentStore {

    private final List<StoredPayment> payments = new ArrayList<>();
    private final List<IdempotencyKey> keys = new ArrayList<>();
    private boolean refuseInserts;
    private RuntimeException findFailure;
    private Runnable beforeNextUpdate = () -> {};
    private Runnable beforeEveryUpdate = () -> {};

    @Override
    public Optional<StoredPayment> insert(
        Payment created,
        PaymentProvider provider,
        IdempotencyKey key,
        RequestFingerprint fingerprint) {
      events.add("insert " + created.status());
      if (refuseInserts) {
        return Optional.empty();
      }
      StoredPayment stored =
          new StoredPayment(created, provider, fingerprint, Optional.empty(), 0, NOW, NOW);
      payments.add(stored);
      keys.add(key);
      return Optional.of(stored);
    }

    @Override
    public Optional<StoredPayment> find(TenantId tenantId, PaymentId paymentId) {
      events.add("find");
      if (findFailure != null) {
        throw findFailure;
      }
      return Optional.of(of(paymentId));
    }

    @Override
    public Instant now() {
      throw new AssertionError("The time of a purchase comes with the offer");
    }

    @Override
    public Optional<LockedPayment> lock(TenantId tenantId, PaymentId paymentId) {
      throw new AssertionError("Only the confirmation locks a payment");
    }

    @Override
    public Optional<StoredPayment> findByKey(TenantId tenantId, IdempotencyKey key) {
      events.add("find by key");
      int index = keys.indexOf(key);
      return index < 0 ? Optional.empty() : Optional.of(payments.get(index));
    }

    @Override
    public Optional<StoredPayment> findOpen(TenantId tenantId) {
      events.add("find open");
      return payments.stream()
          .filter(stored -> !stored.payment().status().isTerminal())
          .findFirst();
    }

    @Override
    public Optional<StoredPayment> update(
        Payment changed, Optional<PixCode> learned, long readVersion) {
      beforeEveryUpdate.run();
      Runnable once = beforeNextUpdate;
      beforeNextUpdate = () -> {};
      once.run();
      StoredPayment current = of(changed.id());
      if (current.version() != readVersion) {
        return Optional.empty();
      }
      events.add("update " + changed.status());
      return Optional.of(put(changed, learned.or(current::pixCode)));
    }

    /** Outra pessoa muda o pagamento sem mudar o que ele diz. */
    void touch() {
      StoredPayment last = payments.getLast();
      put(last.payment(), last.pixCode());
    }

    /** Outra pessoa muda o pagamento. */
    void replace(Payment changed) {
      put(changed, of(changed.id()).pixCode());
    }

    StoredPayment only() {
      assertThat(payments).hasSize(1);
      return payments.getFirst();
    }

    StoredPayment of(PaymentId id) {
      return payments.stream()
          .filter(stored -> stored.payment().id().equals(id))
          .findFirst()
          .orElseThrow();
    }

    private StoredPayment put(Payment changed, Optional<PixCode> code) {
      StoredPayment current = of(changed.id());
      StoredPayment next =
          new StoredPayment(
              changed,
              current.provider(),
              current.fingerprint(),
              changed.status().isTerminal() ? Optional.empty() : code,
              current.version() + 1,
              current.createdAt(),
              NOW);
      payments.set(payments.indexOf(current), next);
      return next;
    }
  }
}
