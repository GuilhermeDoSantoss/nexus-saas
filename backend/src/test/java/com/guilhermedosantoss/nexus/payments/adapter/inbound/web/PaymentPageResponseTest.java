package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O que o histórico de pagamentos diz ao navegador ({@code PAY-10}), valor por valor. A
 * conformidade do contrato só confere a forma: um estorno contado como chargeback, ou uma
 * divergência não tratada contada como resolvida, ainda seriam um documento válido. Cada campo
 * daqui tem um valor próprio, então nenhum pode se passar por outro.
 */
class PaymentPageResponseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final Instant CREATED = Instant.parse("2026-12-01T10:00:00.000001Z");
  private static final Instant DEADLINE = Instant.parse("2026-12-01T10:30:00Z");
  private static final Instant CONFIRMED = Instant.parse("2026-12-01T10:05:00Z");
  private static final Instant DETECTED = Instant.parse("2026-12-02T10:00:00Z");
  private static final Instant TREATED = Instant.parse("2026-12-03T10:00:00Z");
  private static final Instant REFUNDED = Instant.parse("2026-12-04T10:00:00Z");
  private static final Instant DISPUTED = Instant.parse("2026-12-05T10:00:00Z");

  @Test
  void aConfirmedPixTellsItsMoneyWhatDidNotFitAndWhatWentBack() {
    PaymentHistoryEntry payment =
        new PaymentHistoryEntry(
            PaymentId.generate(),
            PaidPlan.PRO,
            PaymentMethod.PIX,
            PaymentStatus.CONFIRMED,
            Money.brl(4990),
            30,
            Optional.of(DEADLINE),
            Optional.of(CONFIRMED),
            CREATED,
            List.of(
                new DivergentMoney(
                    DivergenceReason.ANOTHER_CHARGE,
                    new Money(1200, Currency.getInstance("USD")),
                    DETECTED,
                    Optional.of(
                        new DivergentMoney.Treatment(
                            DivergentMoney.Outcome.MONEY_RETURNED, TREATED))),
                new DivergentMoney(
                    DivergenceReason.AMOUNT_MISMATCH,
                    Money.brl(4989),
                    DETECTED.plusSeconds(1),
                    Optional.empty())),
            List.of(
                new Reversal(Reversal.Kind.REFUND, REFUNDED),
                new Reversal(Reversal.Kind.CHARGEBACK, DISPUTED)));

    assertThat(PaymentHistoryEntryResponse.of(payment))
        .isEqualTo(
            new PaymentHistoryEntryResponse(
                payment.id().toString(),
                "PRO",
                "PIX",
                "CONFIRMED",
                4990,
                "BRL",
                30,
                "2026-12-01T10:00:00.000001Z",
                "2026-12-01T10:30:00Z",
                "2026-12-01T10:05:00Z",
                List.of(
                    new PaymentHistoryEntryResponse.PaymentDivergence(
                        "ANOTHER_CHARGE",
                        1200,
                        "USD",
                        "2026-12-02T10:00:00Z",
                        "MONEY_RETURNED",
                        "2026-12-03T10:00:00Z"),
                    new PaymentHistoryEntryResponse.PaymentDivergence(
                        "AMOUNT_MISMATCH", 4989, "BRL", "2026-12-02T10:00:01Z", null, null)),
                List.of(
                    new PaymentHistoryEntryResponse.PaymentReversal(
                        "REFUND", "2026-12-04T10:00:00Z"),
                    new PaymentHistoryEntryResponse.PaymentReversal(
                        "CHARGEBACK", "2026-12-05T10:00:00Z"))));
  }

  /** Um cartão não tem prazo, e um que foi recusado também não tem confirmação. */
  @Test
  void aDeclinedCardSaysNothingItDoesNotHave() {
    PaymentHistoryEntryResponse response = PaymentHistoryEntryResponse.of(declined(CREATED));

    assertThat(response.method()).isEqualTo("CREDIT_CARD");
    assertThat(response.status()).isEqualTo("DECLINED");
    assertThat(response.expiresAt()).isNull();
    assertThat(response.confirmedAt()).isNull();
    assertThat(response.divergences()).isEmpty();
    assertThat(response.reversals()).isEmpty();
  }

  /**
   * O cursor segue do último pagamento mostrado, e não daquele que provou haver uma próxima página.
   */
  @Test
  void theCursorPointsAtTheLastPaymentOfThePage() {
    PaymentHistoryEntry newest = declined(CREATED.plusSeconds(2));
    PaymentHistoryEntry last = declined(CREATED.plusSeconds(1));
    PageRequest<Object> two = new PageRequest<>(Optional.empty(), 2);

    PaymentPageResponse page =
        PaymentPageResponse.of(
            KeysetSlice.of(List.of(newest, last, declined(CREATED)), two), TENANT);

    assertThat(page.items())
        .extracting(PaymentHistoryEntryResponse::id)
        .containsExactly(newest.id().toString(), last.id().toString());
    assertThat(PaymentCursorCodec.decode(page.nextCursor(), TENANT)).isEqualTo(last.position());
    assertThat(PaymentPageResponse.of(KeysetSlice.of(List.of(last), two), TENANT).nextCursor())
        .isNull();
  }

  private static PaymentHistoryEntry declined(Instant createdAt) {
    return new PaymentHistoryEntry(
        PaymentId.generate(),
        PaidPlan.PRO,
        PaymentMethod.CREDIT_CARD,
        PaymentStatus.DECLINED,
        Money.brl(4990),
        30,
        Optional.empty(),
        Optional.empty(),
        createdAt,
        List.of(),
        List.of());
  }
}
