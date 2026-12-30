package com.guilhermedosantoss.nexus.payments.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.result;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.simultaneously;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.usecase.CreateProjectUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.AuditTrailFault;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators.PaymentOperator;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators;
import com.guilhermedosantoss.nexus.testsupport.PlatformOperators.Operator;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * What a person does about a payment that the platform could not settle ({@code PAY-06}, {@code
 * GOV-39}), through the operator runbook, executed verbatim against PostgreSQL by an operator
 * connected with their own login.
 *
 * <p>What it proves: each act writes its record, its consequence and its audit events in one
 * transaction; money that did not fit is treated once and frees the organization that was only
 * waiting for it; a refund or a chargeback ends the plan and nothing else; the charge that a person
 * located counts only for what the provider answers about it; nobody closes a card that may have
 * been charged by mistake of the clock; and no act, and no defect in one, confirms a payment or
 * starts a plan. Who may act, isolation and concurrency are proven here too.
 */
@IntegrationTest
class PaymentTreatmentIntegrationTest extends PaymentJourney {

  private static final String REFERENCE = "PAG-TEST-0001";

  @Autowired private CreateProjectUseCase createProject;
  @Autowired private ListAuditEventsUseCase trail;

  private PaymentOperator operator;

  @BeforeEach
  void anOperatorOfPayments() throws SQLException {
    operator = PaymentOperators.register();
  }

  // ------------------------------------------------------------------------ money that did not fit

