package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentHistoryQueries;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators;
import com.guilhermedosantoss.nexus.testsupport.PaymentOperators.PaymentOperator;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O histórico de pagamentos de uma organização ({@code PAY-10}) no PostgreSQL, com a role de
 * runtime: o que um OWNER fica sabendo de pagamentos que de fato passaram por uma compra, pela
 * reconciliação e pelas mãos de um operador; páginas completas e ordenadas; e nada de outra
 * organização.
 */
@IntegrationTest
class PaymentHistoryIntegrationTest extends PaymentJourney {

  private static final String REFERENCE = "PAG-TEST-0010";

  @Autowired private ListPaymentsUseCase list;
  @Autowired private PaymentHistoryQueries queries;

  /**
   * O resultado de um pagamento é final, então ele sozinho enganaria: este Pix foi abandonado e
   * pago depois, e este cartão foi aprovado e o dinheiro dele voltou, duas vezes.
   */
  @Test
  void theHistoryTellsWhatHappenedToTheMoneyOfEachPayment() throws SQLException {
    PaymentOperator operator = PaymentOperators.register();
    PaymentId pix = latePix();
    PaymentId card = paid();
    operator.reverse(a, card, "REFUND", REFERENCE);
    operator.reverse(a, card, "CHARGEBACK", REFERENCE);

    List<PaymentHistoryEntry> history = all(owner);

    assertThat(history)
        .extracting(payment -> payment.method() + " " + payment.status())
        .containsExactlyInAnyOrder("PIX CANCELED", "CREDIT_CARD DECLINED", "CREDIT_CARD CONFIRMED");
    PaymentHistoryEntry paidLate = entry(history, pix);
    assertThat(paidLate.price()).isEqualTo(Money.brl(4990));
    assertThat(paidLate.periodDays()).isEqualTo(30);
    assertThat(paidLate.createdAt()).isEqualTo(createdAt(pix));
    assertThat(paidLate.expiresAt()).contains(deadline(pix));
    assertThat(paidLate.confirmedAt()).isEmpty();
    assertThat(paidLate.reversals()).isEmpty();
    assertThat(paidLate.divergences())
        .containsExactly(
            new DivergentMoney(
                DivergenceReason.LATE_PAYMENT, Money.brl(4990), detectedAt(pix), Optional.empty()));
    PaymentHistoryEntry returned = entry(history, card);
    assertThat(returned.expiresAt()).isEmpty();
    assertThat(returned.confirmedAt()).isPresent();
    assertThat(returned.divergences()).isEmpty();
    assertThat(returned.reversals())
        .containsExactly(
            new Reversal(Reversal.Kind.REFUND, treatedAt(card, "REFUND")),
            new Reversal(Reversal.Kind.CHARGEBACK, treatedAt(card, "CHARGEBACK")));

    operator.treat(a, divergenceOf(pix), "MONEY_RETURNED", REFERENCE);

    assertThat(entry(all(owner), pix).divergences())
        .extracting(DivergentMoney::treatment)
        .containsExactly(
            Optional.of(
                new DivergentMoney.Treatment(
                    DivergentMoney.Outcome.MONEY_RETURNED, treatedAt(pix, "DIVERGENCE"))));
  }

