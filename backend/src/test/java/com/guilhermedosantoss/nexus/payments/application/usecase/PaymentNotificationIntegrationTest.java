package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Notificações do provedor no PostgreSQL e com a role de runtime (PAY-05), com pagamentos feitos
 * com o nome do provedor real e um provedor que o teste controla: que pagamento cada uma alcança,
 * que ela não muda nada sozinha e o que a reconciliação faz a respeito.
 */
@IntegrationTest
class PaymentNotificationIntegrationTest extends PaymentJourney {

  /** O que o provedor mostra sobre cobranças que o simulado não conhece. */
  private final Map<ProviderReference, ChargeObservation> shown = new ConcurrentHashMap<>();

  private ReceivePaymentNotificationUseCase receive;

  PaymentNotificationIntegrationTest() {
    super(PaymentProvider.PAGBANK);
  }

  @BeforeEach
  void theProviderSendsNotifications() {
    receive =
        new DefaultReceivePaymentNotificationUseCase(
            PaymentProvider.PAGBANK, announcements, checks, systemAccess, transactions);
    provider.whenAsked(reference -> {
      asked.incrementAndGet();
      ChargeObservation answer = shown.get(reference);
      return answer == null ? provider.simulated(reference) : answer;
    });
  }

  // ---------------------------------------------------------------------- um motivo para perguntar

