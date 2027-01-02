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
import com.guilhermedosantoss.nexus.payments.application.dto.CardAuthenticationSession;
import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges.AnnouncedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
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
import com.guilhermedosantoss.nexus.shared.application.port.TransactionOutcomeUnknownException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.InvalidIdempotencyKeyException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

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

  /** O banco confirma a transação com que isto acontece, e a resposta não chega. */
  private boolean losesTheAnswerOfTheNextCommit;

  private Function<Payment, ChargeOutcome> provider =
      payment -> new ChargeOutcome.AwaitingPayer(REFERENCE, CODE, PROVIDER_DEADLINE);
  private Payment asked;
  private Payer payer;

  /** Por quais meios o provedor deste ambiente cobra. */
  private Set<PaymentMethod> methods = EnumSet.allOf(PaymentMethod.class);

  /** Em quais deles ele exige o cartão cifrado. */
  private Set<PaymentMethod> withCard = Set.of();

  /** Quando o provedor anunciou cada cobrança pela qual ainda não respondeu. */
  private final List<Instant> announced = new ArrayList<>();

  /** O que perguntar pela cobrança aberta faz a ela; por padrão, nada: ela ainda espera. */
  private Function<ConfirmPaymentCommand, ConfirmationOutcome> asking =
      question -> ConfirmationOutcome.UNCHANGED;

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
            "read announced charges",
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

  /** Um pagamento por um meio que ninguém processa bloquearia a organização para nada (PAY-07). */
  @Test
  void aMethodThatTheProviderDoesNotChargeIsRefusedBeforeAnythingIsStored() {
    methods = EnumSet.of(PaymentMethod.PIX);

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentMethodUnavailableException.class);
    assertThat(events)
        .containsExactly("begin", "lock plan state", "find by key", "find open", "rolled back");
    assertThat(asked).isNull();
    assertThat(store.payments).isEmpty();

    create.execute(command(KEY, PaymentMethod.PIX));
    assertThat(asked.method()).isEqualTo(PaymentMethod.PIX);
  }

  /**
   * PAY-08: sem o cartão o provedor recusaria, e um pagamento sem cobrança ocuparia a organização.
   */
  @Test
  void aPurchaseWithoutTheCardThatItNeedsIsRefusedBeforeAnythingIsStored() {
    withCard = EnumSet.of(PaymentMethod.CREDIT_CARD);

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(CardRequiredException.class);
    assertThat(events)
        .containsExactly("begin", "lock plan state", "find by key", "find open", "rolled back");
    assertThat(asked).isNull();
    assertThat(store.payments).isEmpty();

    create.execute(command(KEY, PaymentMethod.PIX));
    assertThat(asked.method()).isEqualTo(PaymentMethod.PIX);
  }

  /**
   * PAY-09: o débito também precisa do portador autenticado. Sem isso nada é guardado, e o provedor
   * nem é chamado: uma compra que ele recusaria deixaria a organização esperando por ela.
   */
  @Test
  void aDebitWithoutTheAuthenticationOfTheHolderIsRefusedBeforeAnythingIsStored() {
    withCard = EnumSet.of(PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD);

    assertThatThrownBy(() -> create.execute(debit(KEY, SyntheticPayer.PAYER)))
        .isInstanceOf(CardRequiredException.class);
    assertThatThrownBy(() -> create.execute(debit(KEY, SyntheticPayer.WITH_CARD)))
        .isInstanceOf(CardAuthenticationRequiredException.class);
    assertThat(asked).isNull();
    assertThat(store.payments).isEmpty();

    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);
    create.execute(debit(KEY, SyntheticPayer.AUTHENTICATED));
    assertThat(asked.method()).isEqualTo(PaymentMethod.DEBIT_CARD);
    assertThat(payer).isEqualTo(SyntheticPayer.AUTHENTICATED);
  }

  /**
   * O provedor do laboratório cobra no débito sem pedir cartão, e então não há o que autenticar.
   */
  @Test
  void aProviderThatNeedsNoCardNeedsNoAuthentication() {
    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);

    create.execute(debit(KEY, SyntheticPayer.PAYER));

    assertThat(asked.method()).isEqualTo(PaymentMethod.DEBIT_CARD);
  }

  /**
   * Depois de recarregar a página não há mais cartão para mandar, e não é preciso um: a cobrança já
   * foi pedida, e a resposta é ela (ADR-007, seção 5).
   */
  @ParameterizedTest
  @ValueSource(strings = {KEY, ANOTHER_KEY})
  void anOpenCardPurchaseIsResumedWithoutTheCard(String key) {
    withCard = EnumSet.of(PaymentMethod.CREDIT_CARD);
    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);
    PaymentDetails bought = create.execute(withCard(SyntheticPayer.WITH_CARD));
    startOver();

    assertThat(create.execute(command(key, PaymentMethod.CREDIT_CARD)).id()).isEqualTo(bought.id());
    assertThat(asked).isNull();
  }

  /** O Pix que espera não é incomodado por uma compra que, sem o cartão, não existirá. */
  @Test
  void aPurchaseWithoutTheCardDoesNotDisturbTheOpenCharge() {
    withCard = EnumSet.of(PaymentMethod.CREDIT_CARD);
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    asking =
        question -> {
          throw new AssertionError("The open charge is asked about for nothing");
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(CardRequiredException.class);
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
  }

  /** O cartão vai para o provedor como veio, e não faz parte do que identifica a compra. */
  @Test
  void theCardGoesToTheProviderAndDoesNotIdentifyThePurchase() {
    withCard = EnumSet.of(PaymentMethod.CREDIT_CARD);
    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);
    PaymentDetails bought = create.execute(withCard(SyntheticPayer.WITH_CARD));
    assertThat(payer).isEqualTo(SyntheticPayer.WITH_CARD);
    startOver();

    Payer sameCardEncryptedAgain =
        new Payer(
            SyntheticPayer.PAYER.document(),
            Optional.of(new EncryptedCard("A".repeat(344), SyntheticPayer.CARD_HOLDER)));
    assertThat(create.execute(withCard(sameCardEncryptedAgain)).id()).isEqualTo(bought.id());
    assertThat(asked).isNull();
  }

  /** O que já foi comprado por um meio que deixou de ser oferecido continua a ser respondido. */
  @Test
  void aPurchaseThatExistsIsAnsweredAfterItsMethodIsGone() {
    provider = payment -> new ChargeOutcome.InProgress(REFERENCE);
    PaymentDetails card = create.execute(command(KEY, PaymentMethod.CREDIT_CARD));
    methods = EnumSet.of(PaymentMethod.PIX);
    startOver();

    assertThat(create.execute(command(KEY, PaymentMethod.CREDIT_CARD)).id()).isEqualTo(card.id());
    assertThat(create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)).id())
        .isEqualTo(card.id());
    assertThat(asked).isNull();
  }

  /** O Pix que espera não é incomodado, nem encerrado, por causa de uma compra que não existirá. */
  @Test
  void aMethodThatIsNotOfferedDoesNotDisturbTheOpenCharge() {
    methods = EnumSet.of(PaymentMethod.PIX);
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    asking =
        question -> {
          throw new AssertionError("The open charge is asked about for nothing");
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentMethodUnavailableException.class);
    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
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

  // ---------------------------------------------------------------- uma cobrança de outro método

  /**
   * R-20: o provedor é consultado sobre a cobrança aberta entre duas transações, e a compra é
   * decidida de novo desde o começo. O encerramento dela é de quem perguntou, e não desta compra.
   */
  @Test
  void anotherMethodAsksAboutTheOpenChargeAndDecidesAgain() {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    fromNowOnACardIsAccepted();
    asking = theProviderShows(Payment::cancelVerified);

    PaymentDetails card = create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock plan state",
            "find by key",
            "find open",
            "lock membership",
            "commit",
            "ask about " + pix.id(),
            "begin",
            "lock plan state",
            "find by key",
            "find open",
            "insert CREATED",
            "read plan in force",
            "record ended periods",
            "lock membership",
            "read announced charges",
            "audit payment.created",
            "commit",
            "ask provider",
            "begin",
            "find",
            "update PROCESSING",
            "commit");
    assertThat(card.id()).isNotEqualTo(pix.id());
    assertThat(store.of(pix.id()).payment().providerReference()).contains(REFERENCE);
  }

  /** O que o provedor mostra encerrado sem dinheiro não impede mais nada, seja qual for o fim. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void aChargeThatEndedWithoutMoneyFreesTheOrganization(PaymentStatus end) {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    fromNowOnACardIsAccepted();
    asking =
        theProviderShows(payment ->
            switch (end) {
              case DECLINED -> payment.decline();
              case EXPIRED -> payment.expire(PROVIDER_DEADLINE);
              default -> payment.cancelVerified();
            });

    PaymentDetails card = create.execute(command(ANOTHER_KEY, PaymentMethod.DEBIT_CARD));

    assertThat(asked.id()).isEqualTo(card.id());
    assertThat(store.of(pix.id()).payment().status()).isEqualTo(end);
  }

  /**
   * O que decide é o pagamento como ficou guardado, e não o que a pergunta disse ter feito:
   * qualquer que seja a resposta, com a cobrança ainda aberta ninguém é cobrado outra vez. É o caso
   * de "pendente", que não garante que ela nunca será paga, e o de um resultado desconhecido.
   */
  @ParameterizedTest
  @EnumSource(ConfirmationOutcome.class)
  void aChargeThatStaysOpenBlocksAnotherMethodWhateverTheAnswerSaid(ConfirmationOutcome answer) {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    PaymentStore.StoredPayment before = store.only();
    startOver();
    asking = question -> answer;

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentInProgressException.class);

    assertThat(events).containsOnlyOnce("ask about " + pix.id());
    assertThat(asked).isNull();
    assertThat(store.only()).as("the open charge, untouched").isEqualTo(before);
  }

  /** Nem todo cartão tem resultado: também se pergunta por ele, e na dúvida ninguém é cobrado. */
  @Test
  void aCardWithoutAResultBlocksAnotherMethod() {
    provider = payment -> new ChargeOutcome.Unknown();
    PaymentDetails card = create.execute(command(KEY, PaymentMethod.CREDIT_CARD));
    startOver();

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);

    assertThat(events).contains("ask about " + card.id());
    assertThat(asked).isNull();
    assertThat(store.payments).hasSize(1);
  }

  /** O Pix tinha acabado de ser pago: ele ativou o plano, e a segunda compra não acontece. */
  @Test
  void aChargeFoundPaidRefusesTheSecondPurchase() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    asking =
        question -> {
          store.replace(confirmed(store.of(question.paymentId()).payment()));
          paidPlanInForce = true;
          return ConfirmationOutcome.ACTIVATED;
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaidPlanInForceException.class);

    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  /**
   * O que se pede é só isto: a cobrança do próprio pagamento, sem nada que alguém tenha dito sobre
   * ela, e sem deixar o relógio decidir por uma cobrança que o provedor talvez tenha anunciado.
   */
  @Test
  void theQuestionIsAboutTheOpenPaymentAndLeavesTheClockOut() {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    List<ConfirmPaymentCommand> questions = new ArrayList<>();
    asking =
        question -> {
          questions.add(question);
          return ConfirmationOutcome.UNCHANGED;
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentInProgressException.class);

    assertThat(questions)
        .containsExactly(
            new ConfirmPaymentCommand(
                new TenantContext(TENANT, CALLER),
                pix.id(),
                Optional.empty(),
                Optional.empty(),
                true));
  }

  /** Sem saber o que houve com a primeira, a segunda não é pedida, e a falha não é escondida. */
  @Test
  void aQuestionThatFailsChargesNothing() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    RuntimeException unavailable = new IllegalStateException("database failure injected");
    asking =
        question -> {
          throw unavailable;
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isSameAs(unavailable);
    assertThat(asked).isNull();
    assertThat(store.payments).hasSize(1);
  }

  /**
   * A consulta pode ter ativado o PRO ou encerrado o Pix. Se depois dela a compra não pode ser
   * decidida, a resposta geral, "nada foi alterado", seria falsa.
   */
  @Test
  void aPurchaseThatCannotBeDecidedAfterTheQuestionDoesNotSayThatNothingChanged() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    RuntimeException unavailable = new IllegalStateException("database failure injected");
    Function<ConfirmPaymentCommand, ConfirmationOutcome> closing =
        theProviderShows(Payment::cancelVerified);
    asking =
        question -> {
          auditFailure = unavailable;
          return closing.apply(question);
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOfSatisfying(
            PurchaseNotDecidedException.class,
            failure -> {
              assertThat(failure).hasCause(unavailable);
              assertThat(failure.code().value()).isEqualTo("payment.purchase_not_decided");
              assertThat(failure.category()).isEqualTo(ErrorCategory.DEPENDENCY_UNAVAILABLE);
            });
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).as("nothing was charged").isNull();
  }

  /**
   * A confirmação da nova compra ficou sem resposta, depois da consulta (R-19): ela está guardada,
   * e a resposta continua sendo verdadeira, porque nada foi cobrado. A repetição a encontra, e não
   * cobra.
   */
  @Test
  void aPurchaseStoredWithoutAnAnswerAfterTheQuestionIsNotCharged() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    Function<ConfirmPaymentCommand, ConfirmationOutcome> closing =
        theProviderShows(Payment::cancelVerified);
    asking =
        question -> {
          losesTheAnswerOfTheNextCommit = true;
          return closing.apply(question);
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PurchaseNotDecidedException.class)
        .hasCauseInstanceOf(TransactionOutcomeUnknownException.class);
    PaymentDetails repeated = create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD));

    assertThat(repeated.method()).isEqualTo(PaymentMethod.CREDIT_CARD);
    assertThat(repeated.status()).isEqualTo(PaymentStatus.CREATED);
    assertThat(asked).as("nothing was charged").isNull();
  }

  /** Antes da consulta não há nada mais exato a dizer: a dúvida segue como veio, sem cobrança. */
  @Test
  void aPurchaseStoredWithoutAnAnswerIsNotCharged() {
    losesTheAnswerOfTheNextCommit = true;

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(TransactionOutcomeUnknownException.class);

    assertThat(store.only().payment().status()).isEqualTo(PaymentStatus.CREATED);
    assertThat(asked).as("nothing was charged").isNull();
  }

  /**
   * O provedor anunciou uma cobrança e ainda não respondeu por ela: o pagamento dela pode ter mais
   * de uma, então nem o fim dele libera outra. Nada é guardado, e a chave continua livre.
   */
  @Test
  void aChargeThatWasAnnouncedAndNotAnsweredBlocksAnyNewCharge() {
    announced.add(NOW.minusSeconds(5));

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(events).endsWith("lock membership", "read announced charges", "rolled back");
    assertThat(asked).isNull();
  }

  /** Quem perdeu o papel não fica sabendo que há uma cobrança: a recusa é a do papel. */
  @Test
  void theRoleIsDecidedBeforeTheAnnouncedChargesAreRead() {
    announced.add(NOW);
    roleAtCommit = Optional.of(TenantRole.ADMIN);

    assertThatThrownBy(() -> create.execute(command(KEY, PaymentMethod.PIX)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).doesNotContain("read announced charges");
  }

  /** Um provedor que nunca responde não impede a compra para sempre: vale a espera do atrasado. */
  @Test
  void anAnnouncementStopsBlockingAfterADay() {
    announced.add(NOW.minus(Duration.ofHours(24)));

    PaymentDetails payment = create.execute(command(KEY, PaymentMethod.PIX));

    assertThat(payment.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);

    startOver();
    store.replace(store.only().payment().cancelVerified().orElseThrow());
    announced.add(NOW.minus(Duration.ofHours(24)).plusMillis(1));
    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.PIX)))
        .as("a moment before the day is over")
        .isInstanceOf(PaymentInProgressException.class);
  }

  /** Quem não pode comprar também não faz a plataforma consultar o provedor. */
  @Test
  void whoLostTheRoleDoesNotEvenCauseTheQuestion() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    roleAtCommit = Optional.of(TenantRole.ADMIN);

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(events).noneMatch(event -> event.startsWith("ask"));
  }

  /** A pergunta leva tempo, e o papel vale no momento em que a nova cobrança seria guardada. */
  @Test
  void aRoleLostDuringTheQuestionBuysNothing() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    Function<ConfirmPaymentCommand, ConfirmationOutcome> closing =
        theProviderShows(Payment::cancelVerified);
    asking =
        question -> {
          roleAtCommit = Optional.of(TenantRole.ADMIN);
          return closing.apply(question);
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(asked).isNull();
  }

  /**
   * Enquanto se perguntava, outra requisição fez a cobrança por um terceiro método. Uma pergunta
   * por requisição: esta termina recusada, em vez de perseguir as cobranças dos outros.
   */
  @Test
  void aThirdMethodThatWonMeanwhileIsNotAskedAbout() {
    PaymentDetails pix = create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    fromNowOnACardIsAccepted();
    Function<ConfirmPaymentCommand, ConfirmationOutcome> closing =
        theProviderShows(Payment::cancelVerified);
    asking =
        question -> {
          ConfirmationOutcome closed = closing.apply(question);
          create.execute(command("chave-de-teste-0003", PaymentMethod.DEBIT_CARD));
          return closed;
        };

    assertThatThrownBy(() -> create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(events)
        .filteredOn(event -> event.startsWith("ask about"))
        .containsExactly("ask about " + pix.id());
    assertThat(events).filteredOn("ask provider"::equals).hasSize(1);
  }

  /** Duplo clique ao trocar de método: a requisição que chega depois responde com a cobrança. */
  @Test
  void theSameRequestThatWonMeanwhileIsAnsweredAndNotChargedAgain() {
    create.execute(command(KEY, PaymentMethod.PIX));
    startOver();
    fromNowOnACardIsAccepted();
    List<PaymentDetails> winner = new ArrayList<>();
    Function<ConfirmPaymentCommand, ConfirmationOutcome> closing =
        theProviderShows(Payment::cancelVerified);
    asking =
        question -> {
          ConfirmationOutcome closed = closing.apply(question);
          winner.add(create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD)));
          return closed;
        };

    PaymentDetails second = create.execute(command(ANOTHER_KEY, PaymentMethod.CREDIT_CARD));

    assertThat(second).isEqualTo(winner.getFirst());
    assertThat(events).filteredOn("ask provider"::equals).hasSize(1);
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

  static Stream<ChargeOutcome> answersAboutASecondCharge() {
    ProviderReference second = new ProviderReference("SECOND-CHARGE");
    return Stream.of(
        new ChargeOutcome.AwaitingPayer(second, CODE, PROVIDER_DEADLINE),
        new ChargeOutcome.InProgress(second),
        new ChargeOutcome.Declined(Optional.of(second)));
  }

  /**
   * O provedor anunciou uma cobrança e respondeu com outra. O pagamento continua com a primeira, o
   * código da segunda não é entregue, e a segunda passa a ser perguntada: pode receber dinheiro.
   */
  @ParameterizedTest
  @MethodSource("answersAboutASecondCharge")
  void aSecondChargeIsFollowedAndChangesNothingInThePayment(ChargeOutcome answer) {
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
    assertThat(payment.pixCode()).isEmpty();
    assertThat(store.only().payment().providerReference()).contains(REFERENCE);
    assertThat(events)
        .containsSequence(
            "find", "follow SECOND-CHARGE", "ask again about " + payment.id(), "commit")
        .noneMatch(event -> event.startsWith("update"));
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

  /** Um cartão nunca espera por quem paga: o provedor o aceita e ainda não diz o resultado. */
  private void fromNowOnACardIsAccepted() {
    provider = payment -> new ChargeOutcome.InProgress(new ProviderReference("CHARGE-2"));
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
        new TenantAccess(new TenantContext(TENANT, CALLER), role),
        key,
        PaidPlan.PRO,
        method,
        SyntheticPayer.PAYER);
  }

  private static CreatePaymentCommand debit(String key, Payer payer) {
    return new CreatePaymentCommand(
        new TenantAccess(new TenantContext(TENANT, CALLER), TenantRole.OWNER),
        key,
        PaidPlan.PRO,
        PaymentMethod.DEBIT_CARD,
        payer);
  }

  private static CreatePaymentCommand withCard(Payer payer) {
    return new CreatePaymentCommand(
        new TenantAccess(new TenantContext(TENANT, CALLER), TenantRole.OWNER),
        KEY,
        PaidPlan.PRO,
        PaymentMethod.CREDIT_CARD,
        payer);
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
        announcedCharges(),
        questions(),
        gateway,
        (RecordAuditEventUseCase)
            record -> {
              events.add("audit " + record.action().code());
              if (auditFailure != null) {
                throw auditFailure;
              }
            },
        (ConfirmPaymentUseCase)
            question -> {
              assertThat(events).last().as("no transaction is open").isEqualTo("commit");
              events.add("ask about " + question.paymentId());
              return asking.apply(question);
            });
  }

  /** A compra só reabre a fila de um pagamento, e só quando segue uma segunda cobrança. */
  private PaymentCheckQueue questions() {
    return (PaymentCheckQueue)
        Proxy.newProxyInstance(
            PaymentCheckQueue.class.getClassLoader(),
            new Class<?>[] {PaymentCheckQueue.class},
            (proxy, method, arguments) -> {
              if (!method.getName().equals("reopen")) {
                throw new AssertionError("A purchase never calls " + method.getName());
              }
              events.add("ask again about " + arguments[1]);
              return null;
            });
  }

  /** Responde só o que a compra pergunta, e falha em qualquer outro método. */
  private NotifiedCharges announcedCharges() {
    return (NotifiedCharges)
        Proxy.newProxyInstance(
            NotifiedCharges.class.getClassLoader(),
            new Class<?>[] {NotifiedCharges.class},
            (proxy, method, arguments) -> {
              if (method.getName().equals("announce")) {
                events.add("follow " + ((ProviderReference) arguments[2]).value());
                return arguments[3].equals(5);
              }
              if (!method.getName().equals("unsettled")) {
                throw new AssertionError("A purchase never calls " + method.getName());
              }
              assertThat(arguments[0]).isEqualTo(TENANT);
              events.add("read announced charges");
              return announced.stream().map(at -> new AnnouncedCharge(REFERENCE, at)).toList();
            });
  }

  /** A pergunta muda o pagamento guardado como a confirmação de verdade faria. */
  private Function<ConfirmPaymentCommand, ConfirmationOutcome> theProviderShows(
      Function<Payment, Optional<Payment>> observation) {
    return question -> {
      Payment open = store.of(question.paymentId()).payment();
      store.replace(observation.apply(open).orElseThrow());
      return ConfirmationOutcome.CLOSED_UNPAID;
    };
  }

  private static Payment confirmed(Payment open) {
    ReceivedMoney money = new ReceivedMoney(open.id(), REFERENCE, open.terms().price());
    return ((Settlement.Confirmed) open.settle(money, NOW)).payment();
  }

  private final class RecordingGateway implements PaymentGateway {

    @Override
    public PaymentEnvironment environment() {
      throw new AssertionError("A purchase does not depend on the environment");
    }

    @Override
    public PaymentProvider provider() {
      return PaymentProvider.SIMULATED;
    }

    @Override
    public Set<PaymentMethod> methods() {
      return methods;
    }

    @Override
    public boolean needsCard(PaymentMethod method) {
      return withCard.contains(method);
    }

    @Override
    public Optional<CardAuthenticationSession> openCardAuthentication() {
      throw new AssertionError("A purchase brings its card already authenticated");
    }

    @Override
    public Optional<CardPublicKey> cardPublicKey() {
      throw new AssertionError("A purchase brings its card already encrypted");
    }

    @Override
    public ChargeOutcome requestCharge(Payment payment, Payer payer) {
      assertThat(payer.document()).isEqualTo(SyntheticPayer.PAYER.document());
      assertThat(events).last().as("no transaction is open").isEqualTo("commit");
      events.add("ask provider");
      asked = payment;
      DefaultCreatePaymentUseCaseTest.this.payer = payer;
      return provider.apply(payment);
    }

    @Override
    public ChargeObservation findCharge(ProviderReference reference) {
      throw new AssertionError("A purchase asks about a charge only through the confirmation");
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
        if (losesTheAnswerOfTheNextCommit) {
          losesTheAnswerOfTheNextCommit = false;
          throw new TransactionOutcomeUnknownException(
              new IllegalStateException("connection lost"));
        }
        return result;
      } catch (TransactionOutcomeUnknownException doubt) {
        throw doubt;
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
