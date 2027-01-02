package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * R-20: escolher outro método com uma cobrança aberta, no PostgreSQL e com a role de runtime. O
 * código de um Pix continua podendo ser pago no provedor, então a plataforma pergunta por ele antes
 * de aceitar a segunda compra, e só cobra de novo quando o provedor o mostra encerrado sem
 * dinheiro.
 *
 * <p>O que todo teste daqui protege: nunca duas cobranças que ainda possam ser pagas, nunca dois
 * períodos, e nunca dinheiro de que ninguém fique sabendo. As corridas usam transações reais; o
 * provedor é o que o teste controla.
 */
@IntegrationTest
class PaymentMethodChangeIntegrationTest extends PaymentJourney {

  /** As cobranças pedidas ao provedor: é aqui que se vê se alguém seria cobrado duas vezes. */
  private final AtomicInteger charges = new AtomicInteger();

  @BeforeEach
  void everyChargeIsCounted() {
    provider.beforeAnsweringACreation(outcome -> charges.incrementAndGet());
  }

  // ----------------------------------------------------------------------- o que o provedor mostra

  /**
   * O Pix tinha acabado de ser pago e a confirmação ainda não tinha chegado. É ele que ativa o
   * plano, com o próprio identificador, e a pessoa fica sabendo que já tem um PRO.
   */
  @Test
  void aPixThatWasJustPaidActivatesThePlanAndTheCardIsNotCharged() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    List<String> reference = referenceOf(pix);

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaidPlanInForceException.class);

    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(referenceOf(pix)).isEqualTo(reference);
    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(charges).hasValue(1);
    assertThat(events())
        .containsExactlyInAnyOrder(
            "payment.created IDENTITY",
            "payment.confirmed SYSTEM",
            "subscription.activated SYSTEM");
  }

  /**
   * "Pendente" não garante que o Pix nunca será pago. Ele fica como estava, continua na fila da
   * reconciliação, e quando o provedor o encerra a organização pode escolher outro método. O que
   * impede a troca é o Pix, e não o cartão escolhido.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentMethod.class,
      names = {"CREDIT_CARD", "DEBIT_CARD"})
  void aPixThatStillWaitsIsKeptAndTheOrganizationIsFreeWhenItEnds(PaymentMethod another)
      throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId pix = buy(PaymentMethod.PIX);
    List<String> before = wholeRow(pix);

    assertThatThrownBy(() -> buy(another)).isInstanceOf(PaymentInProgressException.class);

    assertThat(wholeRow(pix)).isEqualTo(before);
    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(events()).containsExactly("payment.created IDENTITY");
    assertThat(asked).hasValue(1);
    assertThat(charges).hasValue(1);
    assertThat(nextCheck(pix)).as("the reconciliation goes on asking").isPresent();

    passed(pix, Duration.ofMinutes(33));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    buy(another);
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX EXPIRED 4990 2", another + " PROCESSING 4990 1");
  }

  /**
   * O provedor demora demais, primeiro na pergunta e depois na cobrança nova. Nos dois casos uma
   * cobrança pode existir sem que se saiba: nenhum outro método é aceito, e nada é pedido de novo.
   */
  @Test
  void aProviderThatTimesOutNeverFreesTheOrganization() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.TIMEOUT);

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(asked).hasValue(1);
    assertThat(charges).hasValue(1);

    provider.whenAskedAbout(ChargeObservation.Canceled::new);
    buy(PaymentMethod.CREDIT_CARD);
    theProviderAnswersByItself();
    assertThatThrownBy(() -> buy(PaymentMethod.DEBIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);

    assertThat(historyOf(pix)).containsExactly("CREATED", "AWAITING_PAYMENT", "CANCELED");
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
    assertThat(charges).hasValue(2);
  }

  /**
   * O Pix que impediu a troca é pago depois da recusa: um período, e nenhum dinheiro a devolver.
   */
  @Test
  void aPixPaidAfterTheChangeWasRefusedIsAnOrdinaryPayment() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Pending::new);
    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);

    theProviderAnswersByItself();
    passed(pix, Duration.ofMinutes(1));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.ACTIVATED);
    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(divergencesOf(pix)).isEmpty();
    assertThat(charges).hasValue(1);
  }

  /** Sem resposta não se sabe se foi paga: ninguém é cobrado, e a reconciliação resolve. */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aChargeThatNobodyKnowsAboutBlocksTheChange(PaymentMethod first) throws SQLException {
    PaymentId open = buy(first);
    provider.whenAsked(reference -> new ChargeObservation.Unknown());
    PaymentMethod another =
        first == PaymentMethod.PIX ? PaymentMethod.CREDIT_CARD : PaymentMethod.PIX;

    assertThatThrownBy(() -> buy(another)).isInstanceOf(PaymentInProgressException.class);

    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(charges).hasValue(1);
    assertThat(nextCheck(open)).isPresent();
    theProviderAnswersByItself();
    passed(open, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, open))).contains(ConfirmationOutcome.ACTIVATED);
    assertThat(paidPeriods(a)).containsExactly(open.toString());
  }

  /** O provedor mostra o fim sem dinheiro: quem encerra é a plataforma, e a troca acontece. */
  @ParameterizedTest
  @CsvSource({
    "PIX,         CANCELED, CREDIT_CARD, CANCELED",
    "PIX,         DECLINED, DEBIT_CARD,  DECLINED",
    "CREDIT_CARD, DECLINED, PIX,         DECLINED",
    "DEBIT_CARD,  CANCELED, PIX,         CANCELED"
  })
  void aChargeThatTheProviderEndedGivesWayToAnotherMethod(
      PaymentMethod first, String shown, PaymentMethod second, String status) throws SQLException {
    PaymentId ended = buy(first);
    provider.whenAskedAbout(payment ->
        shown.equals("CANCELED")
            ? new ChargeObservation.Canceled(payment)
            : new ChargeObservation.Declined(payment));

    PaymentId next = buy(second);

    assertThat(historyOf(ended)).last().isEqualTo(status);
    assertThat(next).isNotEqualTo(ended);
    assertThat(PaymentFixture.of(a)).hasSize(2);
    assertThat(charges).hasValue(2);
    assertThat(events())
        .containsExactlyInAnyOrder(
            "payment.created IDENTITY",
            "payment." + status.toLowerCase() + " SYSTEM",
            "payment.created IDENTITY");
  }

  /**
   * O prazo do Pix passou. Até a margem terminar um pagamento do último segundo ainda pode
   * aparecer; depois dela, um provedor que ainda o mostra sem pagamento encerra a espera na hora,
   * sem que a pessoa precise aguardar a rotina.
   */
  @Test
  void aPixPastItsDeadlineGivesWayOnlyAfterTheMargin() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Pending::new);

    passed(pix, Duration.ofMinutes(31));
    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(charges).hasValue(1);

    passed(pix, Duration.ofMinutes(2));
    buy(PaymentMethod.CREDIT_CARD);
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX EXPIRED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
  }

  /**
   * A resposta da criação se perdeu: não há por que perguntar, e o relógio não decide por esta
   * compra, porque o provedor pode ter anunciado a cobrança. A rotina, que sabe disso, decide.
   */
  @Test
  void aPixWithoutItsReferenceIsLeftToTheReconciliation() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(40));

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(asked).hasValue(0);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX PROCESSING 4990 1");

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    provider.follow(SimulatedScenario.APPROVED);
    buy(PaymentMethod.CREDIT_CARD);
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX EXPIRED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
  }

  /** Chegou dinheiro que não confere: fica registrado, e ninguém é cobrado outra vez. */
  @Test
  void moneyOfAnotherAmountIsRecordedAndBlocksTheChange() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(new ReceivedMoney(pix, reference, Money.brl(4989))));

    for (int attempt = 0; attempt < 2; attempt++) {
      assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
          .isInstanceOf(PaymentInProgressException.class);
    }

    assertThat(divergencesOf(pix)).as("the same money, once").hasSize(1);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX AWAITING_PAYMENT 4990 1");
    assertThat(paidPeriods(a)).isEmpty();
    assertThat(charges).hasValue(1);
  }

  // ----------------------------------------------------------------- o que o provedor já anunciou

  /**
   * O provedor fez duas cobranças para o mesmo cartão. A que o pagamento conhece foi recusada; a
   * outra, já anunciada, ninguém consultou ainda, e foi paga. Encerrar o pagamento pela primeira
   * não libera nada: por qualquer método, a compra espera a resposta sobre a segunda.
   */
  @Test
  void aSecondChargeThatWasAnnouncedHoldsAnyPurchaseUntilItIsAnswered() throws SQLException {
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    ProviderReference second = new ProviderReference("SEGUNDA-" + UUID.randomUUID());
    theProviderAnnounces(card, second);
    provider.whenAsked(reference ->
        reference.equals(second)
            ? new ChargeObservation.Paid(new ReceivedMoney(card, reference, Money.brl(4990)))
            : new ChargeObservation.Declined(card));

    for (PaymentMethod method : PaymentMethod.values()) {
      if (method != PaymentMethod.CREDIT_CARD) {
        assertThatThrownBy(() -> buy(method)).isInstanceOf(PaymentInProgressException.class);
      }
    }
    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .as("the first one ended, and the same method waits too")
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD DECLINED 4990 2");
    assertThat(charges).hasValue(1);

    isDue(card);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(divergencesOf(card)).as("the money that nobody would have known about").hasSize(1);
    buy(PaymentMethod.PIX);
    assertThat(charges).hasValue(2);
  }

  /**
   * Expirar é o único fim que o relógio decide. Se depois dele o provedor tem algo a dizer da mesma
   * cobrança, pode ser o dinheiro que chegou tarde: a compra espera a resposta.
   */
  @Test
  void anExpiredPixThatTheProviderSpeaksOfAgainHoldsThePurchase() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Pending::new);
    passed(pix, Duration.ofMinutes(33));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    theProviderAnnounces(pix, new ProviderReference(referenceOf(pix).getFirst()));

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(charges).hasValue(1);

    theProviderAnswersByItself();
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(reasonsOf(pix)).containsExactly("LATE_PAYMENT");
    buy(PaymentMethod.CREDIT_CARD);
    assertThat(charges).hasValue(2);
  }

  /**
   * O cartão foi recusado na hora, e a notificação da recusa chega em seguida. É a própria
   * cobrança, e quem a encerrou foi o provedor: a pessoa tenta outro cartão sem esperar.
   */
  @Test
  void theNoticeOfAChargeThatTheProviderRefusedHoldsNothing() throws SQLException {
    provider.follow(SimulatedScenario.DECLINED);
    PaymentId refused = buy(PaymentMethod.CREDIT_CARD);
    theProviderAnnounces(refused, new ProviderReference(referenceOf(refused).getFirst()));

    provider.follow(SimulatedScenario.APPROVED);
    assertThat(buy(PaymentMethod.CREDIT_CARD)).isNotEqualTo(refused);
    assertThat(charges).hasValue(2);
  }

  /**
   * O provedor estava fora do ar, e a cobrança foi dada como nunca criada. Se depois ele anuncia
   * uma, foi criada, e pode ter sido paga: o pagamento não conhece nenhuma, e ela conta mesmo
   * assim.
   */
  @Test
  void aChargeThatWasSaidNeverToExistHoldsThePurchaseWhenItIsAnnounced() throws SQLException {
    provider.follow(SimulatedScenario.UNAVAILABLE);
    PaymentId never = buy(PaymentMethod.CREDIT_CARD);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CANCELED 4990 1");
    theProviderAnnounces(never, new ProviderReference("PERDIDA-" + UUID.randomUUID()));

    provider.follow(SimulatedScenario.APPROVED);
    assertThatThrownBy(() -> buy(PaymentMethod.PIX)).isInstanceOf(PaymentInProgressException.class);
  }

  /** O que foi anunciado de A não segura B; e, sem resposta por um dia, não segura mais nem A. */
  @Test
  void anAnnouncementHoldsOnlyItsOrganizationAndOnlyForADay() throws SQLException {
    provider.follow(SimulatedScenario.DECLINED);
    PaymentId refused = buy(PaymentMethod.CREDIT_CARD);
    theProviderAnnounces(refused, new ProviderReference("SEGUNDA-" + UUID.randomUUID()));

    buy(owner(plans.organizationOnFree("Outra compradora")), PaymentMethod.PIX);
    assertThatThrownBy(() -> buy(PaymentMethod.PIX)).isInstanceOf(PaymentInProgressException.class);

    asIfReplicated(
        "update public.payment_notifications set received_at = received_at - interval '24 hours'"
            + " where payment_id = ?",
        refused.value());
    buy(PaymentMethod.PIX);
    assertThat(PaymentFixture.of(a)).hasSize(2);
  }

  // ---------------------------------------------------------------- enquanto o provedor responde

  /** Um provedor lento não segura conexão, transação nem o plano da organização. */
  @Test
  void nothingIsLockedWhileTheProviderIsAsked() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    List<String> seen = new ArrayList<>();
    provider.whenAskedAbout(payment -> {
      seen.add("open: " + TransactionSynchronizationManager.isActualTransactionActive());
      seen.addAll(readNow("select 'plan' from public.usage where tenant_id = ? for update nowait"));
      seen.addAll(
          readNow("select 'payment' from public.payments where tenant_id = ? for update nowait"));
      return new ChargeObservation.Pending(payment);
    });

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);

    assertThat(seen).containsExactly("open: false", "plan", "payment");
    assertThat(historyOf(pix)).containsExactly("CREATED", "AWAITING_PAYMENT");
  }

  /**
   * O provedor respondeu "pendente" e, antes de a compra decidir de novo, a notificação do
   * pagamento foi tratada. A resposta velha não vale nada: vale o que está gravado.
   */
  @Test
  void aConfirmationThatArrivesDuringTheQuestionWins() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(payment -> {
      theProviderAnswersByItself();
      confirmNow(payment);
      return new ChargeObservation.Pending(payment);
    });

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaidPlanInForceException.class);

    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(charges).hasValue(1);
  }

  /**
   * A notificação chega enquanto o provedor ainda responde "pendente" à compra. Ela só anota a
   * cobrança e antecipa a consulta: a compra é recusada, e é a rotina que encontra o dinheiro.
   */
  @Test
  void aNotificationThatArrivesDuringTheQuestionIsNotLost() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(payment -> {
      assertThat(notifyAbout(payment)).isEqualTo(NotificationOutcome.RECORDED);
      return new ChargeObservation.Pending(payment);
    });

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PaymentInProgressException.class);
    assertThat(paidPeriods(a)).isEmpty();

    theProviderAnswersByItself();
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.ACTIVATED);
    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(charges).hasValue(1);
  }

  /** Deixou de ser OWNER enquanto o provedor respondia: o Pix se encerra, e nada é comprado. */
  @Test
  void whoLosesTheRoleDuringTheQuestionBuysNothing() throws SQLException {
    owner(a);
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(payment -> {
      try {
        TenantAccessScenario.changeRole(a, owner.context().identityId(), "ADMIN");
      } catch (SQLException failure) {
        throw new AssertionError(failure);
      }
      return new ChargeObservation.Canceled(payment);
    });

    assertThatThrownBy(() -> buy(PaymentMethod.CREDIT_CARD))
        .isInstanceOf(PermissionDeniedException.class);

    assertThat(historyOf(pix)).last().isEqualTo("CANCELED");
    assertThat(PaymentFixture.of(a)).hasSize(1);
    assertThat(charges).hasValue(1);
  }

  /**
   * O Pix tinha sido pago: a consulta ativou o PRO, e em seguida o banco não respondeu a tempo. A
   * resposta não diz que nada mudou, porque mudou; repetir com a mesma chave mostra o que é.
   */
  @Test
  void aDatabaseThatStopsAnsweringAfterTheQuestionIsNotReportedAsNothingChanged()
      throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    CreatePaymentCommand card =
        new CreatePaymentCommand(
            owner,
            "compra-" + UUID.randomUUID(),
            PaidPlan.PRO,
            PaymentMethod.CREDIT_CARD,
            SyntheticPayer.DOCUMENT);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      CreatePaymentUseCase interrupted =
          purchasing(question -> {
            ConfirmationOutcome outcome = confirmation.execute(question);
            hold(holder, "select 1 from public.usage where tenant_id = ? for update");
            return outcome;
          });

      assertThatThrownBy(() -> interrupted.execute(card))
          .isInstanceOf(PurchaseNotDecidedException.class)
          .hasCauseInstanceOf(TransientDataAccessException.class);
      holder.rollback();
    }

    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(charges).hasValue(1);
    assertThatThrownBy(() -> create.execute(card)).isInstanceOf(PaidPlanInForceException.class);
  }

  /** O Pix aberto de A não impede B, e a compra de B não faz ninguém perguntar por ele. */
  @Test
  void theOpenChargeOfAnotherOrganizationIsNotInTheWay() throws SQLException {
    PaymentId ofA = buy(PaymentMethod.PIX);
    TenantId b = plans.organizationOnFree("Outra compradora");

    buy(owner(b), PaymentMethod.CREDIT_CARD);

    assertThat(asked).hasValue(0);
    assertThat(historyOf(ofA)).containsExactly("CREATED", "AWAITING_PAYMENT");
    assertThat(PaymentFixture.of(b)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
  }

  // ------------------------------------------------------------------------------------- corridas

  /**
   * O Pix foi pago. Quatro trocas e quatro confirmações ao mesmo tempo: um período, um pagamento.
   */
  @RepeatedTest(5)
  void changesAgainstConfirmationsActivateOnePeriod() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);

    List<String> outcomes =
        simultaneously(
            8, i -> i % 2 == 0 ? change(PaymentMethod.CREDIT_CARD) : confirmNow(pix).name());

    assertThat(outcomes)
        .allMatch(outcome -> List.of("plan in force", "ACTIVATED", "UNCHANGED").contains(outcome));
    assertThat(outcomes).filteredOn("plan in force"::equals).hasSize(4);
    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(divergencesOf(pix)).isEmpty();
    assertThat(charges).hasValue(1);
  }

  /**
   * O Pix foi pago, e tudo acontece junto: a pessoa troca de método em mais de uma aba, o provedor
   * notifica e a rotina pergunta. Um período, um pagamento, e nenhum dinheiro a devolver.
   */
  @RepeatedTest(5)
  void changesNotificationsAndTheRoutineTogetherActivateOnePeriod() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(1));

    List<String> outcomes =
        simultaneously(
            9,
            i ->
                switch (i % 3) {
                  case 0 -> change(PaymentMethod.CREDIT_CARD);
                  case 1 -> notifyAbout(pix).name();
                  default -> reconcile.execute(due(a, pix)).toString();
                });

    assertThat(outcomes).filteredOn("plan in force"::equals).hasSize(3);
    assertThat(outcomes).filteredOn("RECORDED"::equals).hasSize(3);
    isDue(pix);
    reconcile.execute(due(a, pix));
    assertThat(PaymentFixture.of(a)).containsExactly("PIX CONFIRMED 4990 2");
    assertThat(paidPeriods(a)).containsExactly(pix.toString());
    assertThat(divergencesOf(pix)).isEmpty();
    assertThat(charges).hasValue(1);
  }

  /** O provedor cancelou o Pix. Oito trocas ao mesmo tempo: um encerramento e uma cobrança nova. */
  @RepeatedTest(5)
  void changesAfterACancellationMakeOneCharge() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Canceled::new);

    List<String> outcomes = simultaneously(8, i -> change(PaymentMethod.CREDIT_CARD));

    assertThat(outcomes).containsOnly("answered");
    assertThat(historyOf(pix)).containsExactly("CREATED", "AWAITING_PAYMENT", "CANCELED");
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX CANCELED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
    assertThat(events()).containsOnlyOnce("payment.canceled SYSTEM");
    assertThat(charges).hasValue(2);
  }

  /** O prazo venceu. A rotina e as trocas o encerram ao mesmo tempo, e ele só vence uma vez. */
  @RepeatedTest(5)
  void changesAgainstTheExpirationExpireItOnce() throws Exception {
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.whenAskedAbout(ChargeObservation.Pending::new);
    passed(pix, Duration.ofMinutes(33));

    List<String> outcomes =
        simultaneously(
            8,
            i ->
                i % 2 == 0
                    ? change(PaymentMethod.CREDIT_CARD)
                    : reconcile.execute(due(a, pix)).toString());

    assertThat(outcomes).filteredOn("answered"::equals).hasSize(4);
    assertThat(PaymentFixture.of(a))
        .containsExactly("PIX EXPIRED 4990 2", "CREDIT_CARD PROCESSING 4990 1");
    assertThat(events()).containsOnlyOnce("payment.expired SYSTEM");
    assertThat(charges).hasValue(2);
  }

  /**
   * Dois métodos disputados por oito requisições, sem nada aberto antes, com um provedor que
   * aprova, que não decide e que cancela. Podem existir várias cobranças encerradas; o que nunca
   * existe são duas que ainda possam ser pagas, dois períodos, ou uma cobrança pedida sem o
   * pagamento dela.
   */
  @ParameterizedTest
  @EnumSource(
      value = SimulatedScenario.class,
      names = {"APPROVED", "PENDING", "CANCELED"})
  void methodsAtOnceNeverLeaveTwoChargesThatCanBePaid(SimulatedScenario scenario) throws Exception {
    for (int round = 0; round < 3; round++) {
      a = plans.organizationOnFree("Dois métodos");
      owner = owner(a);
      charges.set(0);
      provider.follow(scenario);

      List<String> outcomes =
          simultaneously(
              8, i -> change(i % 2 == 0 ? PaymentMethod.PIX : PaymentMethod.CREDIT_CARD));

      List<String> payments = PaymentFixture.of(a);
      assertThat(outcomes).contains("answered");
      assertThat(payments).hasSize(charges.get());
      assertThat(payments)
          .as("still payable, or paid")
          .filteredOn(payment -> !payment.contains("CANCELED"))
          .hasSizeLessThanOrEqualTo(1);
      assertThat(paidPeriods(a)).hasSizeLessThanOrEqualTo(1);
      if (scenario == SimulatedScenario.PENDING) {
        assertThat(payments).as("nothing ended, so nothing gave way").hasSize(1);
      }
    }
  }

  // ------------------------------------------------------------------------------------ o cenário

  /** Uma compra, e como ela terminou para quem a pediu. */
  private String change(PaymentMethod method) {
    try {
      buy(method);
      return "answered";
    } catch (PaidPlanInForceException refused) {
      return "plan in force";
    } catch (PaymentInProgressException refused) {
      return "in progress";
    }
  }

  /** O provedor avisa que há algo a saber da cobrança do pagamento, com a origem já conferida. */
  private NotificationOutcome notifyAbout(PaymentId payment) {
    try {
      ProviderReference charge = new ProviderReference(referenceOf(payment).getFirst());
      return new DefaultReceivePaymentNotificationUseCase(
              provider.provider(), announcements, checks, systemAccess, transactions)
          .execute(new PaymentNotification(charge, Optional.of(payment)));
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  /** Como faria a rotina, depois de uma notificação, sem esperar a vez do pagamento na fila. */
  private ConfirmationOutcome confirmNow(PaymentId payment) {
    return confirmation.execute(new ConfirmPaymentCommand(owner.context(), payment));
  }

  /**
   * Bloqueia uma linha de A em {@code holder}, até que a transação dele termine. A espera tem
   * limite: se a compra ainda segurasse a linha enquanto pergunta ao provedor, os dois lados
   * esperariam um pelo outro, e o teste ficaria parado em vez de falhar.
   */
  private void hold(Connection holder, String sql) {
    try (Statement session = holder.createStatement();
        PreparedStatement statement = holder.prepareStatement(sql)) {
      session.execute("set local lock_timeout = '5s'");
      statement.setObject(1, a.value());
      statement.executeQuery();
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  private static List<String> reasonsOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select reason from public.payment_divergences where payment_id = ?", payment.value());
  }

  private List<String> readNow(String sql) {
    try {
      return PaymentFixture.texts(sql, a.value());
    } catch (SQLException failure) {
      throw new AssertionError(failure);
    }
  }

  private static List<String> referenceOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select provider_reference from public.payments where id = ?", payment.value());
  }

  private static List<String> wholeRow(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select to_jsonb(p) from public.payments p where id = ?", payment.value());
  }
}
