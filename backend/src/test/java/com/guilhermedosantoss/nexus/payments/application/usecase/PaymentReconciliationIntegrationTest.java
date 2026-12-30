package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.await;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.TakenCheck;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A reconciliação no PostgreSQL, com a role de runtime (PAY-06): quem fica com uma verificação
 * quando vários workers a querem, o que deixa para trás um que para no meio, como termina um
 * pagamento sem resultado e o que cada pagamento passa a esperar depois. Tudo é real, menos o
 * provedor, que o teste controla. A rotina que faz isto sozinha está desligada neste contexto: cada
 * teste diz quando um pagamento é reconciliado.
 *
 * <p>O banco é compartilhado com os outros testes. O que eles deixaram é retirado da lista do que
 * está vencido antes de cada teste daqui, porque essa lista tem um limite.
 */
@IntegrationTest
class PaymentReconciliationIntegrationTest extends PaymentJourney {

  // ---------------------------------------------------------------------------- o que vence quando

  /** A essa altura a requisição que o criou já terminou, e quem paga pode ter pagado. */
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

  /**
   * De todas as organizações, a espera mais longa primeiro, e nunca mais do que uma rodada consegue
   * tratar.
   */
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
      // Com um segundo entre eles, para que a ordem da espera seja conhecida.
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

  // ------------------------------------------------------------------------------ o dinheiro chega

  /** Ninguém da organização está presente, e ela pode até estar suspensa. */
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

  // -------------------------------------------------------------------------------- vários workers

  /** Várias instâncias da aplicação receberam o mesmo pagamento. Uma delas pergunta. */
  @RepeatedTest(5)
  void twelveWorkersAreOneQuestion() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(1));

    List<List<ConfirmationOutcome>> outcomes =
        simultaneously(12, i -> reconcile.execute(due(a, payment)));

    assertThat(outcomes).filteredOn(answers -> !answers.isEmpty()).hasSize(1);
    assertThat(asked).hasValue(1);
    assertThat(paidPeriods(a)).hasSize(1);
  }

  /**
   * Quem chega enquanto a verificação está sendo assumida segue adiante, em vez de esperar o fim
   * dela.
   */
  @Test
  void aCheckBeingTakenIsNotWaitedFor() throws Exception {
    PaymentId payment = buy(PaymentMethod.PIX);
    passed(payment, Duration.ofMinutes(1));
    Instant before = nextCheck(payment).orElseThrow();
    CountDownLatch taken = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService threads = Executors.newSingleThreadExecutor();
    try {
      Future<Optional<TakenCheck>> first =
          threads.submit(() ->
              transactions.execute(
                  owner.context(),
                  () -> {
                    Optional<TakenCheck> mine = checks.take(a, payment);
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
   * Um worker tão lento que a verificação seguinte chegou antes da resposta dele: os dois têm o
   * mesmo dinheiro em mãos, e os locks da confirmação deixam um único período.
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
      Future<List<ConfirmationOutcome>> slow =
          threads.submit(() -> reconcile.execute(due(a, payment)));
      await(firstAsked);
      isDue(payment);
      Future<List<ConfirmationOutcome>> next =
          threads.submit(() -> reconcile.execute(due(a, payment)));

      assertThat(List.of(result(slow).getFirst(), result(next).getFirst()))
          .containsExactlyInAnyOrder(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.UNCHANGED);
    } finally {
      threads.shutdownNow();
    }
    assertThat(paidPeriods(a)).hasSize(1);
    assertThat(events()).containsOnlyOnce("payment.confirmed SYSTEM");
  }

  /** Parou entre perguntar e guardar a resposta. Nada precisa ser liberado nem consertado. */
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
   * O pagamento não pode ser lido, então a verificação dele não pôde ser assumida e nada dela foi
   * guardado. Mesmo assim ele perde o lugar na fila: do contrário, uns poucos como ele encheriam
   * todas as rodadas.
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
            announcements,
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

  /** Outro worker a assumiu nesse meio-tempo, e o que ele anotou permanece. */
  @Test
  void puttingOffDoesNotTouchACheckThatIsNoLongerDue() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    Instant scheduled = nextCheck(payment).orElseThrow();

    transactions.run(
        systemAccess.contextOf(a), () -> checks.putOff(a, payment, Duration.ofMinutes(30)));

    assertThat(nextCheck(payment)).contains(scheduled);
  }

  // ---------------------------------------------------------------------------------- sem dinheiro

  /** Dois minutos depois do prazo e ainda sem pagamento: a organização pode comprar de novo. */
  @Test
  void aPixThatNobodyPaidExpiresAndFreesTheOrganization() throws SQLException {
    provider.whenAskedAbout(ChargeObservation.Pending::new);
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

  /**
   * O código para pagar estava na resposta que se perdeu: o relógio basta, e ninguém é consultado.
   */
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

  /** Pode ter sido cobrado. Pergunta-se por ele para sempre, e só uma pessoa o encerra. */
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

  // ----------------------------------------------------------------------------- dinheiro atrasado

  /** Abandonado aqui por um cartão que foi recusado, e pago depois: alguém precisa saber. */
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

  /** Um dia depois do prazo, e só depois de uma resposta. */
  @Test
  void theWatchOverAnUnpaidPixEndsWithItsLastAnswer() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    provider.whenAsked(reference -> new ChargeObservation.Unknown());
    passed(pix, Duration.ofMinutes(30).plusHours(24));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.NOT_KNOWN);
    assertThat(nextCheck(pix)).as("money could be there, unseen").isPresent();

    provider.whenAskedAbout(ChargeObservation.Canceled::new);
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.UNCHANGED);
    assertThat(nextCheck(pix)).isEmpty();
  }

  // ------------------------------------------------------------------------- alguém está esperando

  /** Por mais que seja lido, o provedor é consultado no máximo uma vez a cada pausa. */
  @Test
  void somebodyWaitingBringsTheNextCheckForwardAndNeverPostponesIt() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);

    bringForward(payment);
    assertThat(nextCheck(payment).orElseThrow())
        .as("never asked about yet: now")
        .isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));

    provider.whenAskedAbout(ChargeObservation.Pending::new);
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

  // ------------------------------------------------------------------------------------ isolamento

  /** Dois identificadores que não são um do outro, como se a lista tivesse sido adulterada. */
  @Test
  void aCheckIsOnlyTakenInTheOrganizationOfItsPayment() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    PaymentId ofB = buy(owner(b), PaymentMethod.PIX);
    passed(ofB, Duration.ofMinutes(1));
    Instant before = nextCheck(ofB).orElseThrow();

    assertThat(reconcile.execute(due(a, ofB))).isEmpty();
    transactions.run(owner.context(), () -> checks.finish(a, ofB, before));
    transactions.run(owner.context(), () -> checks.bringForward(a, ofB, Duration.ZERO));

    assertThat(nextCheck(ofB)).contains(before);
    assertThat(asked).hasValue(0);
    // Fora de uma transação daquela organização, não existe pergunta nenhuma.
    assertThatThrownBy(() -> checks.take(b, ofB))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.execute(owner.context(), () -> checks.take(b, ofB)))
        .isInstanceOf(TenantTransactionViolationException.class);
  }
}
