package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiters;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.AuditTrailFault;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators.PaymentOperator;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * O provedor passa a negar um pagamento que está confirmado aqui, no PostgreSQL real, com a role de
 * runtime e com o login de um operador.
 *
 * <p>O que prova: a contradição chama uma pessoa e continua chamando até ela responder; nem o
 * pagamento nem o plano mudam por causa dela; a mesma resposta, repetida ou simultânea, é um só
 * registro; o que uma pessoa apurou encerra a espera, e uma nova contradição depois disso volta a
 * chamar; e nada disso aparece para a organização antes de ser um fato sobre o dinheiro dela. Quem
 * pode agir, e com quais argumentos, está em {@code PaymentTreatmentIntegrationTest}, junto com os
 * outros atos do operador.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentContradictionIntegrationTest extends PaymentJourney {

  private static final String REFERENCE = "PAG-TEST-0001";

  @Autowired private ListAuditEventsUseCase trail;

  private PaymentOperator operator;

  @BeforeEach
  void anOperatorOfPayments() throws SQLException {
    operator = PaymentOperators.register();
  }

  // ------------------------------------------------------------------------- chama e espera alguém

  /** O registro, o evento e o aviso no log; e o plano da organização, como estava. */
  @ParameterizedTest
  @ValueSource(strings = {"DECLINED", "CANCELED"})
  void aConfirmedPaymentThatTheProviderDeniesWaitsForAPerson(String answer, CapturedOutput output)
      throws SQLException {
    PaymentId payment = paid();
    long waiting = untreatedContradictions();
    List<String> before = events();

    assertThat(theProviderDenies(payment, answer))
        .containsExactly(ConfirmationOutcome.CONTRADICTED);

    assertThat(contradictionsOf(payment)).containsExactly(answer);
    assertThat(untreatedContradictions()).isEqualTo(waiting + 1);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CONFIRMED 4990 2");
    assertThat(periods()).containsExactly("ACTIVE");
    assertThat(events())
        .hasSize(before.size() + 1)
        .containsAll(before)
        .contains("payment.contradiction_detected SYSTEM");
    assertThat(output.getAll().lines().filter(line -> line.contains("now shows it as")))
        .singleElement()
        .satisfies(line ->
            assertThat(line)
                .contains(" WARN ")
                .contains("Payment " + payment + " is confirmed here")
                .endsWith("shows it as " + answer)
                .doesNotContain(referenceOf(payment)));
  }

  /** O provedor repete o que disse toda vez que é consultado. Uma pessoa já foi chamada. */
  @Test
  void theSameAnswerAgainIsNotAnotherContradiction(CapturedOutput output) throws SQLException {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    List<String> before = events();

    assertThat(theProviderDenies(payment, "CANCELED"))
        .containsExactly(ConfirmationOutcome.UNCHANGED);
    assertThat(theProviderDenies(payment, "DECLINED"))
        .as("nor is another way of saying that the money is not there")
        .containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(contradictionsOf(payment)).containsExactly("CANCELED");
    assertThat(events()).isEqualTo(before);
    assertThat(output.getAll().lines().filter(line -> line.contains("now shows it as"))).hasSize(1);
  }

  /** Voltar a mostrar o dinheiro não encerra nada sozinho: ninguém sabe ainda o que aconteceu. */
  @Test
  void theProviderShowingTheMoneyAgainDoesNotAnswerForAPerson() throws SQLException {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    long waiting = untreatedContradictions();

    theProviderAnswersByItself();
    theProviderAnnounces(payment, new ProviderReference(referenceOf(payment)));
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment))).containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(untreatedContradictions()).isEqualTo(waiting);
  }

  /**
   * Sem o evento de auditoria não há registro, e o provedor continua sem ter sido ouvido: a
   * pergunta é feita de novo, e da próxima vez a contradição é registrada.
   */
  @Test
  void aContradictionThatCouldNotBeAuditedIsHeardAgain(CapturedOutput output) throws SQLException {
    PaymentId payment = paid();
    AuditTrailFault.during(
        a,
        () ->
            assertThatThrownBy(() -> theProviderDenies(payment, "CANCELED"))
                .hasMessageContaining(AuditTrailFault.MESSAGE));
    assertThat(contradictionsOf(payment)).isEmpty();
    assertThat(output.getAll()).doesNotContain("now shows it as");

    isDue(payment);
    assertThat(reconcile.execute(due(a, payment)))
        .containsExactly(ConfirmationOutcome.CONTRADICTED);

    assertThat(contradictionsOf(payment)).containsExactly("CANCELED");
  }

  // --------------------------------------------------------------------------- o que a pessoa
  // apura

  /** O painel do provedor mostra a cobrança paga. Tudo continua como estava, menos a espera. */
  @Test
  void aPersonWhoFindsTheMoneyThereEndsTheWait() throws SQLException {
    PaymentId payment = paid();
    long waiting = untreatedContradictions();
    theProviderDenies(payment, "CANCELED");
    waitingSince2001(payment);
    assertThat(operator.waiting())
        .anySatisfy(
            row -> assertThat(row).startsWith(a + " " + payment + " null CONTRADICTED 2001-01-01"));

    assertThat(operator.dismissContradiction(a, payment, REFERENCE).getFirst())
        .startsWith(payment + " CONFIRMED false ");

    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(payment.toString()));
    assertThat(untreatedContradictions()).isEqualTo(waiting);
    assertThat(periods()).containsExactly("ACTIVE");
    assertThat(actsOf(operator)).containsExactly("payment.contradiction_dismissed " + payment);
    assertThat(operator.history(a, payment))
        .anySatisfy(row -> assertThat(row).contains("CONTRADICTION_DETECTED CANCELED"))
        .last()
        .satisfies(row ->
            assertThat(row)
                .contains("STILL_PAID")
                .endsWith(operator.identity().handle() + " " + REFERENCE));
    assertRefused(() -> operator.dismissContradiction(a, payment, REFERENCE), "NXO03");
  }

  /** O que a pessoa apurou vale para o que ela viu, e não para o que vier depois. */
  @Test
  void aNewContradictionAfterThatCallsSomebodyAgain() throws SQLException {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    operator.dismissContradiction(a, payment, REFERENCE);
    long waiting = untreatedContradictions();

    assertThat(theProviderDenies(payment, "DECLINED"))
        .containsExactly(ConfirmationOutcome.CONTRADICTED);

    assertThat(contradictionsOf(payment)).containsExactly("CANCELED", "DECLINED");
    assertThat(untreatedContradictions()).isEqualTo(waiting + 1);
    operator.dismissContradiction(a, payment, REFERENCE);
    assertThat(untreatedContradictions()).isEqualTo(waiting);
  }

  /**
   * O dinheiro saiu, e isso explica por que o provedor deixou de mostrar o pagamento: a espera
   * termina com o registro da saída, e nenhuma resposta igual volta a chamar alguém.
   */
  @ParameterizedTest
  @ValueSource(strings = {"REFUND", "CHARGEBACK"})
  void theRecordOfTheMoneyThatLeftEndsTheWaitForGood(String kind) throws SQLException {
    PaymentId payment = paid();
    long waiting = untreatedContradictions();
    theProviderDenies(payment, "CANCELED");

    assertThat(operator.reverse(a, payment, kind, REFERENCE).getFirst())
        .startsWith(payment + " CONFIRMED true ");

    assertThat(untreatedContradictions()).isEqualTo(waiting);
    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(payment.toString()));
    assertThat(theProviderDenies(payment, "CANCELED"))
        .containsExactly(ConfirmationOutcome.UNCHANGED);
    assertThat(contradictionsOf(payment)).hasSize(1);
    assertRefused(() -> operator.dismissContradiction(a, payment, REFERENCE), "NXO03");
  }

  /**
   * A devolução ou a contestação foi registrada antes de o provedor anunciar: não há nada a apurar.
   */
  @ParameterizedTest
  @ValueSource(strings = {"REFUND", "CHARGEBACK"})
  void theAnnouncementOfAReversalThatIsAlreadyRecordedCallsNobody(String kind) throws SQLException {
    PaymentId payment = paid();
    operator.reverse(a, payment, kind, REFERENCE);
    List<String> before = events();

    assertThat(theProviderDenies(payment, "CANCELED"))
        .containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(contradictionsOf(payment)).isEmpty();
    assertThat(events()).isEqualTo(before);
  }

  // ------------------------------------------------------------------- a compra feita duas vezes

  /**
   * Um pagamento em duplicidade não comprou período nenhum, e o destino do dinheiro dele é
   * registrado na própria divergência. Os dois resultados possíveis dizem que o dinheiro não está
   * mais no provedor: quando ele o confirma, não há nada a apurar.
   */
  @ParameterizedTest
  @ValueSource(strings = {"MONEY_RETURNED", "NOTHING_TO_RETURN"})
  void aDuplicateThatWasDealtWithExplainsWhatTheProviderSaysLater(String outcome)
      throws SQLException {
    PaymentId second = duplicate();
    operator.treat(a, divergenceOf(second), outcome, REFERENCE);
    List<String> before = events();

    assertThat(theProviderDenies(second, "CANCELED"))
        .containsExactly(ConfirmationOutcome.UNCHANGED);

    assertThat(contradictionsOf(second)).isEmpty();
    assertThat(events()).isEqualTo(before);
  }

  /** O provedor pode anunciar antes de a pessoa registrar. Um só registro responde pelos dois. */
  @ParameterizedTest
  @ValueSource(strings = {"MONEY_RETURNED", "NOTHING_TO_RETURN"})
  void dealingWithADuplicateAlsoEndsTheContradictionThatCameFirst(String outcome)
      throws SQLException {
    PaymentId second = duplicate();
    long waiting = untreatedContradictions();
    assertThat(theProviderDenies(second, "CANCELED"))
        .containsExactly(ConfirmationOutcome.CONTRADICTED);
    waitingSince2001(second);
    assertThat(operator.waiting())
        .anySatisfy(row -> assertThat(row).contains(second + " null CONTRADICTED"));

    operator.treat(a, divergenceOf(second), outcome, REFERENCE);

    assertThat(untreatedContradictions()).isEqualTo(waiting);
    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(second.toString()));
    assertRefused(() -> operator.dismissContradiction(a, second, REFERENCE), "NXO03");
    assertThat(theProviderDenies(second, "DECLINED"))
        .containsExactly(ConfirmationOutcome.UNCHANGED);
    assertThat(contradictionsOf(second)).containsExactly("CANCELED");
  }

  /**
   * O dinheiro de uma segunda cobrança voltou, e isso não diz nada sobre a cobrança que pagou o
   * PRO: se o provedor passa a negar esta, alguém precisa olhar.
   */
  @Test
  void theMoneyOfAnotherChargeExplainsNothingAboutThePayment() throws SQLException {
    PaymentId payment = paid();
    ProviderReference second = new ProviderReference("SEGUNDA-" + UUID.randomUUID());
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(new ReceivedMoney(payment, reference, Money.brl(4990))));
    theProviderAnnounces(payment, second);
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment)))
        .containsExactly(ConfirmationOutcome.DIVERGENCE_RECORDED);
    operator.treat(a, divergenceOf(payment), "MONEY_RETURNED", REFERENCE);
    long waiting = untreatedContradictions();

    assertThat(theProviderDenies(payment, "CANCELED"))
        .containsExactly(ConfirmationOutcome.CONTRADICTED);
    waitingSince2001(payment);

    assertThat(untreatedContradictions()).isEqualTo(waiting + 1);
    assertThat(operator.waiting())
        .anySatisfy(row -> assertThat(row).contains(payment + " null CONTRADICTED"));
    assertThat(operator.dismissContradiction(a, payment, REFERENCE)).hasSize(1);
  }

  // --------------------------------------------------------------------------------------- recusas

  @Test
  void whatDoesNotFitIsRefusedAndChangesNothing() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    PaymentId payment = paid();
    assertRefused(() -> operator.dismissContradiction(a, payment, REFERENCE), "NXO03");
    theProviderDenies(payment, "CANCELED");

    assertRefused(() -> operator.dismissContradiction(b, payment, REFERENCE), "NXO02");
    assertRefused(() -> operator.dismissContradiction(a, PaymentId.generate(), REFERENCE), "NXO02");
    for (String unusable : List.of("", "curta", "com espaço no meio", "nome@example.test")) {
      assertRefused(() -> operator.dismissContradiction(a, payment, unusable), "23514");
    }
    AuditTrailFault.during(
        a,
        () ->
            assertThatThrownBy(() -> operator.dismissContradiction(a, payment, REFERENCE))
                .hasMessageContaining(AuditTrailFault.MESSAGE));

    assertThat(treatmentsOf(payment)).isEmpty();
    assertThat(actsOf(operator)).isEmpty();
  }

  /** O banco recusa um registro que não diga o que encerra, ou que encerre a espera de outro. */
  @Test
  void aTreatmentNamesTheContradictionOfItsOwnPayment() throws SQLException {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    UUID contradiction =
        UUID.fromString(
            PaymentFixture.texts(
                    "select id from public.payment_contradictions where payment_id = ?",
                    payment.value())
                .getFirst());
    UUID another = PaymentFixture.confirmed(a, Instant.now());
    String insert =
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, contradiction_id,"
            + " operator_id, reference, treated_at)"
            + " values (?, gen_random_uuid(), ?, ?, ?, ?, 'PAG-TEST-0001', now())";
    UUID someone = operator.identity().id();

    assertThatThrownBy(
            () -> update(insert, a.value(), another, "STILL_PAID", contradiction, someone))
        .hasMessageContaining("payment_treatments_contradiction_fkey");
    assertThatThrownBy(
            () -> update(insert, a.value(), payment.value(), "REFUND", contradiction, someone))
        .hasMessageContaining("payment_treatments_contradiction_consistent");
    assertThatThrownBy(
            () -> update(insert, a.value(), payment.value(), "STILL_PAID", null, someone))
        .hasMessageContaining("payment_treatments_contradiction_consistent");
    update(insert, a.value(), payment.value(), "STILL_PAID", contradiction, someone);
    assertThatThrownBy(
            () -> update(insert, a.value(), payment.value(), "STILL_PAID", contradiction, someone))
        .hasMessageContaining("payment_treatments_one_per_contradiction");
  }

  /**
   * Os eventos existem na trilha e são financeiros, então a trilha da organização, que um ADMIN
   * também lê, não os mostra (GOV-25).
   */
  @Test
  void theTrailOfTheOrganizationSaysNothingOfIt() throws SQLException {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    operator.dismissContradiction(a, payment, REFERENCE);

    assertThat(
            trail
                .execute(
                    new ListAuditEventsQuery(owner, AuditFilter.none(), PageRequest.first(100)))
                .items())
        .extracting(event -> event.action())
        .containsExactly("subscription.activated");
  }

  // ---------------------------------------------------------------------------------- concorrência

  /** Duas instâncias ouvem a mesma resposta ao mesmo tempo: um registro e um evento. */
  @Test
  void answersThatArriveTogetherAreOneContradiction() throws Exception {
    PaymentId payment = paid();
    ConfirmPaymentCommand announced =
        ConfirmPaymentCommand.aboutTheAnnounced(
            new TenantContext(a, Optional.empty()),
            payment,
            new ProviderReference(referenceOf(payment)));
    provider.whenAsked(reference -> new ChargeObservation.Canceled(payment));

    List<ConfirmationOutcome> outcomes = simultaneously(3, i -> confirmation.execute(announced));

    assertThat(outcomes)
        .containsExactlyInAnyOrder(
            ConfirmationOutcome.CONTRADICTED,
            ConfirmationOutcome.UNCHANGED,
            ConfirmationOutcome.UNCHANGED);
    assertThat(contradictionsOf(payment)).hasSize(1);
    assertThat(events()).filteredOn(event -> event.contains("contradiction_detected")).hasSize(1);
  }

  /**
   * O provedor nega de novo enquanto uma pessoa registra que está tudo certo. A resposta espera o
   * registro terminar, e então é uma contradição nova: ela não se perde na que acabou de ser
   * encerrada.
   */
  @Test
  void anAnswerThatArrivesWhileAPersonRegistersIsNotLost() throws Exception {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    theProviderAnnounces(payment, new ProviderReference(referenceOf(payment)));
    isDue(payment);
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection session = operator.connect()) {
      session.setAutoCommit(false);
      try (PreparedStatement dismissal =
          session.prepareStatement(
              "select * from public.dismiss_payment_contradiction(?, ?, 'PAG-TEST-0001')")) {
        dismissal.setObject(1, a.value());
        dismissal.setObject(2, payment.value());
        dismissal.execute();
      }
      Future<List<ConfirmationOutcome>> answer =
          thread.submit(() -> reconcile.execute(due(a, payment)));
      awaitLockWaiter("%from public.payments%for update");

      session.commit();

      assertThat(result(answer)).containsExactly(ConfirmationOutcome.CONTRADICTED);
    } finally {
      thread.shutdownNow();
    }
    assertThat(contradictionsOf(payment)).hasSize(2);
    assertThat(operator.waiting()).anySatisfy(row -> assertThat(row).contains(payment.toString()));
  }

  /**
   * Duas pessoas tratam a mesma contradição ao mesmo tempo, e só uma viu a devolução. Quem ia dizer
   * que o dinheiro continua lá espera a outra terminar e é recusado: os dois registros juntos se
   * contradiriam.
   */
  @Test
  void aDismissalWaitsForTheRefundThatAnotherPersonIsRecording() throws Exception {
    PaymentId payment = paid();
    theProviderDenies(payment, "CANCELED");
    PaymentOperator another = PaymentOperators.register();
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection session = operator.connect()) {
      session.setAutoCommit(false);
      try (PreparedStatement refund =
          session.prepareStatement(
              "select * from public.record_payment_reversal(?, ?, 'REFUND', 'PAG-TEST-0001')")) {
        refund.setObject(1, a.value());
        refund.setObject(2, payment.value());
        refund.execute();
      }
      Future<List<String>> dismissal =
          thread.submit(() -> another.dismissContradiction(a, payment, REFERENCE));
      awaitLockWaiters(1, "%dismiss_payment_contradiction%", List.of(dismissal));

      session.commit();

      assertThatThrownBy(dismissal::get)
          .cause()
          .isInstanceOf(SQLException.class)
          .satisfies(
              refusal -> assertThat(((SQLException) refusal).getSQLState()).isEqualTo("NXO03"));
    } finally {
      thread.shutdownNow();
    }
    assertThat(treatmentsOf(payment)).containsExactly("REFUND");
  }

  // ------------------------------------------------------------------------------------- o cenário

  /** Um Pix pago quando a organização já tinha um PRO em vigor, comprado por outro pagamento. */
  private PaymentId duplicate() throws SQLException {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId second = buy(PaymentMethod.PIX);
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    passed(second, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, second)))
        .containsExactly(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);
    return second;
  }

  /** O provedor anuncia a cobrança do pagamento, e responde {@code answer} quando perguntado. */
  private List<ConfirmationOutcome> theProviderDenies(PaymentId payment, String answer)
      throws SQLException {
    provider.whenAsked(reference ->
        answer.equals("DECLINED")
            ? new ChargeObservation.Declined(payment)
            : new ChargeObservation.Canceled(payment));
    theProviderAnnounces(payment, new ProviderReference(referenceOf(payment)));
    isDue(payment);
    return reconcile.execute(due(a, payment));
  }

  /** Há tanto tempo que vem antes do que os outros testes deixaram na lista, que tem um limite. */
  private static void waitingSince2001(PaymentId payment) throws SQLException {
    asIfReplicated(
        "update public.payment_contradictions set detected_at = timestamptz '2001-01-01 12:00 UTC'"
            + " where payment_id = ?",
        payment.value());
  }

  // --------------------------------------------------------------------------------------- relendo

  private static long untreatedContradictions() throws SQLException {
    return Long.parseLong(
        PaymentFixture.texts("select lookup.untreated_contradictions()").getFirst());
  }

  private static List<String> contradictionsOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select answer from public.payment_contradictions where payment_id = ?"
            + " order by detected_at",
        payment.value());
  }

  private static List<String> treatmentsOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select kind from public.payment_treatments where payment_id = ?", payment.value());
  }

  private static String referenceOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
            "select provider_reference from public.payments where id = ?", payment.value())
        .getFirst();
  }

  private List<String> periods() throws SQLException {
    return PaymentFixture.texts(
        "select status from public.subscriptions where tenant_id = ? and plan_code = 'PRO'",
        a.value());
  }

  private static List<String> actsOf(PaymentOperator operator) throws SQLException {
    return PaymentFixture.texts(
        "select action || ' ' || resource_id from public.audit_events"
            + " where actor_identity_id = ? and actor_kind = 'PLATFORM_OPERATOR'"
            + " and correlation_id = 'PAG-TEST-0001' order by occurred_at, action",
        operator.identity().id());
  }

  private static void assertRefused(ThrowingCallable act, String sqlState) {
    assertThatThrownBy(act)
        .isInstanceOf(SQLException.class)
        .satisfies(
            refusal -> assertThat(((SQLException) refusal).getSQLState()).isEqualTo(sqlState));
  }
}