  /**
   * Um pagamento aberto também está no histórico, com o dinheiro que não coube nele e na moeda
   * dele.
   */
  @Test
  void moneyOfAnotherAmountAppearsInAPaymentThatIsStillOpen() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    Money dollars = new Money(4989, Currency.getInstance("USD"));
    provider.whenAsked(
        reference -> new ChargeObservation.Paid(new ReceivedMoney(pix, reference, dollars)));
    passed(pix, Duration.ofMinutes(5));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.DIVERGENCE_RECORDED);

    PaymentHistoryEntry open = entry(all(owner), pix);

    assertThat(open.status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);
    assertThat(open.divergences())
        .extracting(money -> money.reason() + " " + money.received())
        .containsExactly("AMOUNT_MISMATCH " + dollars);
    PaymentOperators.register().treat(a, divergenceOf(pix), "NOTHING_TO_RETURN", REFERENCE);
    assertThat(entry(all(owner), pix).divergences())
        .extracting(money -> money.treatment().orElseThrow().outcome())
        .containsExactly(DivergentMoney.Outcome.NOTHING_TO_RETURN);
  }

  /**
   * Um pagamento que foi devolvido e para o qual chegou dinheiro duas vezes: cada divergência diz o
   * que foi feito sobre ela, não sobre a outra nem sobre o pagamento, e a mais antiga vem primeiro.
   */
  @Test
  void eachDivergenceCarriesItsOwnTreatment() throws SQLException {
    PaymentOperator operator = PaymentOperators.register();
    PaymentId card = paid();
    PaymentFixture.diverged(a, card.value());
    UUID second = PaymentFixture.diverged(a, card.value());
    operator.reverse(a, card, "REFUND", REFERENCE);
    operator.treat(a, second, "MONEY_RETURNED", REFERENCE);

    PaymentHistoryEntry payment = entry(all(owner), card);

    assertThat(payment.divergences())
        .extracting(money -> money.treatment().map(DivergentMoney.Treatment::outcome))
        .containsExactly(Optional.empty(), Optional.of(DivergentMoney.Outcome.MONEY_RETURNED));
    assertThat(payment.divergences())
        .extracting(DivergentMoney::detectedAt)
        .isSorted()
        .doesNotHaveDuplicates();
    assertThat(payment.reversals())
        .extracting(Reversal::kind)
        .containsExactly(Reversal.Kind.REFUND);
  }

  /**
   * Pago com um PRO já em vigor: confirmado, sem segundo período, e o dinheiro voltou. Isso é
   * contado como o que foi feito sobre a divergência e nunca como devolução do pagamento, que
   * interromperia um período comprado por outro.
   */
  @Test
  void aDuplicateIsConfirmedWithItsReturnInTheDivergence() throws SQLException {
    provider.follow(SimulatedScenario.APPROVED);
    PaymentId second = buy(PaymentMethod.PIX);
    Instant now = Instant.now();
    ProjectQuotaScenario.paidPeriod(
        a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    passed(second, Duration.ofMinutes(1));
    assertThat(reconcile.execute(due(a, second)))
        .contains(ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD);
    PaymentOperators.register().treat(a, divergenceOf(second), "MONEY_RETURNED", REFERENCE);

    PaymentHistoryEntry duplicate = entry(all(owner), second);

    assertThat(duplicate.status()).isEqualTo(PaymentStatus.CONFIRMED);
    assertThat(duplicate.confirmedAt()).isPresent();
    assertThat(duplicate.divergences())
        .extracting(money -> money.reason() + " " + money.treatment().orElseThrow().outcome())
        .containsExactly("DUPLICATE_PAYMENT MONEY_RETURNED");
    assertThat(duplicate.reversals()).isEmpty();
  }

  /**
   * Um operador disse qual era a cobrança e, depois, que nada foi cobrado: nenhum dinheiro voltou.
   */
  @Test
  void whatAnOperatorFindsOutIsNotMoneyThatWentBack() throws SQLException {
    PaymentOperator operator = PaymentOperators.register();
    PaymentId card = lostCard();
    operator.locate(a, card, "CHARGE-1", REFERENCE);
    operator.closeUncharged(a, card, REFERENCE);

    PaymentHistoryEntry closed = entry(all(owner), card);

    assertThat(closed.status()).isEqualTo(PaymentStatus.CANCELED);
    assertThat(closed.divergences()).isEmpty();
    assertThat(closed.reversals()).isEmpty();
  }

  /**
   * Sete pagamentos do mesmo instante, em páginas de três: o mais novo primeiro, empates pelo
   * identificador, nenhum faltando e nenhum repetido, embora mais um seja comprado entre duas
   * páginas. O que divergiu acompanha o seu pagamento, esteja ele na página em que estiver.
   */
  @Test
  void pagesAreCompleteAndDeterministicWhenPaymentsShareAnInstant() throws SQLException {
    PaymentId diverged = latePix();
    for (int count = 0; count < 5; count++) {
      PaymentFixture.declined(a, owner.context().identityId());
    }
    asIfReplicated(
        "update public.payments set created_at = timestamptz '2026-12-01 12:00:00.123456 UTC'"
            + " where tenant_id = ?",
        a.value());
    List<String> stored = stored(a);
    assertThat(stored).hasSize(7);

    KeysetSlice<PaymentHistoryEntry> page = page(owner, Optional.empty(), 3);
    List<PaymentHistoryEntry> walked = new ArrayList<>(page.items());
    provider.follow(SimulatedScenario.DECLINED);
    PaymentId newer = buy(PaymentMethod.CREDIT_CARD);
    for (int pages = 1; page.hasNext(); pages++) {
      assertThat(pages).as("pages of three read so far, for seven payments").isLessThan(3);
      page = page(owner, page.continueAfter(PaymentHistoryEntry::position), 3);
      walked.addAll(page.items());
    }

    assertThat(walked).extracting(payment -> payment.id().toString()).isEqualTo(stored);
    assertThat(walked)
        .filteredOn(payment -> !payment.divergences().isEmpty())
        .extracting(PaymentHistoryEntry::id)
        .containsExactly(diverged);
    assertThat(all(owner)).first().extracting(PaymentHistoryEntry::id).isEqualTo(newer);
  }

  /**
   * B tem pagamentos e dinheiro que não coube em um deles; o OWNER de A não fica sabendo de nenhum.
   */
  @Test
  void anOrganizationSeesOnlyItsOwnHistory() throws SQLException {
    PaymentId ofB = latePix();
    TenantAccess ownerOfB = owner;
    a = plans.organizationOnFree("Outra organização");
    owner = owner(a);

    assertThat(all(owner)).isEmpty();
    PaymentId own = buy(PaymentMethod.CREDIT_CARD);
    assertThat(all(owner)).extracting(PaymentHistoryEntry::id).containsExactly(own);

    // Mais antigo do que o pagamento mais novo de B, como o Pix de B também é: depois dessa
    // posição, só a organização os separa.
    passed(own, Duration.ofHours(1));
    PaymentHistoryEntry newestOfB = all(ownerOfB).getFirst();
    assertThat(newestOfB.id()).isNotEqualTo(ofB);
    assertThat(page(owner, Optional.of(newestOfB.position()), 10).items())
        .as("a position of B only positions the list of A")
        .extracting(PaymentHistoryEntry::id)
        .containsExactly(own);
  }

  /**
   * Sem o contexto de uma organização, a Row-Level Security esconderia todos os pagamentos, e uma
   * página vazia pareceria a de uma organização que nunca comprou nada: em vez disso, é recusado.
   */
  @Test
  void theHistoryIsReadOnlyInsideTheTransactionOfItsOrganization() {
    PageRequest<PaymentCursor> first = new PageRequest<>(Optional.empty(), 10);
    TenantId another = plans.organizationOnFree("Outra organização");

    assertThatThrownBy(() -> queries.page(a, first))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.read(owner.context(), () -> queries.page(another, first)))
        .isInstanceOf(TenantTransactionViolationException.class);
  }

  /** Olhar a lista não diz nada sobre esperar: o provedor não é consultado mais cedo por isso. */
  @Test
  void listingDoesNotBringTheNextCheckForward() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    Optional<Instant> next = nextCheck(pix);
    assertThat(next).isPresent();

    assertThat(entry(all(owner), pix).status()).isEqualTo(PaymentStatus.AWAITING_PAYMENT);

    assertThat(nextCheck(pix)).isEqualTo(next);
  }

  private KeysetSlice<PaymentHistoryEntry> page(
      TenantAccess reader, Optional<PaymentCursor> after, int size) {
    return list.execute(new ListPaymentsQuery(reader, new PageRequest<>(after, size)));
  }

  private List<PaymentHistoryEntry> all(TenantAccess reader) {
    KeysetSlice<PaymentHistoryEntry> page = page(reader, Optional.empty(), 100);
    assertThat(page.hasNext()).isFalse();
    return page.items();
  }

  private static PaymentHistoryEntry entry(List<PaymentHistoryEntry> history, PaymentId payment) {
    return history.stream().filter(entry -> entry.id().equals(payment)).findFirst().orElseThrow();
  }

  private static List<String> stored(TenantId tenant) throws SQLException {
    return PaymentFixture.texts(
        "select id from public.payments where tenant_id = ? order by created_at desc, id desc",
        tenant.value());
  }

  private static Instant detectedAt(PaymentId payment) throws SQLException {
    return instant(
            "select detected_at from public.payment_divergences where payment_id = ?", payment)
        .orElseThrow();
  }

  private static Instant treatedAt(PaymentId payment, String kind) throws SQLException {
    return instant(
            "select treated_at from public.payment_treatments where kind = '%s' and payment_id = ?"
                .formatted(kind),
            payment)
        .orElseThrow();
  }
}