  /** A mensagem não é a confirmação: até que o provedor seja consultado, ninguém tem PRO. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aNotificationOnlyMakesThePaymentDue(PaymentMethod method) throws SQLException {
    PaymentId payment = buy(method);
    ProviderReference charge = chargeOf(payment);
    List<String> before = PaymentFixture.of(a);
    List<String> trail = events();
    assertThat(nextCheck(payment).orElseThrow()).isAfter(Instant.now());

    assertThat(announce(charge, payment)).isEqualTo(NotificationOutcome.RECORDED);

    assertThat(PaymentFixture.of(a)).isEqualTo(before);
    assertThat(events()).isEqualTo(trail);
    assertThat(paidPeriods(a)).isEmpty();
    assertThat(asked).hasValue(0);
    assertThat(checks.due(100)).contains(due(a, payment));

    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.ACTIVATED);

    assertThat(PaymentFixture.of(a)).containsExactly(method + " CONFIRMED 4990 2");
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(asked).as("the announced charge is its own: one question").hasValue(1);
    assertThat(waiting(payment)).isEmpty();
  }

  /** A organização está suspensa, e o que ela comprou é entregue mesmo assim. */
  @Test
  void aNotificationReachesASuspendedOrganization() throws SQLException {
    PaymentId payment = buy(PaymentMethod.PIX);
    TenantAccessScenario.suspend(a);

    assertThat(announce(chargeOf(payment), payment)).isEqualTo(NotificationOutcome.RECORDED);

    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.ACTIVATED);
  }

  /** Uma mensagem que mente sobre o estado só custa uma pergunta. */
  @Test
  void aChargeThatTheProviderStillShowsAsUnpaidChangesNothing() throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId payment = buy(PaymentMethod.PIX);

    announce(chargeOf(payment), payment);

    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.UNCHANGED);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(waiting(payment)).as("it was answered about").isEmpty();
    assertThat(nextCheck(payment)).as("and is still being asked about").isPresent();
  }

  /**
   * O provedor anuncia cada mudança, então duas mensagens com um segundo entre elas são uma
   * pergunta.
   */
  @Test
  void aMessageRightAfterAQuestionWaitsForThePause() throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId payment = buy(PaymentMethod.PIX);
    isDue(payment);
    reconcile.execute(due(a, payment));
    Instant asked = lastCheck(payment).orElseThrow();
    assertThat(nextCheck(payment).orElseThrow()).isAfter(asked.plusSeconds(15));

    announce(chargeOf(payment), payment);

    assertThat(nextCheck(payment)).contains(asked.plusSeconds(15));
  }

  // ---------------------------------------------------------------------- a cobrança que se perdeu

  /**
   * O único caminho automático até um pagamento cuja criação nunca foi respondida (ADR-007, seção
   * 3).
   */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void theLostChargeComesBackAndActivatesPro(PaymentMethod method) throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId payment = buy(method);
    ProviderReference lost = order();
    shown.put(lost, paid(payment, lost));
    assertThat(PaymentFixture.of(a)).containsExactly(method + " PROCESSING 4990 1");

    assertThat(announce(lost, payment)).isEqualTo(NotificationOutcome.RECORDED);
    assertThat(PaymentFixture.of(a)).containsExactly(method + " PROCESSING 4990 1");
    assertThat(reconcile.execute(due(a, payment)))
        .as("then the payment itself, which is confirmed by now")
        .containsExactly(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.UNCHANGED);

    assertThat(chargeOf(payment)).isEqualTo(lost);
    assertThat(historyOf(payment)).endsWith("PROCESSING", "CONFIRMED");
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(asked).as("the provider is not asked twice").hasValue(1);
  }

  /** O cartão foi recusado, e ninguém da organização tinha como saber. */
  @Test
  void theLostChargeThatWasRefusedFreesTheOrganizationToBuyAgain() throws SQLException {
    PaymentId card = lostCard();
    ProviderReference lost = order();
    shown.put(lost, new ChargeObservation.Declined(card));

    announce(lost, card);

    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(buy(PaymentMethod.PIX)).isNotEqualTo(card);
  }

  /**
   * O Pix foi dado como não pago, e a mensagem diz que o código dele está sendo pago. O provedor
   * pode levar um momento para mostrá-lo, e ninguém olharia de novo para esse pagamento.
   */
  @Test
  void aChargeStillBeingDecidedKeepsAFinishedPaymentLookedAt() throws SQLException {
    PaymentId pix = lostPixThatExpired();
    ProviderReference lost = order();
    shown.put(lost, new ChargeObservation.Pending(pix));
    announce(lost, pix);
    isDue(pix);

    assertThat(reconcile.execute(due(a, pix))).containsExactly(ConfirmationOutcome.NOT_KNOWN);
    assertThat(waiting(pix)).containsExactly(lost.value());
    assertThat(nextCheck(pix)).isPresent();

    shown.put(lost, paid(pix, lost));
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix)))
        .containsExactly(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(reasonsOf(pix)).containsExactly("LATE_PAYMENT");
    assertThat(waiting(pix)).isEmpty();
  }

  /**
   * Alguém olhou o painel do provedor. Isso merece uma pergunta, espere-se o que mais se esperar.
   */
  @Test
  void theChargeThatAPersonLocatedIsAskedAboutWhileAnotherHasNoAnswer() throws SQLException {
    PaymentId card = lostCard();
    announce(order(), card);
    ProviderReference right = order();
    shown.put(right, paid(card, right));
    located(card, right);
    isDue(card);

    assertThat(reconcile.execute(due(a, card)))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.ACTIVATED);
    assertThat(chargeOf(card)).isEqualTo(right);
  }

  /**
   * O dinheiro dele pode estar na cobrança sobre a qual ninguém pôde ser consultado, então o
   * relógio sozinho não dá o Pix como não pago. Uma pessoa não pode encerrar um Pix, então isto
   * também não pode durar para sempre.
   */
  @Test
  void anAnnouncedChargeWithoutAnAnswerHoldsAPixForADay() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(40));
    ProviderReference unknown = order();
    announce(unknown, pix);
    located(pix, order());
    isDue(pix);

    assertThat(reconcile.execute(due(a, pix)))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.NOT_KNOWN);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX PROCESSING 4990 1");

    update(
        "update public.payment_notifications set received_at = received_at - interval '1 day'"
            + " where payment_id = ?",
        pix.value());
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix)))
        .containsExactly(ConfirmationOutcome.NOT_KNOWN, ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(waiting(pix)).as("it is still to be asked about").containsExactly(unknown.value());
    assertThat(nextCheck(pix)).isPresent();
  }

  /**
   * Quem conhece o identificador de um pagamento, e conseguisse assinar, nomeia a cobrança de outra
   * pessoa. O provedor diz de quem ela é, e o pagamento continua esperando a dele.
   */
  @Test
  void theChargeOfAnotherPaymentIsNotTiedToTheOneThatTheMessageNames() throws SQLException {
    PaymentId card = lostCard();
    ProviderReference ofSomebodyElse = order();
    shown.put(ofSomebodyElse, paid(PaymentId.generate(), ofSomebodyElse));

    announce(ofSomebodyElse, card);

    assertThat(reconcile.execute(due(a, card)))
        .containsExactly(ConfirmationOutcome.UNCHANGED, ConfirmationOutcome.NOT_KNOWN);
    assertThat(PaymentFixture.texts(REFERENCE_OF, card.value())).containsExactly((String) null);
    assertThat(paidPeriods(a)).isEmpty();
    assertThat(divergencesOf(card)).isEmpty();
    assertThat(waiting(card)).isEmpty();
    assertThat(nextCheck(card)).isPresent();
  }

  /**
   * O provedor foi mais rápido do que a própria resposta à criação: a linha ainda não tem cobrança.
   */
  @Test
  void aNotificationThatArrivesBeforeTheCreationIsAnsweredIsNotLost() throws SQLException {
    provider.beforeAnsweringACreation(outcome -> {
      ProviderReference charge = outcome.chargeReference().orElseThrow();
      ChargeObservation.Answer answer = (ChargeObservation.Answer) provider.simulated(charge);
      assertThat(announce(charge, answer.payment())).isEqualTo(NotificationOutcome.RECORDED);
    });

    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);

    assertThat(waiting(payment)).containsExactly(chargeOf(payment).value());
    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.ACTIVATED);
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
  }

  /** Até o dinheiro pode ser mais rápido. O que a criação ouve depois não desfaz nada. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aPaymentConfirmedBeforeItsCreationIsAnsweredStaysConfirmed(PaymentMethod method)
      throws SQLException {
    provider.beforeAnsweringACreation(outcome -> {
      ProviderReference charge = outcome.chargeReference().orElseThrow();
      PaymentId payment = ((ChargeObservation.Answer) provider.simulated(charge)).payment();
      announce(charge, payment);
      assertThat(reconcile.execute(due(a, payment)))
          .containsExactly(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.UNCHANGED);
    });

    PaymentId payment = buy(method);

    assertThat(historyOf(payment)).containsExactly("CREATED", "PROCESSING", "CONFIRMED");
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(chargeOf(payment).value()).startsWith("SIM-PAID-");
    assertThat(divergencesOf(payment)).isEmpty();
  }

  // ---------------------------------------------------------- repetidas, atrasadas e fora de ordem

  /**
   * O provedor não publica quando repete uma mensagem: qualquer quantidade precisa ser inofensiva.
   */
  @RepeatedTest(5)
  void eightTimesTheSameMessageAreOneChargeToAskAbout() throws Exception {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference lost = order();

    assertThat(simultaneously(8, i -> announce(lost, payment)))
        .containsOnly(NotificationOutcome.RECORDED);

    assertThat(waiting(payment)).containsExactly(lost.value());
  }

  /**
   * Mensagens e workers ao mesmo tempo, em um pagamento que não conhecia a cobrança dele: um
   * período.
   */
  @RepeatedTest(5)
  void messagesAndWorkersAtTheSameMomentActivateOnce() throws Exception {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference lost = order();
    shown.put(lost, paid(payment, lost));
    announce(lost, payment);

    simultaneously(
        12, i -> i % 2 == 0 ? announce(lost, payment) : reconcile.execute(due(a, payment)));
    isDue(payment);
    reconcile.execute(due(a, payment));

    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CONFIRMED 4990 3");
    assertThat(divergencesOf(payment)).isEmpty();
    assertThat(events()).filteredOn("payment.confirmed SYSTEM"::equals).hasSize(1);
    assertThat(waiting(payment)).isEmpty();
  }

  /** O pagamento terminou e foi esquecido. A mensagem o traz de volta para uma pergunta. */
  @Test
  void aMessageAboutAConfirmedPaymentIsOneMoreQuestionAndNothingElse() throws SQLException {
    PaymentId payment = paid();
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment))).isEmpty();
    assertThat(nextCheck(payment)).isEmpty();
    List<String> trail = events();

    assertThat(announce(chargeOf(payment), payment)).isEqualTo(NotificationOutcome.RECORDED);
    assertThat(nextCheck(payment).orElseThrow())
        .isBetween(Instant.now().minusSeconds(5), Instant.now().plusSeconds(15));
    isDue(payment);

    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.UNCHANGED);
    assertThat(nextCheck(payment)).as("forgotten again").isEmpty();
    assertThat(events()).isEqualTo(trail);
    assertThat(paidPeriods(a)).hasSize(1);
  }

  /** Uma pergunta por anúncio: nenhuma sem ele, e outra quando ele chega de novo. */
  @Test
  void aChargeIsAskedAboutOnceForEachTimeItIsAnnounced() throws SQLException {
    PaymentId payment = paid();
    ProviderReference charge = chargeOf(payment);
    asked.set(0);

    for (int announcements = 1; announcements <= 2; announcements++) {
      announce(charge, payment);
      isDue(payment);
      assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.UNCHANGED);
      assertThat(asked).hasValue(announcements);

      isDue(payment);
      assertThat(reconcile.execute(due(a, payment))).as("already answered").isEmpty();
      assertThat(asked).hasValue(announcements);
    }
  }

  /** Alguém pagou o código de um Pix que a organização já tinha abandonado. */
  @Test
  void aMessageAboutLateMoneyRecordsTheDivergenceWithoutWaitingForTheWatch() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);

    announce(chargeOf(pix), pix);

    assertThat(reconcile.execute(due(a, pix)))
        .containsExactly(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(reasonsOf(pix)).containsExactly("LATE_PAYMENT");
    assertThat(paidPeriods(a)).isEmpty();
  }

  /** A criação foi repetida e o provedor fez as duas cobranças. As duas foram pagas. */
  @Test
  void aSecondPaidChargeOfTheSamePaymentIsADivergenceAndNotASecondPeriod() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference second = order();
    shown.put(second, paid(payment, second));

    announce(second, payment);

    assertThat(reconcile.execute(due(a, payment)))
        .containsExactly(ConfirmationOutcome.DIVERGENCE_RECORDED, ConfirmationOutcome.ACTIVATED);
    assertThat(reasonsOf(payment)).containsExactly("ANOTHER_CHARGE");
    assertThat(paidPeriods(a)).containsExactly(payment.toString());
    assertThat(chargeOf(payment)).as("it keeps its own").isNotEqualTo(second);
  }

  /** O que foi perguntado antes de a mensagem chegar não a responde. */
  @Test
  void aChargeAnnouncedAgainWhileItIsBeingAskedAboutIsAskedAboutAgain() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference charge = chargeOf(payment);
    announce(charge, payment);
    provider.whenAsked(reference -> {
      if (asked.incrementAndGet() == 1) {
        announce(charge, payment);
        return new ChargeObservation.Pending(payment);
      }
      return paid(payment, charge);
    });

    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(waiting(payment)).containsExactly(charge.value());
    assertThat(nextCheck(payment).orElseThrow()).isBefore(Instant.now().plusSeconds(16));
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.ACTIVATED);
    assertThat(waiting(payment)).isEmpty();
  }

  /** Uma cobrança que ninguém consegue entender não esconde o dinheiro da próxima. */
  @Test
  void aQuestionThatFailsDoesNotSilenceTheOthers() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference own = chargeOf(payment);
    ProviderReference second = order();
    shown.put(own, paid(PaymentId.generate(), own));
    shown.put(second, paid(payment, second));
    announce(own, payment);
    announce(second, payment);

    assertThatThrownBy(() -> reconcile.execute(due(a, payment)))
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(reasonsOf(payment)).containsExactly("ANOTHER_CHARGE");
    assertThat(waiting(payment)).containsExactly(own.value());
    assertThat(nextCheck(payment)).isPresent();
  }

  /**
   * Seis perguntas a um provedor lento podem durar mais do que o tempo até a verificação seguinte.
   * Uma mensagem que chega então já encontra o pagamento vencido e não move nada, e o worker que
   * termina o último olhar não pode levar essa verificação embora.
   */
  @Test
  void aCheckWhoseTimeHasComeIsNotTakenAwayByTheEndOfTheLastLook() throws SQLException {
    PaymentId payment = paid();
    Instant past = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MICROS);
    TenantContext context = new TenantContext(a, Optional.empty());
    transactions.run(
        context, () -> checks.schedule(a, payment, past.minusSeconds(60), Optional.of(past)));
    announce(chargeOf(payment), payment);
    assertThat(nextCheck(payment)).contains(past);

    transactions.run(context, () -> checks.finish(a, payment, past));

    assertThat(nextCheck(payment)).contains(past);
  }

  // ---------------------------------------------------------------------- o que não é um pagamento

  @Test
  void aChargeOfNoPaymentWritesNothing() throws SQLException {
    String rows = "select count(*) from public.payment_notifications";
    List<String> before = PaymentFixture.texts(rows);

    assertThat(announce(order(), PaymentId.generate()))
        .isEqualTo(NotificationOutcome.UNKNOWN_CHARGE);
    assertThat(receive.execute(new PaymentNotification(order(), Optional.empty())))
        .isEqualTo(NotificationOutcome.UNKNOWN_CHARGE);

    assertThat(PaymentFixture.texts(rows)).isEqualTo(before);
  }

  /** Um pagamento de laboratório não é do provedor que manda a mensagem. */
  @Test
  void aPaymentMadeWithAnotherProviderIsNotReached() throws SQLException {
    UUID simulated = PaymentFixture.confirmed(a, Instant.now());

    assertThat(announce(new ProviderReference("fixture-" + simulated), new PaymentId(simulated)))
        .isEqualTo(NotificationOutcome.UNKNOWN_CHARGE);
  }

  /** A cobrança decide qual é a organização, diga a mensagem o que mais disser. */
  @Test
  void theOrganizationComesFromTheChargeAndNotFromTheMessage() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra");
    TenantAccess ownerOfB = owner(b);
    PaymentId ofA = buy(PaymentMethod.PIX);
    PaymentId ofB = buy(ownerOfB, PaymentMethod.PIX);

    assertThat(announce(chargeOf(ofA), ofB)).isEqualTo(NotificationOutcome.RECORDED);

    assertThat(waiting(ofA)).containsExactly(chargeOf(ofA).value());
    assertThat(waiting(ofB)).isEmpty();
    assertThat(nextCheck(ofB).orElseThrow()).isAfter(Instant.now().plusSeconds(20));
  }

  /**
   * O nosso identificador sozinho precisa levar a um único pagamento, seja qual for a organização.
   */
  @Test
  void noTwoOrganizationsHaveAPaymentWithTheSameIdentifier() throws SQLException {
    PaymentId ofA = buy(PaymentMethod.PIX);
    TenantId b = plans.organizationOnFree("Outra");

    assertThatThrownBy(() -> PaymentFixture.texts(COPY, b.value(), ofA.value()))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("payments_identifier_once");
  }

  /** A cobrança do próprio pagamento é sempre consultada, por mais cheia que esteja a lista. */
  @Test
  void chargesWithoutAnAnswerAreBoundedAndNeverPutTheRealOneAside() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference first = order();
    announce(first, payment);
    for (int i = 0; i < 4; i++) {
      assertThat(announce(order(), payment)).isEqualTo(NotificationOutcome.RECORDED);
    }

    assertThat(announce(order(), payment)).isEqualTo(NotificationOutcome.TOO_MANY_CHARGES);
    assertThat(announce(first, payment)).as("known").isEqualTo(NotificationOutcome.RECORDED);
    assertThat(announce(chargeOf(payment), payment)).isEqualTo(NotificationOutcome.RECORDED);
    assertThat(waiting(payment)).hasSize(6);

    assertThat(reconcile.execute(due(a, payment)))
        .containsOnlyOnce(ConfirmationOutcome.ACTIVATED)
        .hasSize(6);
    assertThat(waiting(payment)).as("the provider did not know the others").hasSize(5);
    assertThat(nextCheck(payment)).as("so they are still to be asked about").isPresent();
  }

  /** A cobrança de um estranho não toma o lugar de uma verificação que já está próxima. */
  @Test
  void aChargeThatDoesNotFitDoesNotMakeThePaymentDue() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    for (int i = 0; i < 5; i++) {
      announce(order(), payment);
    }
    reconcile.execute(due(a, payment));
    assertThat(waiting(payment)).hasSize(5);
    Instant next = nextCheck(payment).orElseThrow();

    assertThat(announce(order(), payment)).isEqualTo(NotificationOutcome.TOO_MANY_CHARGES);

    assertThat(nextCheck(payment)).contains(next);
  }

  /** O limite é sobre o que ainda falta perguntar. Uma cobrança já respondida está concluída. */
  @Test
  void anAnsweredChargeLeavesItsPlaceToAnother() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    for (int i = 0; i < 5; i++) {
      ProviderReference refused = order();
      shown.put(refused, new ChargeObservation.Declined(payment));
      announce(refused, payment);
    }
    reconcile.execute(due(a, payment));
    assertThat(waiting(payment)).isEmpty();

    assertThat(announce(order(), payment)).isEqualTo(NotificationOutcome.RECORDED);
  }

  /** As duas consultas funcionam sem uma organização. O que foi anunciado é de uma só. */
  @Test
  void whatWasAnnouncedIsReachedOnlyInATransactionOfItsOrganization() throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference charge = chargeOf(payment);

    assertThatExceptionOfType(TenantTransactionViolationException.class)
        .isThrownBy(() -> announcements.announce(a, payment, charge, 5));
    assertThatExceptionOfType(TenantTransactionViolationException.class)
        .isThrownBy(() -> announcements.unanswered(a, payment));
    assertThatExceptionOfType(TenantTransactionViolationException.class)
        .isThrownBy(() -> announcements.answered(a, payment, charge, Instant.now()));
  }

  /**
   * O valor vai para o endereço de uma requisição, então a tabela recusa o que não serve para isso.
   */
  @ParameterizedTest
  @ValueSource(strings = {"", "a/b", "a b", "../orders", "a?b"})
  void theTableRefusesWhatIsNotAReference(String unusable) throws SQLException {
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);

    assertThatThrownBy(() -> PaymentFixture.texts(WRITE, a.value(), payment.value(), unusable))
        .isInstanceOfSatisfying(
            SQLException.class, refusal -> assertThat(refusal.getSQLState()).isEqualTo("23514"));
    assertThatThrownBy(
            () -> PaymentFixture.texts(WRITE, a.value(), payment.value(), "a".repeat(65)))
        .isInstanceOfSatisfying(
            SQLException.class, refusal -> assertThat(refusal.getSQLState()).isEqualTo("23514"));
    assertThat(PaymentFixture.texts(WRITE, a.value(), payment.value(), "a".repeat(64))).hasSize(1);
  }

  // ------------------------------------------------------------------------------------- o cenário

  /** O mesmo pagamento em outra organização, com uma cobrança própria. */
  private static final String COPY =
      "insert into public.payments"
          + " select (jsonb_populate_record(p, jsonb_build_object("
          + "   'tenant_id', ?::uuid, 'provider_reference', 'another-charge'))).*"
          + " from public.payments p where p.id = ? returning id::text";

  private static final String WRITE =
      "insert into public.payment_notifications (tenant_id, payment_id, provider_reference)"
          + " values (?, ?, ?) returning provider_reference";

  private static final String REFERENCE_OF =
      "select provider_reference from public.payments where id = ?";

  private NotificationOutcome announce(ProviderReference charge, PaymentId payment) {
    return receive.execute(new PaymentNotification(charge, Optional.of(payment)));
  }

  /** Um pedido de que a plataforma nunca teve notícia. */
  private static ProviderReference order() {
    return new ProviderReference("ORDE_" + UUID.randomUUID());
  }

  private static ChargeObservation paid(PaymentId payment, ProviderReference charge) {
    return new ChargeObservation.Paid(new ReceivedMoney(payment, charge, Money.brl(4990)));
  }

  private static ProviderReference chargeOf(PaymentId payment) throws SQLException {
    return new ProviderReference(PaymentFixture.texts(REFERENCE_OF, payment.value()).getFirst());
  }

  /** Um Pix cuja criação nunca foi respondida, dado como não pago e esquecido. */
  private PaymentId lostPixThatExpired() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(40));
    assertThat(reconcile.execute(due(a, pix))).containsExactly(ConfirmationOutcome.CLOSED_UNPAID);
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).isEmpty();
    assertThat(nextCheck(pix)).isEmpty();
    return pix;
  }

  /** O que um operador deixa aqui, sem o operador ({@code PaymentTreatmentIntegrationTest}). */
  private static void located(PaymentId payment, ProviderReference charge) throws SQLException {
    update(
        "update public.payment_checks set located_charge = ?, located_at = clock_timestamp()"
            + " where payment_id = ?",
        charge.value(),
        payment.value());
  }

  /** As cobranças de {@code payment} que esperam uma resposta. */
  private static List<String> waiting(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select provider_reference from public.payment_notifications"
            + " where payment_id = ? and answered_at is null order by received_at",
        payment.value());
  }

  private static List<String> reasonsOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select reason from public.payment_divergences where payment_id = ?", payment.value());
  }
}
