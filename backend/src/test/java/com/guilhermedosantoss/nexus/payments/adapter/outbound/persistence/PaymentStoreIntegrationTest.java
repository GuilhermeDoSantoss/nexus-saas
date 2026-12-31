package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.await;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentContradictionLog.Answer;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
 * Pagamentos no PostgreSQL, com a role de runtime ({@code PAY-02}): o que fica gravado é o que o
 * domínio decidiu, um pedido repetido ou simultâneo nunca deixa uma segunda cobrança, uma mudança
 * só vale para a versão lida, um desfecho nunca é desfeito, o histórico é escrito pelo banco e o
 * dinheiro que não serve é registrado uma vez. O que a aplicação nunca pode fazer é recusado pelo
 * banco, e não só evitado pelo código.
 */
@IntegrationTest
class PaymentStoreIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final PurchaseTerms TERMS = new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30);
  private static final PixCode PIX_CODE = new PixCode("codigo de pagamento de teste");

  @Autowired private PaymentStore payments;
  @Autowired private PaymentDivergenceLog divergences;
  @Autowired private PaymentContradictionLog contradictions;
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

  // ------------------------------------------------------------------------------- o que é gravado

  /** O que volta é o pagamento que o domínio criou, encontrado das três formas. */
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
   * A vida de um Pix, passo a passo: cada mudança avança a versão em um, o código fica enquanto o
   * Pix pode ser pago e é apagado com o desfecho, e cada estado deixa uma linha de histórico com a
   * versão e o instante do pagamento.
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
   * Nenhum desfecho mantém a organização bloqueada. Nem a confirmação: um novo período é comprado
   * quando o que foi pago termina.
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
   * Conhecer o identificador sem mudar o estado avança a versão, então uma decisão tomada sobre a
   * versão anterior é recusada, e não escreve histórico.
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
   * O código de um Pix pode chegar depois de uma notificação já ter mudado o pagamento: ele é
   * gravado com o pagamento como foi lido, e não escreve histórico.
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
   * O prazo é do provedor, cujo relógio não é o nosso; e a confirmação leva a data de uma transação
   * que pode ter começado antes de o pagamento ser criado. Instantes que parecem fora de ordem são
   * gravados: recusá-los perderia o único rastro de uma cobrança que existe lá.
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

  // ----------------------------------------------------------------------- uma cobrança por pedido

  /**
   * Uma chave identifica uma tentativa para sempre, também depois de o pagamento terminar: a
   * repetição encontra o pagamento original e o que ele pediu. A mesma chave em outra organização é
   * outra tentativa.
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
   * Enquanto um pagamento não tem desfecho, a organização não pode ter outro, seja qual for o meio
   * e quem for que peça; e a transação que ouviu isso consegue continuar e encontrar o que está em
   * aberto. O caso que mais importa é um cartão em {@code PROCESSING}: ele pode ter sido pago.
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
   * Dois pedidos ao mesmo tempo: o segundo espera o primeiro terminar. Se o primeiro é confirmado,
   * o segundo não grava nada e o encontra; se o primeiro falha, é o segundo que fica gravado.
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
   * Um pedido que chega enquanto o pagamento em aberto está sendo confirmado espera por aquela
   * transação. Se ela é confirmada, o pedido <em>é gravado</em>, embora a organização tenha acabado
   * de pagar: é por isso que quem chama lê o período pago depois de inserir. Se ela falha, o
   * pagamento continua em aberto.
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
   * Quem limitou a própria espera por locks recebe, das duas escritas, a falha que a borda HTTP
   * responde como temporária, e não como defeito.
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

  /** Oito envios simultâneos do mesmo pedido: um pagamento, e todos conseguem encontrá-lo. */
  @Test
  void eightSimultaneousSendsOfOneRequestLeaveOnePayment() throws Exception {
    IdempotencyKey key = newKey();

    List<UUID> answers =
        simultaneously(
            8,
            i ->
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

  // ------------------------------------------------------------------------ uma mudança por versão

  /** Oito confirmações decididas sobre a mesma versão: uma é gravada, e as outras ficam sabendo. */
  @Test
  void simultaneousConfirmationsOfTheSameVersionStoreOne() throws Exception {
    StoredPayment open = finishable(PaymentMethod.CREDIT_CARD);
    StoredPayment identified = change(open, moved(open, p -> p.identifyAs(newReference())), null);
    Payment confirmed = settled(identified);

    List<Boolean> stored =
        simultaneously(
            8,
            i ->
                inA(() ->
                    payments
                        .update(confirmed, Optional.empty(), identified.version())
                        .isPresent()));

    assertThat(stored).hasSize(8).containsOnlyOnce(true);
    assertThat(history(open))
        .containsExactly("0 - CREATED", "1 CREATED PROCESSING", "3 PROCESSING CONFIRMED");
  }

  // ------------------------------------------------------------------------ o que nunca é desfeito

  /**
   * O banco aceita exatamente as transições do domínio, nos 49 pares, mesmo de quem escreve sem
   * passar por ele: um passo pulado ficaria no histórico para sempre.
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

  /** Grava um Pix diretamente em um estado e o leva a outro; o que o banco respondeu. */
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
   * Um pagamento terminado continua terminado, mesmo para quem escreve sem passar pelo domínio; o
   * que ele ainda pode conhecer é o identificador da cobrança dele, uma vez.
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

  /** A confirmação de um pagamento é tão definitiva quanto o estado: o instante dela nunca muda. */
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
   * Uma cobrança de um provedor é de um pagamento só, em qualquer organização: o que uma
   * notificação nomeia tem um dono. O mesmo texto dado por outro provedor é outra cobrança.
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

  // ------------------------------------------------------------------------- o que nunca é escrito

  /**
   * O que foi comprado, por quem, por quanto e com qual chave nunca é mudado pela aplicação, um
   * pagamento nunca nasce em outro estado, e nenhum registro é apagado.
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
            "delete from public.payment_divergences",
            "select answer from public.payment_contradictions",
            "select detected_at from public.payment_contradictions",
            "update public.payment_contradictions set answer = 'DECLINED'",
            "delete from public.payment_contradictions")) {
      Throwable refused = catchThrowable(() -> inA(() -> runtime.sql(statement).update()));
      assertThat(sqlState(refused)).as(statement).isEqualTo(INSUFFICIENT_PRIVILEGE);
    }
  }

  /**
   * A role de runtime tem o {@code INSERT} no histórico porque o gatilho escreve com os direitos
   * dela; uma instrução dela própria é recusada, então o histórico não tem como dizer o que não
   * aconteceu.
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

  /**
   * Nem uma sessão privilegiada apaga um pagamento ou reescreve o histórico, as divergências e as
   * contradições dele.
   */
  @Test
  void aPrivilegedSessionCannotRemoveOrRewriteTheRecords() {
    StoredPayment stored = store(PaymentMethod.PIX);
    inA(() -> divergences.register(a, late(stored, 4990)));
    inA(() -> contradictions.register(a, stored.payment().id(), Answer.CANCELED));
    UUID id = stored.payment().id().value();
    for (String statement :
        List.of(
            "delete from public.payments where id = ?",
            "update public.payment_status_changes set changed_at = now() where payment_id = ?",
            "delete from public.payment_status_changes where payment_id = ?",
            "update public.payment_divergences set amount_cents = 1 where payment_id = ?",
            "delete from public.payment_divergences where payment_id = ?",
            "update public.payment_contradictions set answer = 'DECLINED' where payment_id = ?",
            "delete from public.payment_contradictions where payment_id = ?")) {
      assertThatThrownBy(() -> superuser(statement, id))
          .as(statement)
          .hasMessageContaining("keeps financial records")
          .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }
    for (String table :
        List.of(
            "payments",
            "payment_status_changes",
            "payment_divergences",
            "payment_contradictions")) {
      assertThatThrownBy(() -> superuser("truncate public." + table + " cascade"))
          .as(table)
          .hasMessageContaining(table + " keeps financial records: TRUNCATE refused");
    }
  }

  /**
   * As constraints repetem as invariantes do domínio, para quem escreve sem passar por ele. Os dois
   * pagamentos estão em {@code PROCESSING}, de onde todo desfecho é uma transição que existe.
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

  /** Um pagamento é de um membro da própria organização. */
  @Test
  void whoAsksIsAMemberOfTheOrganizationThatPays() {
    Throwable refused =
        catchThrowable(() -> inA(() -> insert(payment(a, ownerOfB, PaymentMethod.PIX), newKey())));

    assertThat(constraint(refused)).isEqualTo("payments_requested_by_fkey");
  }

  /**
   * Nenhuma coluna é destinada a dados de quem paga ou de um cartão (ADR-007, seção 10): as colunas
   * das sete tabelas são uma lista fechada. Uma nova falha aqui, para ser olhada com essa pergunta.
   * O que é escrito nas colunas que existem é assunto dos value objects delas, e das constraints
   * sobre o que um operador digita: o número de um pedido e o identificador de uma cobrança.
   */
  @Test
  void noColumnIsMeantForDataOfThePayer() throws SQLException {
    assertThat(
            query(
                "select table_name || ': ' || string_agg(column_name, ' ' order by column_name)"
                    + " from information_schema.columns where table_schema = 'public'"
                    + " and table_name like 'payment%' group by table_name order by table_name"))
        .containsExactly(
            "payment_checks: checked_at located_at located_charge next_check_at payment_id"
                + " tenant_id",
            "payment_contradictions: answer detected_at id payment_id tenant_id",
            "payment_divergences: amount_cents currency detected_at id payment_id"
                + " provider_reference reason tenant_id",
            "payment_notifications: answered_at payment_id provider_reference received_at"
                + " tenant_id",
            "payment_status_changes: changed_at from_status payment_id tenant_id to_status"
                + " version",
            "payment_treatments: contradiction_id divergence_id id kind operator_id outcome"
                + " payment_id provider_reference reference tenant_id treated_at",
            "payments: amount_cents confirmed_at created_at currency expires_at id"
                + " idempotency_key method payload_hash period_days pix_code plan_code provider"
                + " provider_reference requested_by status tenant_id updated_at version");
  }

  /**
   * O que o banco recusa não repete a linha recusada. O PostgreSQL costuma citá-la inteira no erro,
   * e o driver leva o texto para a mensagem da exceção, que vai para o log: seria o código que paga
   * um Pix, escrito por um defeito qualquer. Com Row-Level Security valendo para quem escreve, ele
   * não cita. A sessão privilegiada, para quem ela não vale, mostra o que apareceria.
   */
  @Test
  void whatTheDatabaseRefusesDoesNotRepeatTheRow() {
    StoredPayment waiting = open(PaymentStatus.AWAITING_PAYMENT);
    UUID id = waiting.payment().id().value();
    String change = "update public.payments set expires_at = null where id = ?";

    Throwable ofTheApplication =
        catchThrowable(() -> inA(() -> runtime.sql(change).param(id).update()));
    Throwable ofAPrivilegedSession = catchThrowable(() -> superuser(change, id));

    assertThat(constraint(ofTheApplication)).isEqualTo("payments_only_pix_has_deadline");
    assertThat(ofTheApplication).asString().doesNotContain("Failing row", PIX_CODE.value());
    assertThat(ofTheApplication.getCause())
        .asString()
        .doesNotContain("Failing row", PIX_CODE.value());
    assertThat(ofAPrivilegedSession).asString().contains("Failing row", PIX_CODE.value());
  }

  // ---------------------------------------------------------------------------------- divergências

  /**
   * O mesmo dinheiro é registrado uma vez, com o primeiro motivo: o provedor o mostra toda vez que
   * é consultado, e só a primeira é novidade. Outro valor, outra moeda ou outra cobrança é outro
   * dinheiro.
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

  /** Todo motivo que o domínio dá pode ser gravado: um novo precisa antes de uma migration. */
  @ParameterizedTest
  @EnumSource(DivergenceReason.class)
  void everyReasonOfTheDomainCanBeStored(DivergenceReason reason) {
    PaymentId id = store(PaymentMethod.PIX).payment().id();

    assertThat(
            inA(() ->
                divergences.register(a, divergent(reason, id, newReference(), Money.brl(100)))))
        .isTrue();
  }

  /** Oito leituras do mesmo dinheiro ao mesmo tempo: é novidade para uma delas. */
  @Test
  void simultaneousReadingsOfTheSameMoneyRecordItOnce() throws Exception {
    Settlement.Divergent money = late(store(PaymentMethod.PIX), 4990);

    assertThat(simultaneously(8, i -> inA(() -> divergences.register(a, money))))
        .hasSize(8)
        .containsOnlyOnce(true);
  }

  // ------------------------------------------------------------------------------------ uso errado

  /** Fora de uma transação da organização nada é lido nem escrito. */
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
            () -> divergences.register(a, late(stored, 4990)),
            () -> contradictions.register(a, id, Answer.CANCELED));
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

  /**
   * A inserção não grava estado nem referência, então um pagamento que já tem um deles é recusado.
   */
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

  // ------------------------------------------------------------------------------------- o cenário

  private static Payment payment(TenantId tenant, IdentityId requestedBy, PaymentMethod method) {
    Optional<Instant> deadline =
        method.waitsForPayer() ? Optional.of(now().plus(Duration.ofMinutes(30))) : Optional.empty();
    return Payment.create(tenant, requestedBy, TERMS, method, deadline);
  }

  /** O pagamento depois de cada mudança, todas as quais precisam tê-lo mudado. */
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

  /** O pagamento em aberto de A em cada estado que não tem desfecho. */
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

  /** Um Pix cuja cobrança existe no provedor, com o prazo que foi pedido. */
  private static Payment waitingForPayer(StoredPayment created) {
    Instant deadline = created.payment().expiresAt().orElseThrow();
    return moved(created, p -> p.identifyAs(newReference()), p -> p.awaitPayer(deadline));
  }

  /** Um pagamento em que o provedor está trabalhando. */
  private StoredPayment finishable(PaymentMethod method) {
    StoredPayment stored = store(method);
    return change(stored, moved(stored, Payment::startProcessing), null);
  }

  private StoredPayment change(StoredPayment read, Payment changed, PixCode learned) {
    return inA(() -> payments.update(changed, Optional.ofNullable(learned), read.version()))
        .orElseThrow();
  }

  /** Um Pix que esperou por quem paga, com o código dele, e chegou a {@code outcome}. */
  private StoredPayment finish(StoredPayment created, PaymentStatus outcome) {
    StoredPayment waiting = change(created, waitingForPayer(created), PIX_CODE);
    return change(waiting, outcomeOf(waiting, outcome), null);
  }

  /** Um Pix cuja resposta se perdeu, então a cobrança nunca foi identificada, e que terminou. */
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

  /** O pagamento confirmado pelo dinheiro exato da cobrança dele, que precisa ser conhecida. */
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

  /** O PostgreSQL guarda microssegundos: um instante mais fino não voltaria igual. */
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

  // --------------------------------------------------------------------------------------- relendo

  /** Campo a campo: um pagamento é uma entidade e não tem igualdade própria. */
  private static void assertStored(Optional<StoredPayment> found, StoredPayment expected) {
    assertThat(found).get().usingRecursiveComparison().isEqualTo(expected);
  }

  private static long paymentsOf(TenantId tenant) throws SQLException {
    return query("select id from public.payments where tenant_id = '" + tenant + "'").size();
  }

  /**
   * O histórico de um pagamento, uma linha por mudança: versão, de onde e para onde. Uma linha cujo
   * instante não é o que o pagamento traz para aquela versão, ou que vem antes da linha anterior,
   * diz isso.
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

  /** A constraint que recusa a instrução, enviada por uma sessão que nenhum privilégio impede. */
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
