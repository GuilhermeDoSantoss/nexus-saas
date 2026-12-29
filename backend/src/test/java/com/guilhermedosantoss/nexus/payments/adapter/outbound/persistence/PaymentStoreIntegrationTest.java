package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Payments on PostgreSQL, as the runtime role ({@code PAY-02}): what is stored is what the domain
 * decided, a repeated or concurrent request never leaves a second charge, a change applies only to
 * the version read, an outcome is never undone, the history is written by the database and money
 * that does not fit is recorded once. What the application must never do is refused by the
 * database, not only avoided by the code.
 */
@IntegrationTest
class PaymentStoreIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final Duration WAIT_LIMIT = Duration.ofSeconds(20);
  private static final PurchaseTerms TERMS = new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30);
  private static final PixCode PIX_CODE = new PixCode("codigo de pagamento de teste");

  @Autowired private PaymentStore payments;
  @Autowired private PaymentDivergenceLog divergences;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private IdentityId ownerOfA;
  private IdentityId ownerOfB;

  @BeforeEach
  void twoOrganizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = scenario.organization("Pagamentos A");
    b = scenario.organization("Pagamentos B");
    ownerOfA = owner(a);
    ownerOfB = owner(b);
  }

  // ------------------------------------------------------------------------------ what is stored

  /** What comes back is the payment that the domain created, found in the three ways. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aPaymentIsBornCreatedAtVersionZeroAndIsReadBackAsTheDomainMadeIt(PaymentMethod method) {
    Payment created = payment(a, ownerOfA, method);
    IdempotencyKey key = newKey();

    StoredPayment stored = inA(() -> insert(created, key)).orElseThrow();

    assertThat(stored.payment()).usingRecursiveComparison().isEqualTo(created);
    assertThat(stored.payment().status()).isEqualTo(PaymentStatus.CREATED);
    assertThat(stored.provider()).isEqualTo(PaymentProvider.SIMULATED);
    assertThat(stored.fingerprint()).isEqualTo(PurchaseFingerprint.of(PaidPlan.PRO, method));
    assertThat(stored.version()).isZero();
    assertThat(stored.pixCode()).isEmpty();
    assertThat(stored.updatedAt()).isEqualTo(stored.createdAt());
    assertStored(inA(() -> payments.find(a, created.id())), stored);
    assertStored(inA(() -> payments.findByKey(a, key)), stored);
    assertStored(inA(() -> payments.findOpen(a)), stored);
  }

  /**
   * The life of a Pix, step by step: each change moves the version by one, the code stays while the
   * Pix can be paid and is erased with the outcome, and each status leaves one line of history with
   * the version and the instant of the payment.
   */
  @Test
  void aPixIsPaidAndItsCodeIsErasedWithTheOutcome() throws SQLException {
    StoredPayment created = store(PaymentMethod.PIX);
    Instant deadline = created.payment().expiresAt().orElseThrow().plusSeconds(1);
    ProviderReference reference = newReference();

    StoredPayment waiting =
        change(
            created,
            moved(created, p -> p.identifyAs(reference), p -> p.awaitPayer(deadline)),
            PIX_CODE);
    assertThat(waiting.payment().status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(waiting.payment().providerReference()).contains(reference);
    assertThat(waiting.payment().expiresAt()).contains(deadline);
    assertThat(waiting.pixCode()).contains(PIX_CODE);

    StoredPayment processing = change(waiting, moved(waiting, Payment::startProcessing), null);
    assertThat(processing.pixCode()).as("nothing learned keeps the code").contains(PIX_CODE);

    Instant paidAt = deadline.minusSeconds(60);
    Settlement settlement =
        processing
            .payment()
            .settle(new ReceivedMoney(created.payment().id(), reference, TERMS.price()), paidAt);
    StoredPayment confirmed =
        change(processing, ((Settlement.Confirmed) settlement).payment(), null);

    assertThat(confirmed.payment().status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(confirmed.payment().confirmedAt()).contains(paidAt);
    assertThat(confirmed.pixCode()).isEmpty();
    assertThat(List.of(waiting.version(), processing.version(), confirmed.version()))
        .containsExactly(1L, 2L, 3L);
    assertStored(inA(() -> payments.find(a, created.payment().id())), confirmed);
    assertThat(inA(() -> payments.findOpen(a))).isEmpty();
    assertThat(history(created))
        .containsExactly(
            "0 - CREATED",
            "1 CREATED AWAITING_PAYMENT",
            "2 AWAITING_PAYMENT PROCESSING",
            "3 PROCESSING CONFIRMED");
  }

  /**
   * No outcome keeps the organization blocked. Not even the confirmation: a new period is bought
   * when the paid one ends.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CONFIRMED", "DECLINED", "EXPIRED", "CANCELED"})
  void anOutcomeFreesTheOrganizationForAnotherPayment(PaymentStatus outcome) {
    StoredPayment first = store(PaymentMethod.PIX);

    StoredPayment finished = finish(first, outcome);

    assertThat(finished.payment().status()).isEqualTo(outcome);
    assertThat(finished.pixCode()).isEmpty();
    assertThat(inA(() -> payments.findOpen(a))).isEmpty();
    assertThat(store(PaymentMethod.CREDIT_CARD).payment().status())
        .isEqualTo(PaymentStatus.CREATED);
  }

  /**
   * Learning the identifier without changing the status moves the version, so a decision taken on
   * the older version is refused, and writes no history.
   */
  @Test
  void learningTheReferenceIsAChangeWithoutAStatus() throws SQLException {
    StoredPayment processing = finishable(PaymentMethod.CREDIT_CARD);

    StoredPayment identified =
        change(processing, moved(processing, p -> p.identifyAs(newReference())), null);

    assertThat(identified.version()).isEqualTo(processing.version() + 1);
    assertThat(identified.payment().status()).isEqualTo(PaymentStatus.PROCESSING);
    assertThat(history(processing)).containsExactly("0 - CREATED", "1 CREATED PROCESSING");
  }

  /**
   * The code of a Pix can arrive after a notification has already moved the payment: it is stored
   * with the payment as it was read, and writes no history.
   */
  @Test
  void aCodeThatArrivesLateIsStoredWithThePaymentAsItWasRead() throws SQLException {
    StoredPayment created = store(PaymentMethod.PIX);
    StoredPayment waiting = change(created, waitingForPayer(created), null);

    StoredPayment withCode = change(waiting, waiting.payment(), PIX_CODE);

    assertThat(withCode.pixCode()).contains(PIX_CODE);
    assertThat(withCode.payment()).usingRecursiveComparison().isEqualTo(waiting.payment());
    assertThat(withCode.version()).isEqualTo(waiting.version() + 1);
    assertThat(history(created)).containsExactly("0 - CREATED", "1 CREATED AWAITING_PAYMENT");
  }

  /**
   * The deadline is the provider's, whose clock is not ours; and the confirmation is dated by a
   * transaction that may have begun before the payment was created. Instants that look out of order
   * are stored: refusing them would lose the only trace of a charge that exists there.
   */
  @Test
  void instantsThatLookOutOfOrderAreStillRecorded() {
    StoredPayment created = store(PaymentMethod.PIX);
    Instant past = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofDays(1));
    ProviderReference reference = newReference();

    StoredPayment waiting =
        change(
            created,
            moved(created, p -> p.identifyAs(reference), p -> p.awaitPayer(past)),
            PIX_CODE);
    Settlement settlement =
        waiting
            .payment()
            .settle(new ReceivedMoney(created.payment().id(), reference, TERMS.price()), past);
    StoredPayment confirmed = change(waiting, ((Settlement.Confirmed) settlement).payment(), null);

    assertThat(confirmed.payment().expiresAt()).contains(past);
    assertThat(confirmed.payment().confirmedAt()).contains(past);
  }

  // ------------------------------------------------------------------- one charge per request

  /**
   * A key identifies one attempt forever, also after its payment is finished: the repetition finds
   * the original payment and what it asked for. The same key in another organization is another
   * attempt.
   */
  @Test
  void aRepeatedKeyStoresNothingAndFindsTheOriginal() throws SQLException {
    IdempotencyKey key = newKey();
    Payment first = payment(a, ownerOfA, PaymentMethod.CREDIT_CARD);
    StoredPayment stored = inA(() -> insert(first, key)).orElseThrow();
    StoredPayment declined = change(stored, moved(stored, Payment::decline), null);

    assertThat(inA(() -> insert(payment(a, ownerOfA, PaymentMethod.PIX), key))).isEmpty();

    assertStored(inA(() -> payments.findByKey(a, key)), declined);
    assertThat(paymentsOf(a)).isEqualTo(1);
    assertThat(inB(() -> insert(payment(b, ownerOfB, PaymentMethod.PIX), key))).isPresent();
    assertThat(inB(() -> payments.findByKey(b, key)).orElseThrow().payment().tenantId())
        .isEqualTo(b);
  }

  /**
   * While a payment has no outcome the organization cannot have another, whatever the method and
   * whoever asks; and the transaction that was told so can go on and find the one that is open. The
   * case that matters most is a card in {@code PROCESSING}: it may have been paid.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CREATED", "AWAITING_PAYMENT", "PROCESSING"})
  void anOrganizationHasOneOpenPaymentAtATime(PaymentStatus status) throws SQLException {
    StoredPayment open = open(status);
    IdentityId anotherOwner = owner(a);

    Optional<StoredPayment> found =
        inA(() -> {
          assertThat(insert(payment(a, anotherOwner, PaymentMethod.CREDIT_CARD), newKey()))
              .isEmpty();
          return payments.findOpen(a);
        });

    assertStored(found, open);
    assertThat(paymentsOf(a)).isEqualTo(1);
    assertThat(inB(() -> insert(payment(b, ownerOfB, PaymentMethod.PIX), newKey()))).isPresent();
  }

  /**
   * Two requests at the same time: the second waits for the first to end. If the first commits the
   * second stores nothing and finds it; if the first fails, the second is the one that is stored.
   */
  @ParameterizedTest
  @EnumSource(Ending.class)
  void aConcurrentRequestWaitsForTheFirstToEnd(Ending ending) throws Exception {
    CountDownLatch inserted = new CountDownLatch(1);
    CountDownLatch end = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> first =
          pool.submit(() ->
              inA(() -> {
                boolean stored =
                    insert(payment(a, ownerOfA, PaymentMethod.PIX), newKey()).isPresent();
                inserted.countDown();
                await(end);
                if (ending == Ending.ROLLBACK) {
                  throw new IllegalStateException("the first request fails");
                }
                return stored;
              }));
      await(inserted);
      Future<Boolean> second =
          pool.submit(() ->
              inA(() ->
                  insert(payment(a, ownerOfA, PaymentMethod.CREDIT_CARD), newKey()).isPresent()));
      awaitLockWaiter("%insert into public.payments%");
      end.countDown();

      Throwable failureOfFirst = catchThrowable(() -> assertThat(result(first)).isTrue());
      assertThat(failureOfFirst != null).isEqualTo(ending == Ending.ROLLBACK);
      assertThat(result(second)).isEqualTo(ending == Ending.ROLLBACK);
      assertThat(paymentsOf(a)).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
  }

  /**
   * A request that arrives while the open payment is being confirmed waits for that transaction. If
   * it commits, the request <em>is stored</em>, although the organization has just paid: that is
   * why the caller reads the paid period after inserting. If it fails, the payment is still open.
   */
  @ParameterizedTest
  @EnumSource(Ending.class)
  void aRequestWaitsForTheConfirmationOfTheOpenPayment(Ending ending) throws Exception {
    StoredPayment open = open(PaymentStatus.AWAITING_PAYMENT);
    CountDownLatch confirmed = new CountDownLatch(1);
    CountDownLatch end = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> confirmation =
          pool.submit(() ->
              inA(() -> {
                Payment paid = outcomeOf(open, PaymentStatus.CONFIRMED);
                payments.update(paid, Optional.empty(), open.version()).orElseThrow();
                confirmed.countDown();
                await(end);
                if (ending == Ending.ROLLBACK) {
                  throw new IllegalStateException("the confirmation fails");
                }
                return true;
              }));
      await(confirmed);
      Future<Boolean> request =
          pool.submit(() ->
              inA(() ->
                  insert(payment(a, ownerOfA, PaymentMethod.CREDIT_CARD), newKey()).isPresent()));
      awaitLockWaiter("%insert into public.payments%");
      end.countDown();

      Throwable failure = catchThrowable(() -> assertThat(result(confirmation)).isTrue());
      assertThat(failure != null).isEqualTo(ending == Ending.ROLLBACK);
      assertThat(result(request)).isEqualTo(ending == Ending.COMMIT);
    } finally {
      pool.shutdownNow();
    }
  }

  /**
   * A caller that bounded its lock waits gets, from both writes, the failure that the HTTP edge
   * answers as temporary, and not as a defect.
   */
  @Test
  void aBoundedWaitEndsAsATransientFailure() throws Exception {
    StoredPayment open = open(PaymentStatus.AWAITING_PAYMENT);
    Payment confirmed = outcomeOf(open, PaymentStatus.CONFIRMED);
    Payment another = payment(a, ownerOfA, PaymentMethod.CREDIT_CARD);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch end = new CountDownLatch(1);
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<Boolean> holder =
          pool.submit(() ->
              inA(() -> {
                payments.update(confirmed, Optional.empty(), open.version()).orElseThrow();
                held.countDown();
                await(end);
                return true;
              }));
      await(held);

      List<Supplier<Optional<StoredPayment>>> writes =
          List.of(
              () -> insert(another, newKey()),
              () -> payments.update(confirmed, Optional.empty(), open.version()));
      for (Supplier<Optional<StoredPayment>> write : writes) {
        assertThatThrownBy(() ->
                inA(() -> {
                  runtime.sql("set local lock_timeout = '200ms'").update();
                  return write.get();
                }))
            .isInstanceOf(CannotAcquireLockException.class);
      }
      end.countDown();
      assertThat(result(holder)).isTrue();
    } finally {
      pool.shutdownNow();
    }
  }

  private enum Ending {
    COMMIT,
    ROLLBACK
  }

  /** Eight simultaneous sends of the same request: one payment, and everyone can find it. */
  @Test
  void eightSimultaneousSendsOfOneRequestLeaveOnePayment() throws Exception {
    IdempotencyKey key = newKey();

    List<UUID> answers =
        simultaneously(
            8,
            () ->
                inA(() ->
                    insert(payment(a, ownerOfA, PaymentMethod.PIX), key)
                        .or(() -> payments.findByKey(a, key))
                        .orElseThrow()
                        .payment()
                        .id()
                        .value()));

    assertThat(answers).hasSize(8);
    assertThat(answers.stream().distinct()).hasSize(1);
    assertThat(paymentsOf(a)).isEqualTo(1);
  }

  // ----------------------------------------------------------------------- one change per version

  /** Eight confirmations decided on the same version: one is stored, the others are told so. */
  @Test
  void simultaneousConfirmationsOfTheSameVersionStoreOne() throws Exception {
    StoredPayment open = finishable(PaymentMethod.CREDIT_CARD);
    StoredPayment identified = change(open, moved(open, p -> p.identifyAs(newReference())), null);
    Payment confirmed = settled(identified);

    List<Boolean> stored =
        simultaneously(
            8,
            () ->
                inA(() ->
                    payments
                        .update(confirmed, Optional.empty(), identified.version())
                        .isPresent()));

    assertThat(stored).hasSize(8).containsOnlyOnce(true);
    assertThat(history(open))
        .containsExactly("0 - CREATED", "1 CREATED PROCESSING", "3 PROCESSING CONFIRMED");
  }

  // --------------------------------------------------------------------- what is never undone

  /**
   * The database accepts exactly the transitions of the domain, in the 49 pairs, even from a writer
   * that skips it: a step left out would stay in the history forever.
   */
  @Test
  void theDatabaseKnowsTheSameTransitionsAsTheDomain() throws SQLException {
    List<String> differences = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      superuser.setAutoCommit(false);
      for (PaymentStatus from : PaymentStatus.values()) {
        for (PaymentStatus to : PaymentStatus.values()) {
          String answer = transition(superuser, from, to);
          superuser.rollback();
          String expected =
              from == to || from.allowsTransitionTo(to)
                  ? "accepted"
                  : from.isTerminal() ? "payments_outcome_is_final" : "payments_transition_exists";
          if (!answer.equals(expected)) {
            differences.add(from + " to " + to + ": " + answer + ", expected " + expected);
          }
        }
      }
    }
    assertThat(differences).isEmpty();
  }

  /** Stores a Pix directly in one status and moves it to another; what the database answered. */
  private String transition(Connection superuser, PaymentStatus from, PaymentStatus to)
      throws SQLException {
    UUID id = UUID.randomUUID();
    try (PreparedStatement insert =
            superuser.prepareStatement(
                "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
                    + " amount_cents, currency, method, status, provider, provider_reference,"
                    + " idempotency_key, payload_hash, expires_at, confirmed_at) values (?, ?, ?,"
                    + " 'PRO', 30, 4990, 'BRL', 'PIX', ?, 'SIMULATED', ?, ?, repeat('0', 64),"
                    + " now(), case when ? = 'CONFIRMED' then now() end)");
        PreparedStatement update =
            superuser.prepareStatement(
                "update public.payments set status = ?, confirmed_at ="
                    + " case when ? = 'CONFIRMED' then coalesce(confirmed_at, now()) end"
                    + " where id = ?")) {
      insert.setObject(1, a.value());
      insert.setObject(2, id);
      insert.setObject(3, ownerOfA.value());
      insert.setString(4, from.name());
      insert.setString(5, "SIM-" + id);
      insert.setString(6, id.toString());
      insert.setString(7, from.name());
      insert.executeUpdate();
      update.setString(1, to.name());
      update.setString(2, to.name());
      update.setObject(3, id);
      Throwable refused = catchThrowable(update::executeUpdate);
      return refused == null ? "accepted" : constraint(refused);
    }
  }

  /**
   * A finished payment stays finished, even for a writer that skips the domain; what it may still
   * learn is the identifier of its charge, once.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void anOutcomeIsFinalAndTheReferenceIsLearnedOnce(PaymentStatus outcome) {
    StoredPayment finished = finishWithoutReference(outcome);
    UUID id = finished.payment().id().value();

    for (String change :
        List.of(
            "update public.payments set status = 'PROCESSING' where id = ?",
            "update public.payments set status = 'CONFIRMED', confirmed_at = now(),"
                + " provider_reference = 'x' where id = ?",
            "update public.payments set expires_at = now() where id = ?")) {
      assertThat(refusal(change, id)).as(change).isEqualTo("payments_outcome_is_final");
    }

    ProviderReference late = newReference();
    StoredPayment identified = change(finished, moved(finished, p -> p.identifyAs(late)), null);
    assertThat(identified.payment().status()).isEqualTo(outcome);
    assertThat(identified.payment().providerReference()).contains(late);
    assertThat(refusal("update public.payments set provider_reference = 'OTHER' where id = ?", id))
        .isEqualTo("payments_provider_reference_is_final");
    assertThat(refusal("update public.payments set provider_reference = null where id = ?", id))
        .isEqualTo("payments_provider_reference_is_final");
  }

  /** The confirmation of a payment is as final as its status: its instant never moves. */
  @Test
  void theInstantOfAConfirmationNeverMoves() {
    StoredPayment confirmed = confirm(finishable(PaymentMethod.DEBIT_CARD));

    assertThat(
            refusal(
                "update public.payments set confirmed_at = now() where id = ?",
                confirmed.payment().id().value()))
        .isEqualTo("payments_outcome_is_final");
  }

  /**
   * A charge of a provider belongs to one payment, in any organization: what a notification names
   * has one owner. The same text given by another provider is another charge.
   */
  @Test
  void aChargeOfTheProviderBelongsToOnePayment() {
    ProviderReference reference = newReference();
    StoredPayment ofA = finishable(PaymentMethod.CREDIT_CARD);
    change(ofA, moved(ofA, p -> p.identifyAs(reference)), null);
    StoredPayment ofB =
        inB(() -> insert(payment(b, ownerOfB, PaymentMethod.CREDIT_CARD), newKey())).orElseThrow();
    Payment claimed = moved(ofB, Payment::startProcessing, p -> p.identifyAs(reference));

    Throwable refused =
        catchThrowable(() -> inB(() -> payments.update(claimed, Optional.empty(), 0)));

    assertThat(constraint(refused)).isEqualTo("payments_provider_reference_once");
    StoredPayment ofAnotherProvider =
        inOrganization(
                scenario.organization("Pagamentos C"),
                context ->
                    payments.insert(
                        payment(
                            context.tenantId(), context.identityId(), PaymentMethod.CREDIT_CARD),
                        PaymentProvider.PAGBANK,
                        newKey(),
                        PurchaseFingerprint.of(PaidPlan.PRO, PaymentMethod.CREDIT_CARD)))
            .orElseThrow();
    TenantId c = ofAnotherProvider.payment().tenantId();
    assertThat(
            transactions.execute(
                new TenantContext(c, ofAnotherProvider.payment().requestedBy()),
                () ->
                    payments.update(
                        moved(
                            ofAnotherProvider,
                            Payment::startProcessing,
                            p -> p.identifyAs(reference)),
                        Optional.empty(),
                        0)))
        .hasValueSatisfying(
            stored -> assertThat(stored.provider()).isEqualTo(PaymentProvider.PAGBANK));
  }

  // ------------------------------------------------------------------- what is never written

  /**
   * What was bought, by whom, for how much and with which key is never changed by the application,
   * a payment is never born in another status, and no record is deleted.
   */
  @Test
  void theRuntimeRoleCannotWriteWhatIsNotTheApplications() {
    store(PaymentMethod.PIX);
    for (String statement :
        List.of(
            "update public.payments set tenant_id = tenant_id",
            "update public.payments set id = id",
            "update public.payments set requested_by = requested_by",
            "update public.payments set plan_code = plan_code",
            "update public.payments set period_days = 3650",
            "update public.payments set amount_cents = 1",
            "update public.payments set currency = currency",
            "update public.payments set method = method",
            "update public.payments set provider = provider",
            "update public.payments set idempotency_key = idempotency_key",
            "update public.payments set payload_hash = payload_hash",
            "update public.payments set version = 7",
            "update public.payments set created_at = now()",
            "update public.payments set updated_at = now()",
            "delete from public.payments",
            "truncate public.payments cascade",
            "insert into public.payments (tenant_id, id, status) values ('"
                + a
                + "', gen_random_uuid(), 'CONFIRMED')",
            "select * from public.payment_status_changes",
            "update public.payment_status_changes set to_status = 'CONFIRMED'",
            "delete from public.payment_status_changes",
            "select * from public.payment_divergences",
            "update public.payment_divergences set reason = 'LATE_PAYMENT'",
            "delete from public.payment_divergences")) {
      Throwable refused = catchThrowable(() -> inA(() -> runtime.sql(statement).update()));
      assertThat(sqlState(refused)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * The runtime role holds the {@code INSERT} on the history because the trigger writes with its
   * rights; a statement of its own is refused, so the history cannot say what did not happen.
   */
  @Test
  void theHistoryCannotBeWrittenByAStatement() throws SQLException {
    StoredPayment stored = store(PaymentMethod.PIX);

    Throwable refused =
        catchThrowable(() ->
            inA(() ->
                runtime
                    .sql(
                        "insert into public.payment_status_changes (tenant_id, payment_id,"
                            + " version, from_status, to_status, changed_at)"
                            + " values (:tenant, :payment, 1, 'CREATED', 'CONFIRMED', now())")
                    .param("tenant", a.value())
                    .param("payment", stored.payment().id().value())
                    .update()));

    assertThat(sqlState(refused)).isEqualTo(INSUFFICIENT_PRIVILEGE);
    assertThat(refused).rootCause().hasMessageContaining("payment_status_changes keeps financial");
    assertThat(history(stored)).containsExactly("0 - CREATED");
  }

  /** Not even a privileged session deletes a payment or rewrites its history and divergences. */
  @Test
  void aPrivilegedSessionCannotRemoveOrRewriteTheRecords() {
    StoredPayment stored = store(PaymentMethod.PIX);
    inA(() -> divergences.register(a, late(stored, 4990)));
    UUID id = stored.payment().id().value();
    for (String statement :
        List.of(
            "delete from public.payments where id = ?",
            "update public.payment_status_changes set changed_at = now() where payment_id = ?",
            "delete from public.payment_status_changes where payment_id = ?",
            "update public.payment_divergences set amount_cents = 1 where payment_id = ?",
            "delete from public.payment_divergences where payment_id = ?")) {
      assertThatThrownBy(() -> superuser(statement, id))
          .as(statement)
          .hasMessageContaining("keeps financial records")
          .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }
    for (String table : List.of("payments", "payment_status_changes", "payment_divergences")) {
      assertThatThrownBy(() -> superuser("truncate public." + table + " cascade"))
          .as(table)
          .hasMessageContaining(table + " keeps financial records: TRUNCATE refused");
    }
  }

  /**
   * The constraints repeat the invariants of the domain, for a writer that skips it. Both payments
   * are in {@code PROCESSING}, from where every outcome is a transition that exists.
   */
  @Test
  void theConstraintsRefuseWhatTheDomainRefuses() {
    UUID pix = finishable(PaymentMethod.PIX).payment().id().value();
    StoredPayment ofB =
        inB(() -> insert(payment(b, ownerOfB, PaymentMethod.CREDIT_CARD), newKey())).orElseThrow();
    inB(() -> payments.update(moved(ofB, Payment::startProcessing), Optional.empty(), 0));
    UUID card = ofB.payment().id().value();
    Map<String, String> ofPix =
        Map.ofEntries(
            Map.entry("amount_cents = 0", "payments_amount_positive"),
            Map.entry("currency = 'USD'", "payments_currency_valid"),
            Map.entry("period_days = 0", "payments_period_positive"),
            Map.entry("plan_code = 'FREE'", "payments_plan_is_paid"),
            Map.entry("plan_code = 'GOLD'", "payments_plan_fkey"),
            Map.entry("method = 'BOLETO', expires_at = null", "payments_method_valid"),
            Map.entry("status = 'PAID'", "payments_status_valid"),
            Map.entry("provider = 'OTHER'", "payments_provider_valid"),
            Map.entry("provider_reference = 'a/b'", "payments_provider_reference_valid"),
            Map.entry("idempotency_key = 'short'", "payments_idempotency_key_valid"),
            Map.entry("payload_hash = 'abc'", "payments_payload_hash_valid"),
            Map.entry("expires_at = null", "payments_only_pix_has_deadline"),
            Map.entry("status = 'AWAITING_PAYMENT'", "payments_payable_has_reference"),
            Map.entry(
                "status = 'CONFIRMED', confirmed_at = now()", "payments_payable_has_reference"),
            Map.entry(
                "status = 'CONFIRMED', provider_reference = 'x'",
                "payments_confirmation_consistent"),
            Map.entry("confirmed_at = now()", "payments_confirmation_consistent"),
            Map.entry("pix_code = ''", "payments_pix_code_only_while_open"),
            Map.entry("pix_code = repeat('x', 1025)", "payments_pix_code_only_while_open"),
            Map.entry("pix_code = 'x', status = 'DECLINED'", "payments_pix_code_only_while_open"));
    ofPix.forEach((change, constraint) ->
        assertThat(refusal("update public.payments set " + change + " where id = ?", pix))
            .as(change)
            .isEqualTo(constraint));
    Map<String, String> ofCard =
        Map.of(
            "expires_at = now()", "payments_only_pix_has_deadline",
            "status = 'EXPIRED'", "payments_only_pix_waits_or_expires",
            "status = 'AWAITING_PAYMENT', provider_reference = 'x'",
                "payments_only_pix_waits_or_expires",
            "pix_code = 'x'", "payments_pix_code_only_while_open");
    ofCard.forEach((change, constraint) ->
        assertThat(refusal("update public.payments set " + change + " where id = ?", card))
            .as(change)
            .isEqualTo(constraint));
  }

  /** A payment belongs to a member of its own organization. */
  @Test
  void whoAsksIsAMemberOfTheOrganizationThatPays() {
    Throwable refused =
        catchThrowable(() -> inA(() -> insert(payment(a, ownerOfB, PaymentMethod.PIX), newKey())));

    assertThat(constraint(refused)).isEqualTo("payments_requested_by_fkey");
  }

  /**
   * No column is meant for data of the payer or of a card (ADR-007, section 10): the columns of the
   * three tables are a closed list. A new one fails here, to be looked at with that question. What
   * is written in the columns that exist is the business of their value objects.
   */
  @Test
  void noColumnIsMeantForDataOfThePayer() throws SQLException {
    assertThat(
            query(
                "select table_name || ': ' || string_agg(column_name, ' ' order by column_name)"
                    + " from information_schema.columns where table_schema = 'public'"
                    + " and table_name like 'payment%' group by table_name order by table_name"))
        .containsExactly(
            "payment_divergences: amount_cents currency detected_at id payment_id"
                + " provider_reference reason tenant_id",
            "payment_status_changes: changed_at from_status payment_id tenant_id to_status"
                + " version",
            "payments: amount_cents confirmed_at created_at currency expires_at id"
                + " idempotency_key method payload_hash period_days pix_code plan_code provider"
                + " provider_reference requested_by status tenant_id updated_at version");
  }

  // ------------------------------------------------------------------------------- divergences

  /**
   * The same money is recorded once, with the first reason: the provider shows it every time it is
   * asked, and only the first time is news. Another amount, currency or charge is other money.
   */
  @Test
  void moneyThatDoesNotFitIsRecordedOnceWithTheFirstReason() throws SQLException {
    StoredPayment stored = store(PaymentMethod.PIX);
    PaymentId id = stored.payment().id();
    ProviderReference reference = newReference();
    Settlement.Divergent mismatch =
        divergent(DivergenceReason.AMOUNT_MISMATCH, id, reference, Money.brl(4000));
    Settlement.Divergent laterReason =
        divergent(DivergenceReason.LATE_PAYMENT, id, reference, Money.brl(4000));

    assertThat(inA(() -> divergences.register(a, mismatch))).isTrue();
    assertThat(inA(() -> divergences.register(a, mismatch))).isFalse();
    assertThat(inA(() -> divergences.register(a, laterReason))).isFalse();
    assertThat(
            inA(() ->
                divergences.register(
                    a,
                    divergent(DivergenceReason.AMOUNT_MISMATCH, id, reference, Money.brl(4001)))))
        .isTrue();
    assertThat(
            inA(() ->
                divergences.register(
                    a,
                    divergent(
                        DivergenceReason.AMOUNT_MISMATCH,
                        id,
                        reference,
                        new Money(4000, Currency.getInstance("USD"))))))
        .isTrue();
    assertThat(
            inA(() ->
                divergences.register(
                    a,
                    divergent(
                        DivergenceReason.ANOTHER_CHARGE, id, newReference(), Money.brl(4000)))))
        .isTrue();

    assertThat(
            query(
                "select reason || ' ' || amount_cents || ' ' || currency"
                    + " from public.payment_divergences where payment_id = '"
                    + id.value()
                    + "' order by detected_at"))
        .containsExactly(
            "AMOUNT_MISMATCH 4000 BRL",
            "AMOUNT_MISMATCH 4001 BRL",
            "AMOUNT_MISMATCH 4000 USD",
            "ANOTHER_CHARGE 4000 BRL");
  }

  /** Every reason that the domain gives can be stored: a new one needs a migration first. */
  @ParameterizedTest
  @EnumSource(DivergenceReason.class)
  void everyReasonOfTheDomainCanBeStored(DivergenceReason reason) {
    PaymentId id = store(PaymentMethod.PIX).payment().id();

    assertThat(
            inA(() ->
                divergences.register(a, divergent(reason, id, newReference(), Money.brl(100)))))
        .isTrue();
  }

  /** Eight readings of the same money at the same time: it is news for one of them. */
  @Test
  void simultaneousReadingsOfTheSameMoneyRecordItOnce() throws Exception {
    Settlement.Divergent money = late(store(PaymentMethod.PIX), 4990);

    assertThat(simultaneously(8, () -> inA(() -> divergences.register(a, money))))
        .hasSize(8)
        .containsOnlyOnce(true);
  }

  // ------------------------------------------------------------------------------- misuse

  /** Outside a transaction of the organization nothing is read or written. */
  @Test
  void everyMethodNeedsATransactionOfTheOrganization() {
    StoredPayment stored = store(PaymentMethod.PIX);
    PaymentId id = stored.payment().id();
    List<Runnable> uses =
        List.of(
            () -> payments.find(a, id),
            () -> payments.findByKey(a, newKey()),
            () -> payments.findOpen(a),
            () -> payments.update(stored.payment(), Optional.empty(), 0),
            () -> insert(payment(a, ownerOfA, PaymentMethod.PIX), newKey()),
            () -> divergences.register(a, late(stored, 4990)));
    for (Runnable use : uses) {
      assertThatThrownBy(use::run).isInstanceOf(TenantTransactionViolationException.class);
      assertThatThrownBy(() ->
              inB(() -> {
                use.run();
                return null;
              }))
          .isInstanceOf(TenantTransactionViolationException.class);
    }
  }

  /** The insert does not store a status or a reference, so a payment that has one is refused. */
  @Test
  void onlyAPaymentThatWasJustCreatedIsInserted() {
    Payment processing =
        payment(a, ownerOfA, PaymentMethod.CREDIT_CARD).startProcessing().orElseThrow();
    Payment identified =
        payment(a, ownerOfA, PaymentMethod.PIX).identifyAs(newReference()).orElseThrow();

    for (Payment payment : List.of(processing, identified)) {
      assertThatThrownBy(() -> inA(() -> insert(payment, newKey())))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  // ------------------------------------------------------------------------------- scenario

  private static Payment payment(TenantId tenant, IdentityId requestedBy, PaymentMethod method) {
    Optional<Instant> deadline =
        method.waitsForPayer() ? Optional.of(now().plus(Duration.ofMinutes(30))) : Optional.empty();
    return Payment.create(tenant, requestedBy, TERMS, method, deadline);
  }

  /** The payment after each change, all of which must have changed it. */
  @SafeVarargs
  private static Payment moved(
      StoredPayment stored, Function<Payment, Optional<Payment>>... changes) {
    Payment payment = stored.payment();
    for (Function<Payment, Optional<Payment>> change : changes) {
      payment = change.apply(payment).orElseThrow();
    }
    return payment;
  }

  private Optional<StoredPayment> insert(Payment payment, IdempotencyKey key) {
    return payments.insert(
        payment,
        PaymentProvider.SIMULATED,
        key,
        PurchaseFingerprint.of(payment.terms().plan(), payment.method()));
  }

  private StoredPayment store(PaymentMethod method) {
    return inA(() -> insert(payment(a, ownerOfA, method), newKey())).orElseThrow();
  }

  /** The open payment of A in each status that has no outcome. */
  private StoredPayment open(PaymentStatus status) {
    return switch (status) {
      case CREATED -> store(PaymentMethod.PIX);
      case AWAITING_PAYMENT -> {
        StoredPayment created = store(PaymentMethod.PIX);
        yield change(created, waitingForPayer(created), PIX_CODE);
      }
      case PROCESSING -> finishable(PaymentMethod.CREDIT_CARD);
      default -> throw new IllegalArgumentException(status.name());
    };
  }

  /** A Pix whose charge exists at the provider, with the deadline that was asked for. */
  private static Payment waitingForPayer(StoredPayment created) {
    Instant deadline = created.payment().expiresAt().orElseThrow();
    return moved(created, p -> p.identifyAs(newReference()), p -> p.awaitPayer(deadline));
  }

  /** A payment that the provider is working on. */
  private StoredPayment finishable(PaymentMethod method) {
    StoredPayment stored = store(method);
    return change(stored, moved(stored, Payment::startProcessing), null);
  }

  private StoredPayment change(StoredPayment read, Payment changed, PixCode learned) {
    return inA(() -> payments.update(changed, Optional.ofNullable(learned), read.version()))
        .orElseThrow();
  }

  /** A Pix that waited for the payer, with its code, and reached {@code outcome}. */
  private StoredPayment finish(StoredPayment created, PaymentStatus outcome) {
    StoredPayment waiting = change(created, waitingForPayer(created), PIX_CODE);
    return change(waiting, outcomeOf(waiting, outcome), null);
  }

  /** A Pix whose answer was lost, so its charge was never identified, and that is finished. */
  private StoredPayment finishWithoutReference(PaymentStatus outcome) {
    StoredPayment processing = finishable(PaymentMethod.PIX);
    return change(processing, outcomeOf(processing, outcome), null);
  }

  private static Payment outcomeOf(StoredPayment open, PaymentStatus outcome) {
    return switch (outcome) {
      case CONFIRMED -> settled(open);
      case DECLINED -> moved(open, Payment::decline);
      case CANCELED -> moved(open, Payment::cancelVerified);
      case EXPIRED -> moved(open, p -> p.expire(p.expiresAt().orElseThrow().plusSeconds(1)));
      default -> throw new IllegalArgumentException(outcome.name());
    };
  }

  /** The payment confirmed by the exact money of its charge, which must be known. */
  private static Payment settled(StoredPayment open) {
    Payment payment = open.payment();
    ReceivedMoney money =
        new ReceivedMoney(
            payment.id(), payment.providerReference().orElseThrow(), payment.terms().price());
    return ((Settlement.Confirmed) payment.settle(money, now())).payment();
  }

  private StoredPayment confirm(StoredPayment open) {
    StoredPayment identified = change(open, moved(open, p -> p.identifyAs(newReference())), null);
    return change(identified, settled(identified), null);
  }

  private static Settlement.Divergent late(StoredPayment stored, long cents) {
    return divergent(
        DivergenceReason.LATE_PAYMENT,
        stored.payment().id(),
        new ProviderReference("LATE-" + stored.payment().id().value()),
        Money.brl(cents));
  }

  private static Settlement.Divergent divergent(
      DivergenceReason reason, PaymentId payment, ProviderReference reference, Money amount) {
    return new Settlement.Divergent(reason, new ReceivedMoney(payment, reference, amount));
  }

  private static IdempotencyKey newKey() {
    return IdempotencyKey.of(UUID.randomUUID().toString());
  }

  private static ProviderReference newReference() {
    return new ProviderReference("SIM-" + UUID.randomUUID());
  }

  /** PostgreSQL keeps microseconds: a finer instant would not come back equal. */
  private static Instant now() {
    return Instant.now().truncatedTo(ChronoUnit.MICROS);
  }

  private IdentityId owner(TenantId tenant) {
    IdentityId identity =
        identities
            .register(
                new ExternalIdentity(TestIdentityProvider.ISSUER, "payment-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, identity, MembershipRole.OWNER);
    return identity;
  }

  private <T> T inA(Supplier<T> work) {
    return transactions.execute(new TenantContext(a, ownerOfA), work);
  }

  private <T> T inB(Supplier<T> work) {
    return transactions.execute(new TenantContext(b, ownerOfB), work);
  }

  private <T> T inOrganization(TenantId tenant, Function<TenantContext, T> work) {
    TenantContext context = new TenantContext(tenant, owner(tenant));
    return transactions.execute(context, () -> work.apply(context));
  }

  // ------------------------------------------------------------------------------- concurrency

  private static <T> List<T> simultaneously(int times, Callable<T> work) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(times);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<T>> pending = new ArrayList<>();
      for (int i = 0; i < times; i++) {
        pending.add(
            pool.submit(() -> {
              await(start);
              return work.call();
            }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> one : pending) {
        results.add(result(one));
      }
      return results;
    } finally {
      pool.shutdownNow();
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

  private static void awaitLockWaiter(String statement) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    String waiting =
        "select 1 from pg_stat_activity where wait_event_type = 'Lock' and query like '"
            + statement
            + "'";
    while (query(waiting).isEmpty()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The second request never waited for the first");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  // ------------------------------------------------------------------------------- reading back

  /** Field by field: a payment is an entity and has no equality of its own. */
  private static void assertStored(Optional<StoredPayment> found, StoredPayment expected) {
    assertThat(found).get().usingRecursiveComparison().isEqualTo(expected);
  }

  private static long paymentsOf(TenantId tenant) throws SQLException {
    return query("select id from public.payments where tenant_id = '" + tenant + "'").size();
  }

  /**
   * The history of a payment, one line per change: version, from and to. A line whose instant is
   * not the one that the payment carries for that version, or that is before the previous line,
   * says so.
   */
  private static List<String> history(StoredPayment stored) throws SQLException {
    return query(
        "select h.version || ' ' || coalesce(h.from_status, '-') || ' ' || h.to_status"
            + " || case when h.version = 0 and h.changed_at <> p.created_at"
            + "   or h.version = p.version and h.changed_at <> p.updated_at"
            + "   or h.changed_at < lag(h.changed_at) over (order by h.version)"
            + "   then ' at another instant' else '' end"
            + " from public.payment_status_changes h"
            + " join public.payments p on p.tenant_id = h.tenant_id and p.id = h.payment_id"
            + " where h.payment_id = '"
            + stored.payment().id().value()
            + "' order by h.version");
  }

  private static List<String> query(String sql) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql);
        ResultSet rows = statement.executeQuery()) {
      List<String> values = new ArrayList<>();
      while (rows.next()) {
        values.add(rows.getString(1));
      }
      return values;
    }
  }

  /** The constraint that refuses the statement, sent by a session that no privilege stops. */
  private static String refusal(String sql, UUID payment) {
    return constraint(catchThrowable(() -> superuser(sql, payment)));
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = superuser.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }

  private static String constraint(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException sql && sql.getServerErrorMessage() != null) {
        return sql.getServerErrorMessage().getConstraint();
      }
    }
    return "no constraint in " + failure;
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && sql.getSQLState() != null) {
        return sql.getSQLState();
      }
    }
    return "no SQLException in " + failure;
  }
}