  /** A Pix given up for a card that was refused, and paid afterwards. */
  @Test
  void lateMoneyWaitsForAPersonUntilWhatWasDoneIsRecorded() throws SQLException {
    PaymentId pix = latePix();
    UUID divergence = divergenceOf(pix);
    String waiting = a + " " + pix + " " + divergence + " LATE_PAYMENT 2001-01-01";
    waitingSince2001(pix);
    long untreated = untreatedDivergences();
    assertThat(operator.waiting()).anySatisfy(row -> assertThat(row).startsWith(waiting));

    assertThat(operator.treat(a, divergence, "MONEY_RETURNED", REFERENCE).getFirst())
        .startsWith(pix + " CANCELED false ");

    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(pix.toString()));
    assertThat(untreatedDivergences()).isEqualTo(untreated - 1);
    assertThat(treatments(pix))
        .containsExactly(
            "DIVERGENCE %s MONEY_RETURNED %s %s"
                .formatted(divergence, operator.identity().id(), REFERENCE));
    assertThat(actsOf(operator)).containsExactly("payment.divergence_treated " + pix);
    assertThat(operator.history(a, pix))
        .hasSize(5)
        .anySatisfy(row -> assertThat(row).contains("STATUS CANCELED"))
        .anySatisfy(row -> assertThat(row).contains("DIVERGENCE_DETECTED LATE_PAYMENT SIM-PAID"))
        .last()
        .satisfies(row ->
            assertThat(row)
                .contains("DIVERGENCE MONEY_RETURNED")
                .endsWith(divergence + " " + operator.identity().handle() + " " + REFERENCE));
  }

  /**
   * Another amount than the price: the money never confirms the payment, and the provider, which
   * shows it as paid, never ends it. Only the treatment lets the organization buy again.
   */
  @ParameterizedTest
  @ValueSource(strings = {"PIX", "CREDIT_CARD"})
  void aPaymentOpenOnlyBecauseOfWrongMoneyEndsWithItsTreatment(PaymentMethod method)
      throws SQLException {
    PaymentId payment = buy(method);
    providerShows(payment, referenceOf(payment), 4989);
    passed(payment, Duration.ofMinutes(5));
    assertThat(reconcile.execute(due(a, payment)))
        .contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    assertThat(buy(method)).as("no new purchase while it is open").isEqualTo(payment);

    assertThat(operator.treat(a, divergenceOf(payment), "MONEY_RETURNED", REFERENCE).getFirst())
        .startsWith(payment + " CANCELED false ");

    assertThat(historyOf(payment)).last().isEqualTo("CANCELED");
    assertThat(pixCodeOf(payment)).as("nobody can pay it any more").containsOnlyNulls();
    assertThat(actsOf(operator))
        .containsExactly("payment.canceled " + payment, "payment.divergence_treated " + payment);
    isDue(payment);
    assertThat(reconcile.execute(due(a, payment)))
        .as("the provider goes on showing the money that was already treated")
        .isIn(Optional.empty(), Optional.of(ConfirmationOutcome.UNCHANGED));
    assertThat(divergencesOf(payment)).hasSize(1);
    assertThat(buy(method)).isNotEqualTo(payment);
  }

  /** While one of them waits, the money of the charge is not explained yet. */
  @Test
  void thePaymentStaysOpenUntilTheLastDivergenceOfItsChargeIsTreated() throws SQLException {
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    for (int cents : List.of(4989, 4991)) {
      providerShows(card, referenceOf(card), cents);
      passed(card, Duration.ofMinutes(5));
      assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    }
    List<String> both = divergencesOf(card);

    assertThat(treat(both.getFirst())).startsWith(card + " PROCESSING false ");
    assertThat(treat(both.getLast())).startsWith(card + " CANCELED false ");
  }

  /** The money of a second charge is another matter: nothing about it keeps this one open. */
  @Test
  void theMoneyOfASecondChargeDoesNotKeepThePaymentOpen() throws SQLException {
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    for (ProviderReference charge :
        List.of(referenceOf(card), new ProviderReference("SECOND-CHARGE"))) {
      providerShows(card, charge, 4989);
      passed(card, Duration.ofMinutes(5));
      assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    }

    assertThat(treat(divergencesOf(card).getFirst())).startsWith(card + " CANCELED false ");
  }

  /** The creation was repeated and made two charges. The one that is ours still has its result. */
  @Test
  void theMoneyOfASecondChargeLeavesTheOpenPaymentToItsOwnCharge() throws SQLException {
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    providerShows(card, new ProviderReference("SECOND-CHARGE"), 4990);
    passed(card, Duration.ofMinutes(5));
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(treat(divergencesOf(card).getFirst())).startsWith(card + " PROCESSING false ");

    provider.whenAsked(provider::simulated);
    isDue(card);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.ACTIVATED);
  }

  /** The plan in force was bought by another payment. */
  @Test
  void theMoneyOfASecondPurchaseIsTreatedWithoutTouchingThePlan() throws SQLException {
    PaymentId second = buy(PaymentMethod.PIX);
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(29)));
    passed(second, Duration.ofMinutes(5));
    assertThat(reconcile.execute(due(a, second)))
        .contains(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);

    assertThat(treat(divergencesOf(second).getFirst())).startsWith(second + " CONFIRMED false ");

    assertThat(periods()).containsExactly("ACTIVE");
  }

  // --------------------------------------------------------------------------- the money that left

  /** Projects and data stay. What ends, at once, is what only PRO allows. */
  @ParameterizedTest
  @ValueSource(strings = {"REFUND", "CHARGEBACK"})
  void moneyThatLeavesEndsThePlanAndNothingElse(String kind) throws SQLException {
    PaymentId payment = paid();
    ProjectQuotaScenario.occupy(a, owner.context().identityId(), 6);

    assertThat(operator.reverse(a, payment, kind, REFERENCE).getFirst())
        .startsWith(payment + " CONFIRMED true ");

    assertThat(periods()).containsExactly("SUSPENDED");
    assertThat(historyOf(payment)).last().isEqualTo("CONFIRMED");
    assertThat(treatments(payment))
        .containsExactly("%s %s %s".formatted(kind, operator.identity().id(), REFERENCE));
    assertThat(actsOf(operator))
        .containsExactly(
            "payment." + kind.toLowerCase() + "_recorded " + payment,
            "subscription.suspended " + periodOf(payment));
    assertThat(ProjectQuotaScenario.activeProjects(a)).isEqualTo(6);
    assertThatThrownBy(this::createProject).isInstanceOf(ProjectQuotaExceededException.class);
  }

  /** Nothing decided so far forbids it (ADR-012), and the new period is of the new payment. */
  @Test
  void anOrganizationWhoseMoneyWasReturnedCanBuyAgain() throws SQLException {
    PaymentId returned = paid();
    operator.reverse(a, returned, "REFUND", REFERENCE);

    PaymentId again = paid();

    assertThat(periods()).containsExactly("ACTIVE", "SUSPENDED");
    assertThat(paidPeriods(a)).containsExactlyInAnyOrder(returned.toString(), again.toString());
    createProject();
  }

  /** A dispute may come months later, when the organization already pays for another period. */
  @Test
  void theMoneyOfAnOlderPaymentDoesNotEndThePlanOfTheNewerOne() throws SQLException {
    PaymentId older = paid();
    operator.reverse(a, older, "REFUND", REFERENCE);
    PaymentId newer = paid();

    assertThat(operator.reverse(a, older, "CHARGEBACK", REFERENCE).getFirst())
        .startsWith(older + " CONFIRMED false ");

    assertThat(periods()).containsExactly("ACTIVE", "SUSPENDED");
    assertThat(operator.reverse(a, newer, "REFUND", REFERENCE).getFirst())
        .startsWith(newer + " CONFIRMED true ");
  }

  /** It happens when the payer disputes a charge that was already returned. */
  @Test
  void aPaymentMayHaveOneRefundAndOneChargeback() throws SQLException {
    PaymentId payment = paid();
    operator.reverse(a, payment, "REFUND", REFERENCE);

    assertThat(operator.reverse(a, payment, "CHARGEBACK", REFERENCE).getFirst())
        .as("the period was already suspended")
        .startsWith(payment + " CONFIRMED false ");
    for (String kind : List.of("REFUND", "CHARGEBACK")) {
      assertRefused(() -> operator.reverse(a, payment, kind, REFERENCE), "NXO03");
    }

    assertThat(treatments(payment)).hasSize(2);
    assertThat(actsOf(operator)).hasSize(3);
  }

  /** It ran to its end. Saying now that it was suspended would rewrite what happened. */
  @Test
  void aPeriodThatIsAlreadyOverIsNotSuspended() throws SQLException {
    PaymentId payment = paid();
    asIfReplicated(
        "update public.subscriptions set starts_at = starts_at - interval '31 days',"
            + " ends_at = ends_at - interval '31 days' where payment_id = ?",
        payment.value());

    assertThat(operator.reverse(a, payment, "CHARGEBACK", REFERENCE).getFirst())
        .startsWith(payment + " CONFIRMED false ");

    assertThat(periods()).containsExactly("ACTIVE");
    assertThat(actsOf(operator)).containsExactly("payment.chargeback_recorded " + payment);
  }

  /** Money of any other payment is a divergence, and has its own treatment. */
  @Test
  void onlyTheMoneyOfAConfirmedPaymentCanLeave() throws SQLException {
    PaymentId open = buy(PaymentMethod.PIX);

    assertRefused(() -> operator.reverse(a, open, "REFUND", REFERENCE), "NXO03");

    assertThat(treatments(open)).isEmpty();
    assertThat(actsOf(operator)).isEmpty();
  }

  // ------------------------------------------------------------------ a card whose answer was lost

  /** The operator says where to look. That the money is there, only the provider says. */
  @Test
  void aLocatedChargeConfirmsThePaymentWhenTheProviderShowsItsMoney() throws SQLException {
    PaymentId card = lostCard();
    String charge = simulatedCharge(card);

    assertThat(operator.locate(a, card, charge, REFERENCE).getFirst())
        .startsWith(card + " PROCESSING false ");
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
    assertThat(operator.payment(a, card).getFirst())
        .startsWith("CREDIT_CARD PROCESSING 4990 BRL SIMULATED null " + charge + " ");
    assertThat(checks.due(100)).as("asked about in the next round").contains(due(a, card));

    provider.follow(SimulatedScenario.APPROVED);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.ACTIVATED);

    assertThat(referenceOf(card)).isEqualTo(new ProviderReference(charge));
    assertThat(periods()).containsExactly("ACTIVE");
    assertThat(treatments(card))
        .containsExactly(
            "CHARGE_LOCATED %s %s %s".formatted(charge, operator.identity().id(), REFERENCE));
    assertThat(actsOf(operator)).containsExactly("payment.charge_located " + card);
    assertRefused(() -> operator.locate(a, card, charge, REFERENCE), "NXO03");
  }

  /** Somebody else's payment is not taken, and the right charge is still accepted afterwards. */
  @Test
  void aMistypedChargeChangesNothingAndIsReplacedByTheNextOne() throws SQLException {
    PaymentId card = lostCard();
    PaymentId ofSomebodyElse = PaymentId.generate();
    provider.follow(SimulatedScenario.APPROVED);

    operator.locate(a, card, simulatedCharge(ofSomebodyElse), REFERENCE);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.UNCHANGED);
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD PROCESSING 4990 1");
    assertThat(divergencesOf(card)).isEmpty();

    operator.locate(a, card, simulatedCharge(card), REFERENCE);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.ACTIVATED);
    assertThat(treatments(card)).hasSize(2);
  }

  /** The provider was away at that moment. What the operator found is not lost with the answer. */
  @Test
  void aLocatedChargeIsAskedAboutUntilTheProviderAnswers() throws SQLException {
    PaymentId card = lostCard();
    operator.locate(a, card, simulatedCharge(card), REFERENCE);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.NOT_KNOWN);

    assertThat(nextCheck(card).orElseThrow())
        .as("soon, although the payment is hours old")
        .isBefore(Instant.now().plus(2, ChronoUnit.MINUTES));
    provider.follow(SimulatedScenario.APPROVED);
    isDue(card);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.ACTIVATED);
  }

  /** The panel shows no charge, or a refused one. */
  @Test
  void aCardThatWasNotChargedIsClosedAndFreesTheOrganization() throws SQLException {
    PaymentId card = lostCard();

    assertThat(operator.closeUncharged(a, card, REFERENCE).getFirst())
        .startsWith(card + " CANCELED false ");

    assertThat(historyOf(card)).containsExactly("CREATED", "PROCESSING", "CANCELED");
    assertThat(treatments(card))
        .containsExactly("NOT_CHARGED %s %s".formatted(operator.identity().id(), REFERENCE));
    assertThat(actsOf(operator)).containsExactly("payment.canceled " + card);
    isDue(card);
    assertThat(reconcile.execute(due(a, card))).as("nothing else to find out").isEmpty();
    assertThat(nextCheck(card)).isEmpty();
    provider.follow(SimulatedScenario.APPROVED);
    paid();
  }

  /** The operator did not see it. The customer paid twice, and the first money is not lost. */
  @Test
  void aChargeFoundAfterTheCardWasClosedIsLateMoney() throws SQLException {
    PaymentId card = lostCard();
    operator.closeUncharged(a, card, REFERENCE);
    provider.follow(SimulatedScenario.APPROVED);
    paid();

    operator.locate(a, card, simulatedCharge(card), REFERENCE);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(divergencesOf(card)).hasSize(1);
    assertThat(treat(divergencesOf(card).getFirst())).startsWith(card + " CANCELED false ");
    assertThat(periods()).containsExactly("ACTIVE");
  }

  /**
   * The last look at an older claim was being answered when the operator corrected it. Ending the
   * watch then would leave the right charge without anybody asking about it.
   */
  @Test
  void aChargeLocatedDuringTheLastLookIsStillAskedAbout() throws SQLException {
    PaymentId card = lostCard();
    operator.closeUncharged(a, card, REFERENCE);
    operator.locate(a, card, simulatedCharge(PaymentId.generate()), REFERENCE);
    asIfReplicated(
        "update public.payment_checks set located_at = located_at - interval '24 hours'"
            + " where payment_id = ?",
        card.value());
    provider.follow(SimulatedScenario.APPROVED);
    provider.whenAsked(reference -> {
      try {
        operator.locate(a, card, simulatedCharge(card), REFERENCE);
      } catch (SQLException failure) {
        throw new IllegalStateException(failure);
      }
      return new ChargeObservation.Declined();
    });

    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.UNCHANGED);

    assertThat(checks.due(100)).contains(due(a, card));
    provider.whenAsked(provider::simulated);
    assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
  }

  /**
   * The routine stopped asking a day after the deadline, and the statement of the provider shows
   * the money later. The person who found it can have it recorded, and only the provider's answer
   * makes it money.
   */
  @Test
  void moneyThatShowsUpAfterTheLastLookIsRecordedWhenAPersonAsksForAnother() throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(33));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    passed(pix, Duration.ofHours(24));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.UNCHANGED);
    assertThat(nextCheck(pix)).as("nobody asks any more").isEmpty();
    ProviderReference charge = referenceOf(pix);
    providerShows(pix, charge, 4990);

    assertThat(operator.locate(a, pix, charge.value(), REFERENCE).getFirst())
        .startsWith(pix + " EXPIRED false ");
    assertThat(divergencesOf(pix)).as("what a person says is not money").isEmpty();
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);

    assertThat(treat(divergencesOf(pix).getFirst())).startsWith(pix + " EXPIRED false ");
    assertThat(periods()).isEmpty();
  }

  /** Each one could be a card that is being charged at this moment, or has another way to end. */
  @Test
  void onlyAnOldCardThatNobodyCanAskAboutIsClosedByAPerson() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId recent = buy(PaymentMethod.CREDIT_CARD);
    passed(recent, Duration.ofMinutes(14));
    assertRefused(() -> operator.closeUncharged(a, recent, REFERENCE), "NXO03", "recent");
    passed(recent, Duration.ofMinutes(1));
    operator.closeUncharged(a, recent, REFERENCE);
    assertRefused(() -> operator.closeUncharged(a, recent, REFERENCE), "NXO03", "is CANCELED");

    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofHours(1));
    assertRefused(() -> operator.closeUncharged(a, pix, REFERENCE), "NXO03", "a Pix");
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);

    provider.follow(SimulatedScenario.PENDING);
    PaymentId known = buy(PaymentMethod.DEBIT_CARD);
    passed(known, Duration.ofHours(1));
    assertRefused(() -> operator.closeUncharged(a, known, REFERENCE), "NXO03", "is known");
    assertRefused(() -> operator.locate(a, known, "CHARGE-2", REFERENCE), "NXO03", "another");
    providerShows(known, referenceOf(known), 4990);
    isDue(known);
    assertThat(reconcile.execute(due(a, known))).contains(ConfirmationOutcome.ACTIVATED);
    String charge = referenceOf(known).value();
    assertRefused(() -> operator.locate(a, known, charge, REFERENCE), "NXO03", "is CONFIRMED");

    assertThat(actsOf(operator)).containsExactly("payment.canceled " + recent);
  }

  /** What the alert counts is what the operator finds in the list. */
  @Test
  void aPaymentWithoutOutcomeIsInTheListUntilItHasOne() throws SQLException {
    PaymentId card = lostCard();
    passed(card, Duration.ofDays(9000));

    assertThat(operator.waiting())
        .anySatisfy(row -> assertThat(row).startsWith(a + " " + card + " null WITHOUT_OUTCOME "));
    operator.closeUncharged(a, card, REFERENCE);

    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(card.toString()));
  }

  /**
   * It may still be paid, or its answer may be on its way: fifteen minutes after the deadline, and
   * not before, it is something for a person. Created in 2001, so that it would head the list.
   */
  @Test
  void aPaymentThatStillHasTimeIsNotInTheList() throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId pix = buy(PaymentMethod.PIX);
    String waiting = a + " " + pix + " null WITHOUT_OUTCOME 2001-01-01";
    asIfReplicated(
        "update public.payments set created_at = timestamptz '2001-01-01 12:00 UTC',"
            + " expires_at = now() - interval '14 minutes' where id = ?",
        pix.value());
    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(pix.toString()));

    asIfReplicated(
        "update public.payments set expires_at = expires_at - interval '1 minute' where id = ?",
        pix.value());

    assertThat(operator.waiting()).anySatisfy(row -> assertThat(row).startsWith(waiting));
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    assertThat(operator.waiting()).noneSatisfy(row -> assertThat(row).contains(pix.toString()));
  }

  // ------------------------------------------------------------------------------------- refusals

  /**
   * Said with the code that the runbook explains, and not with a failure of the first statement.
   */
  @Test
  void everyArgumentOfAnActIsRequired() throws SQLException {
    Map<String, List<String>> acts =
        Map.of(
            "treat_payment_divergence",
            List.of("gen_random_uuid()", "gen_random_uuid()", "'MONEY_RETURNED'", "'PAG-0001'"),
            "record_payment_reversal",
            List.of("gen_random_uuid()", "gen_random_uuid()", "'REFUND'", "'PAG-0001'"),
            "locate_payment_charge",
            List.of("gen_random_uuid()", "gen_random_uuid()", "'CHARGE-1'", "'PAG-0001'"),
            "close_uncharged_payment",
            List.of("gen_random_uuid()", "gen_random_uuid()", "'PAG-0001'"));
    try (Connection session = operator.connect()) {
      for (Map.Entry<String, List<String>> act : acts.entrySet()) {
        for (int missing = 0; missing < act.getValue().size(); missing++) {
          List<String> arguments = new ArrayList<>(act.getValue());
          arguments.set(missing, "null");
          String call =
              "select * from public.%s(%s)".formatted(act.getKey(), String.join(", ", arguments));
          assertRefused(() -> execute(session, call), "NXO04", "every argument is required");
        }
      }
    }
  }

  @Test
  void anArgumentThatDoesNotFitChangesNothing() throws SQLException {
    TenantId b = plans.organizationOnFree("Outra organização");
    PaymentId late = latePix();
    UUID divergence = divergenceOf(late);
    PaymentId payment = paid();
    PaymentId nobodys = PaymentId.generate();
    List<String> before = everything();

    // The identifiers do not belong together, or belong to nobody.
    assertRefused(() -> operator.treat(b, divergence, "MONEY_RETURNED", REFERENCE), "NXO02");
    assertRefused(() -> operator.reverse(b, payment, "REFUND", REFERENCE), "NXO02");
    assertRefused(() -> operator.locate(b, late, "CHARGE-2", REFERENCE), "NXO02");
    assertRefused(() -> operator.closeUncharged(b, late, REFERENCE), "NXO02");
    assertRefused(() -> operator.reverse(a, nobodys, "REFUND", REFERENCE), "NXO02");
    assertThat(operator.payment(b, payment)).isEmpty();
    assertThat(operator.history(b, payment)).isEmpty();

    assertRefused(() -> operator.treat(a, divergence, "IGNORED", REFERENCE), "NXO04");
    assertRefused(() -> operator.reverse(a, payment, "DISCOUNT", REFERENCE), "NXO04");
    assertRefused(() -> operator.locate(a, late, "not a charge", REFERENCE), "NXO04");
    for (String unusable : List.of("", "curta", "com espaço no meio", "nome@example.test")) {
      assertRefused(() -> operator.treat(a, divergence, "MONEY_RETURNED", unusable), "23514");
      assertRefused(() -> operator.reverse(a, payment, "REFUND", unusable), "23514");
    }

    assertThat(everything()).isEqualTo(before);
    operator.treat(a, divergence, "NOTHING_TO_RETURN", REFERENCE);
    assertRefused(() -> operator.treat(a, divergence, "MONEY_RETURNED", REFERENCE), "NXO03");
  }

  /**
   * The trail cannot be written, so nothing happened: no record, no plan ended, no payment closed.
   */
  @Test
  void anActWithoutItsAuditEventsDoesNotHappen() throws SQLException {
    UUID divergence = divergenceOf(latePix());
    PaymentId payment = paid();
    assertNothingHappensWithoutTheTrail(
        () -> operator.treat(a, divergence, "MONEY_RETURNED", REFERENCE),
        () -> operator.reverse(a, payment, "REFUND", REFERENCE));
  }

  /** The same for what a person says about a card whose answer was lost. */
  @Test
  void whatIsSaidAboutALostCardIsNotKeptWithoutItsAuditEvents() throws SQLException {
    PaymentId card = lostCard();
    assertNothingHappensWithoutTheTrail(
        () -> operator.locate(a, card, simulatedCharge(card), REFERENCE),
        () -> operator.closeUncharged(a, card, REFERENCE));
  }

  private void assertNothingHappensWithoutTheTrail(ThrowingCallable... acts) throws SQLException {
    List<String> before = everything();
    AuditTrailFault.during(
        a,
        () -> {
          for (ThrowingCallable act : acts) {
            assertThatThrownBy(act).hasMessageContaining(AuditTrailFault.MESSAGE);
          }
        });
    assertThat(everything()).isEqualTo(before);
  }

  /**
   * What the organization reads in its trail after every act that an operator can record: that its
   * plan started and was interrupted, and by whom in general. Nothing about the money, which an
   * ADMIN also reading this trail may not see (GOV-25).
   */
  @Test
  void theTrailOfTheOrganizationShowsThePlanAndNothingOfTheMoney() throws SQLException {
    treat(divergencesOf(latePix()).getFirst());
    PaymentId card = lostCard();
    operator.locate(a, card, "CHARGE-1", REFERENCE);
    operator.closeUncharged(a, card, REFERENCE);
    PaymentId payment = paid();
    operator.reverse(a, payment, "REFUND", REFERENCE);
    operator.reverse(a, payment, "CHARGEBACK", REFERENCE);
    assertThat(actsOf(operator)).as("recorded").hasSize(6);

    assertThat(
            trail
                .execute(
                    new ListAuditEventsQuery(owner, AuditFilter.none(), PageRequest.first(100)))
                .items())
        .extracting(event -> event.action() + " " + event.resourceId() + " " + event.actorKind())
        .containsExactly(
            "subscription.suspended " + periodOf(payment) + " PLATFORM_OPERATOR",
            "subscription.activated " + periodOf(payment) + " SYSTEM");
  }

  /** As the other financial records: not even the administrator rewrites what was done. */
  @Test
  void aTreatmentIsNeverRewritten() throws SQLException {
    PaymentId payment = paid();
    operator.reverse(a, payment, "REFUND", REFERENCE);

    for (String sql :
        List.of(
            "update public.payment_treatments set reference = 'PAG-TEST-0002' where tenant_id = ?",
            "delete from public.payment_treatments where tenant_id = ?")) {
      assertRefused(() -> update(sql, a.value()), "42501");
    }
    assertRefused(() -> update("truncate public.payment_treatments"), "42501");

    assertThat(treatments(payment)).hasSize(1);
  }

  // ------------------------------------------------------------------------------- who may do what

  /**
   * Treating money and suspending an organization are two authorizations. One person may have both.
   */
  @Test
  void eachGroupOfOperatorsDoesOnlyItsOwnWork() throws SQLException {
    PaymentId payment = paid();
    Operator ofOrganizations = PlatformOperators.register();
    PaymentOperator notYet = new PaymentOperator(ofOrganizations);

    for (ThrowingCallable act :
        List.<ThrowingCallable>of(
            notYet::waiting,
            () -> notYet.payment(a, payment),
            () -> notYet.history(a, payment),
            () -> notYet.reverse(a, payment, "REFUND", REFERENCE),
            () -> notYet.locate(a, payment, "CHARGE-2", REFERENCE),
            () -> notYet.closeUncharged(a, payment, REFERENCE),
            () -> notYet.treat(a, UUID.randomUUID(), "MONEY_RETURNED", REFERENCE),
            () -> operator.identity().suspend(a.value(), "TERMS_VIOLATION", REFERENCE))) {
      assertRefused(act, "42501", "permission denied for function");
    }

    PaymentOperator authorized = PaymentOperators.authorize(ofOrganizations);
    authorized.reverse(a, payment, "REFUND", REFERENCE);
    ofOrganizations.suspend(a.value(), "TERMS_VIOLATION", REFERENCE);
  }

  /** Being in the group is not enough: the session is of somebody registered and active. */
  @Test
  void onlyTheLoginOfAnActiveOperatorActs() throws SQLException {
    PaymentId payment = paid();
    PaymentOperator marked = PaymentOperators.register();
    update(
        "update public.platform_operators set status = 'DISABLED' where id = ?",
        marked.identity().id());
    PaymentOperator unregistered = PaymentOperators.register();
    update("delete from public.platform_operators where id = ?", unregistered.identity().id());

    for (PaymentOperator nobody : List.of(marked, unregistered)) {
      for (ThrowingCallable act :
          List.<ThrowingCallable>of(
              nobody::waiting,
              () -> nobody.payment(a, payment),
              () -> nobody.history(a, payment),
              () -> nobody.reverse(a, payment, "REFUND", REFERENCE),
              () -> nobody.locate(a, payment, "CHARGE-2", REFERENCE),
              () -> nobody.closeUncharged(a, payment, REFERENCE),
              () -> nobody.treat(a, UUID.randomUUID(), "MONEY_RETURNED", REFERENCE))) {
        assertRefused(act, "NXO01");
      }
    }

    PaymentOperator disabled = PaymentOperators.register();
    PlatformOperators.disable(disabled.identity());
    assertThatThrownBy(disabled::waiting).hasMessageContaining("not permitted to log in");
    assertThatThrownBy(() -> PaymentOperators.authorize(disabled.identity()))
        .as("nor is the login brought back by the authorization")
        .hasMessageContaining("zero-length");
  }

  /** Neither the operator nor the application reaches what the functions reach. */
  @Test
  void nobodyReachesTheTablesOrTheHelpersDirectly() throws SQLException {
    PaymentId payment = paid();
    List<String> ofTheOwner =
        List.of(
            "select count(*) from public.payment_treatments",
            "select public.acting_payment_operator()",
            "select public.record_payment_operation(gen_random_uuid(), gen_random_uuid(),"
                + " 'payment.confirmed', 'payment', gen_random_uuid(), now(), 'PAG-TEST-0001')",
            "select * from lookup.payments_to_treat(1)");
    try (Connection session = operator.connect()) {
      for (String sql : ofTheOwner) {
        assertRefused(() -> execute(session, sql), "42501");
      }
      for (String sql :
          List.of(
              "select count(*) from public.payments",
              "select count(*) from public.payment_divergences",
              "select count(*) from public.subscriptions",
              "select count(*) from public.audit_events",
              "select lookup.untreated_divergences()",
              "set role nexus_payment_operations",
              "create temporary table payments (id uuid)")) {
        assertRefused(() -> execute(session, sql), "42501");
      }
    }
    try (Connection runtime =
        DriverManager.getConnection(
            PostgresTestDatabase.shared().jdbcUrl(),
            PostgresTestDatabase.RUNTIME_ROLE,
            PostgresTestDatabase.shared().runtimePassword())) {
      for (String sql : ofTheOwner) {
        assertRefused(() -> execute(runtime, sql), "42501");
      }
      for (String sql :
          List.of(
              "select * from public.payments_to_treat()",
              "select * from public.payment_to_treat(gen_random_uuid(), gen_random_uuid())",
              "select * from public.payment_treatment_history(gen_random_uuid(),"
                  + " gen_random_uuid())",
              "select * from public.record_payment_reversal(gen_random_uuid(), gen_random_uuid(),"
                  + " 'REFUND', 'PAG-TEST-0001')",
              "update public.payment_checks set located_charge = 'CHARGE-2', located_at = now()")) {
        assertRefused(() -> execute(runtime, sql), "42501");
      }
    }
    assertThat(treatments(payment)).isEmpty();
  }

  /**
   * The owner of the functions itself, as if one of them had a defect: with the organization bound
   * and every privilege it has, it confirms no payment, starts or extends no plan, frees no quota
   * and writes no history by hand.
   *
   * <p>The changes of status name the open payment: the organization also has the confirmed one of
   * its period, whose own refusal is another, and the order of the rows would choose between them.
   */
  @Test
  void noDefectOfTheProceduresCanConfirmAPaymentOrStartAPlan() throws SQLException {
    PaymentId open = buy(PaymentMethod.PIX);
    ProjectQuotaScenario.paidPeriod(
        a, "SUSPENDED", Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(29)));
    List<String> before = everything();

    for (String sql :
        List.of(
            "update public.payments set status = 'CONFIRMED' where status = 'AWAITING_PAYMENT'",
            "update public.payments set status = 'PROCESSING' where status = 'AWAITING_PAYMENT'",
            "update public.payments set confirmed_at = now()",
            "update public.payments set provider_reference = 'CHARGE-2'",
            "update public.subscriptions set status = 'ACTIVE'",
            "update public.subscriptions set ends_at = ends_at + interval '30 days'",
            "insert into public.subscriptions (tenant_id, id, plan_code, status, starts_at)"
                + " values (gen_random_uuid(), gen_random_uuid(), 'PRO', 'ACTIVE', now())",
            "update public.usage set updated_at = now()",
            "update public.usage set active_projects = 0",
            "insert into public.payment_status_changes (tenant_id, payment_id, version,"
                + " from_status, to_status, changed_at) select tenant_id, id, 99, 'PROCESSING',"
                + " 'CONFIRMED', now() from public.payments",
            "update public.platform_operators set status = 'ACTIVE'",
            "select count(*) from public.audit_events")) {
      try (Connection admin = PostgresTestDatabase.shared().connectAsSuperuser()) {
        admin.setAutoCommit(false);
        // The session is of a registered operator, so that the registry has a row within reach.
        execute(
            admin,
            "insert into public.platform_operators (id, handle, db_login)"
                + " values (gen_random_uuid(), 'defect-of-a-procedure', session_user)");
        execute(admin, "set local role nexus_payment_operations");
        try (PreparedStatement bind =
            admin.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
          bind.setString(1, a.toString());
          bind.execute();
        }
        assertThatThrownBy(() -> execute(admin, sql))
            .as(sql)
            .isInstanceOf(SQLException.class)
            .satisfies(refusal ->
                assertThat(((SQLException) refusal).getSQLState()).as(sql).isEqualTo("42501"));
      }
    }

    assertThat(everything()).isEqualTo(before);
    assertThat(historyOf(open)).containsExactly("CREATED", "AWAITING_PAYMENT");
  }

  // ---------------------------------------------------------------------------------- concurrency

  /** Two people opened the same alert. One record, one set of events, and the other is told. */
  @Test
  void twoOperatorsTreatTheSameMoneyOnce() throws Exception {
    UUID divergence = divergenceOf(latePix());
    List<PaymentOperator> both = List.of(operator, PaymentOperators.register());

    List<String> outcomes =
        simultaneously(
            2,
            i -> {
              try {
                both.get(i).treat(a, divergence, "MONEY_RETURNED", REFERENCE);
                return "treated";
              } catch (SQLException refused) {
                return refused.getSQLState();
              }
            });

    assertThat(outcomes).containsExactlyInAnyOrder("treated", "NXO03");
    assertThat(actsOf(both.getFirst()).size() + actsOf(both.getLast()).size()).isEqualTo(1);
  }

  /** A creation that starts while the plan is ending waits, and then has the limit of FREE. */
  @Test
  void aProjectCreatedWhileThePlanEndsHasTheLimitThatIsLeft() throws Exception {
    PaymentId payment = paid();
    ProjectQuotaScenario.occupy(a, owner.context().identityId(), 5);
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection session = operator.connect()) {
      session.setAutoCommit(false);
      reverse(session, payment);
      Future<?> creation = thread.submit(this::createProject);
      awaitLockWaiter("%public.usage%");

      session.commit();

      assertThatThrownBy(() -> result(creation))
          .hasCauseInstanceOf(ProjectQuotaExceededException.class);
    } finally {
      thread.shutdownNow();
    }
    assertThat(ProjectQuotaScenario.activeProjects(a)).isEqualTo(5);
  }

  /**
   * Each one treats one of the two divergences that keep a payment open. If both looked before the
   * other had finished, each would leave the closing to the other, and the organization could never
   * buy again.
   */
  @Test
  void twoOperatorsWhoShareThePaymentStillCloseIt() throws Exception {
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    for (int cents : List.of(4989, 4991)) {
      providerShows(card, referenceOf(card), cents);
      passed(card, Duration.ofMinutes(5));
      assertThat(reconcile.execute(due(a, card))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    }
    List<String> both = divergencesOf(card);
    PaymentOperator colleague = PaymentOperators.register();
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection session = operator.connect()) {
      session.setAutoCommit(false);
      try (PreparedStatement first =
          session.prepareStatement(
              "select * from public.treat_payment_divergence("
                  + "?, ?, 'MONEY_RETURNED', 'PAG-TEST-0001')")) {
        first.setObject(1, a.value());
        first.setObject(2, UUID.fromString(both.getFirst()));
        first.execute();
      }
      Future<List<String>> second =
          thread.submit(() ->
              colleague.treat(a, UUID.fromString(both.getLast()), "MONEY_RETURNED", REFERENCE));
      awaitLockWaiter("%treat_payment_divergence%");

      session.commit();

      assertThat(result(second).getFirst()).startsWith(card + " CANCELED false ");
    } finally {
      thread.shutdownNow();
    }
  }

  /** And one that already has the counter ends first: it was allowed when it was asked for. */
  @Test
  void thePlanEndsAfterTheCreationThatWasAlreadyThere() throws Exception {
    PaymentId payment = paid();
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection creation = PostgresTestDatabase.shared().connectAsSuperuser()) {
      creation.setAutoCommit(false);
      try (PreparedStatement counter =
          creation.prepareStatement(
              "select active_projects from public.usage where tenant_id = ? for update")) {
        counter.setObject(1, a.value());
        counter.execute();
      }
      Future<List<String>> reversal =
          thread.submit(() -> operator.reverse(a, payment, "REFUND", REFERENCE));
      awaitLockWaiter("%record_payment_reversal%");
      assertThat(periods()).containsExactly("ACTIVE");

      creation.commit();

      assertThat(result(reversal).getFirst()).startsWith(payment + " CONFIRMED true ");
    } finally {
      thread.shutdownNow();
    }
  }

  /**
   * The right money arrives at the very moment a person closes the payment: it is late, not lost.
   */
  @Test
  void moneyThatArrivesWhileThePaymentIsClosedIsLate() throws Exception {
    PaymentId card = lostCard();
    operator.locate(a, card, simulatedCharge(card), REFERENCE);
    provider.follow(SimulatedScenario.APPROVED);
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection session = operator.connect()) {
      session.setAutoCommit(false);
      try (PreparedStatement close =
          session.prepareStatement(
              "select * from public.close_uncharged_payment(?, ?, 'PAG-TEST-0001')")) {
        close.setObject(1, a.value());
        close.setObject(2, card.value());
        close.execute();
      }
      Future<?> answer = thread.submit(() -> reconcile.execute(due(a, card)));
      awaitLockWaiter("%from public.payments%for update");

      session.commit();

      assertThat(result(answer)).isEqualTo(Optional.of(ConfirmationOutcome.DIVERGENCE_RECORDED));
    } finally {
      thread.shutdownNow();
    }
    assertThat(PaymentFixture.of(a)).containsExactly("CREDIT_CARD CANCELED 4990 3");
    assertThat(periods()).isEmpty();
  }

  // --------------------------------------------------------------------------------- the scenario

  /** Bought, paid and active, with the simulated provider answering by itself. */
  private PaymentId paid() throws SQLException {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId payment = buy(PaymentMethod.CREDIT_CARD);
    passed(payment, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, payment))).contains(ConfirmationOutcome.ACTIVATED);
    return payment;
  }

  /** A Pix that was given up here for a card that was refused, and whose money came afterwards. */
  private PaymentId latePix() throws SQLException {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId pix = buy(PaymentMethod.PIX);
    provider.follow(SimulatedScenario.DECLINED);
    buy(PaymentMethod.CREDIT_CARD);
    passed(pix, Duration.ofMinutes(10));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);
    return pix;
  }

  /** A card whose creation was never answered, hours ago; the provider is still away. */
  private PaymentId lostCard() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId card = buy(PaymentMethod.CREDIT_CARD);
    passed(card, Duration.ofHours(5));
    return card;
  }

  /** How the simulated provider names a paid card charge of {@code payment}. */
  private static String simulatedCharge(PaymentId payment) {
    return "SIM-PAID-4990-0-" + payment.toString().replace("-", "");
  }

  private void providerShows(PaymentId payment, ProviderReference charge, int cents) {
    provider.whenAsked(reference ->
        new ChargeObservation.Paid(new ReceivedMoney(payment, charge, Money.brl(cents))));
  }

  private void createProject() {
    createProject.execute(new CreateProjectCommand(owner, "Projeto " + UUID.randomUUID(), null));
  }

  private String treat(String divergence) throws SQLException {
    return operator.treat(a, UUID.fromString(divergence), "MONEY_RETURNED", REFERENCE).getFirst();
  }

  private void reverse(Connection session, PaymentId payment) throws SQLException {
    try (PreparedStatement statement =
        session.prepareStatement(
            "select * from public.record_payment_reversal(?, ?, 'REFUND', 'PAG-TEST-0001')")) {
      statement.setObject(1, a.value());
      statement.setObject(2, payment.value());
      statement.execute();
    }
  }

  /** The divergences of {@code payment} for so long that no other test has an older one. */
  private static void waitingSince2001(PaymentId payment) throws SQLException {
    asIfReplicated(
        "update public.payment_divergences set detected_at = timestamptz '2001-01-01 12:00 UTC'"
            + " where payment_id = ?",
        payment.value());
  }

  // ------------------------------------------------------------------------------- reading back

  private static UUID divergenceOf(PaymentId payment) throws SQLException {
    return UUID.fromString(divergencesOf(payment).getFirst());
  }

  private static List<String> divergencesOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select id from public.payment_divergences where payment_id = ? order by detected_at",
        payment.value());
  }

  private static List<String> treatments(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', kind, divergence_id, outcome, provider_reference, operator_id,"
            + " reference) from public.payment_treatments where payment_id = ? order by treated_at",
        payment.value());
  }

  /** The events of the operator: what, about what, all with the reference of the request. */
  private static List<String> actsOf(PaymentOperator operator) throws SQLException {
    return PaymentFixture.texts(
        "select action || ' ' || resource_id from public.audit_events"
            + " where actor_identity_id = ? and actor_kind = 'PLATFORM_OPERATOR'"
            + " and correlation_id = 'PAG-TEST-0001' order by occurred_at, action",
        operator.identity().id());
  }

  private List<String> periods() throws SQLException {
    return PaymentFixture.texts(
        "select status from public.subscriptions where tenant_id = ? and plan_code = 'PRO'"
            + " order by status",
        a.value());
  }

  private static String periodOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
            "select id from public.subscriptions where payment_id = ?", payment.value())
        .getFirst();
  }

  private static ProviderReference referenceOf(PaymentId payment) throws SQLException {
    return new ProviderReference(
        PaymentFixture.texts(
                "select provider_reference from public.payments where id = ?", payment.value())
            .getFirst());
  }

  private static List<String> pixCodeOf(PaymentId payment) throws SQLException {
    return PaymentFixture.texts(
        "select pix_code from public.payments where id = ?", payment.value());
  }

  private static long untreatedDivergences() throws SQLException {
    return Long.parseLong(PaymentFixture.texts("select lookup.untreated_divergences()").getFirst());
  }

  /** Every row that an act could write in A, whole. */
  private List<String> everything() throws SQLException {
    return PaymentFixture.texts(
        "select t::text from public.payments t where tenant_id = ?"
            + " union all select t::text from public.subscriptions t where tenant_id = ?"
            + " union all select t::text from public.usage t where tenant_id = ?"
            + " union all select t::text from public.payment_checks t where tenant_id = ?"
            + " union all select t::text from public.payment_status_changes t where tenant_id = ?"
            + " union all select t::text from public.payment_treatments t where tenant_id = ?"
            + " union all select t::text from public.audit_events t where tenant_id = ?"
            + " order by 1",
        a.value(),
        a.value(),
        a.value(),
        a.value(),
        a.value(),
        a.value(),
        a.value());
  }

  private static void execute(Connection connection, String sql) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.execute();
    }
  }

  private static void assertRefused(ThrowingCallable act, String sqlState) {
    assertRefused(act, sqlState, "");
  }

  private static void assertRefused(ThrowingCallable act, String sqlState, String saying) {
    assertThatThrownBy(act)
        .as(sqlState + " " + saying)
        .isInstanceOf(SQLException.class)
        .hasMessageContaining(saying)
        .satisfies(
            refusal -> assertThat(((SQLException) refusal).getSQLState()).isEqualTo(sqlState));
  }
}
