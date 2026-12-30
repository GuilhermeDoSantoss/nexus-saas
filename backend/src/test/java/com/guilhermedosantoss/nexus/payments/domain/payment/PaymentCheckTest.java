package com.guilhermedosantoss.nexus.payments.domain.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Quando o provedor é consultado de novo (PAY-06): a espera que cresce com o pagamento, os dois
 * momentos que ela não ultrapassa e os pagamentos sobre os quais não se pergunta mais.
 */
class PaymentCheckTest {

  private static final Instant CREATED_AT = Instant.parse("2026-12-29T12:00:00Z");
  private static final Instant DEADLINE = Instant.parse("2026-12-29T12:30:00Z");
  private static final ProviderReference REFERENCE = new ProviderReference("ORDER-1");

  /** A vida inteira de um Pix que ninguém paga, da primeira verificação ao último olhar. */
  @Test
  void aPixThatNobodyPaysIsAskedAboutAFewTimesAndThenForgotten() {
    List<String> asked = new ArrayList<>();
    PaymentStatus status = PaymentStatus.AWAITING_PAYMENT;
    Instant now = CREATED_AT.plusSeconds(60);
    PaymentCheck check;
    do {
      asked.add(now.toString());
      check = checkOf(PaymentMethod.PIX, status, now).orElseThrow();
      if (!now.isBefore(DEADLINE.plusSeconds(120))) {
        status = PaymentStatus.EXPIRED;
      }
      now = check.next();
    } while (!check.last());

    assertThat(asked)
        .startsWith(
            "2026-12-29T12:01:00Z",
            "2026-12-29T12:02:00Z",
            "2026-12-29T12:04:00Z",
            "2026-12-29T12:08:00Z",
            "2026-12-29T12:16:00Z",
            // Dois minutos depois do prazo: ele expira, e a organização pode comprar de novo.
            "2026-12-29T12:32:00Z",
            // Daqui em diante só se pode encontrar dinheiro atrasado, e uma vez por hora basta.
            "2026-12-29T13:04:00Z",
            "2026-12-29T14:04:00Z",
            "2026-12-29T15:04:00Z")
        .endsWith("2026-12-30T11:04:00Z", "2026-12-30T12:04:00Z", "2026-12-30T12:30:00Z")
        .hasSize(31);
  }

  /**
   * Sem resultado, alguém está impedido de comprar, então se pergunta por quanto tempo for preciso.
   */
  @ParameterizedTest
  @CsvSource({
    "PT0S,   PT1M",
    "PT59S,  PT1M",
    "PT1M,   PT1M",
    "PT61S,  PT61S",
    "PT59M,  PT59M",
    "PT1H,   PT1H",
    "PT61M,  PT1H",
    "PT720H, PT1H"
  })
  void aCardWithoutOutcomeIsAskedAboutForEverAtMostOnceAnHour(Duration age, Duration wait) {
    for (PaymentStatus open : List.of(PaymentStatus.CREATED, PaymentStatus.PROCESSING)) {
      Instant now = CREATED_AT.plus(age);

      assertThat(checkOf(PaymentMethod.CREDIT_CARD, open, now))
          .contains(new PaymentCheck(now.plus(wait), false));
    }
  }

  /** O banco pode informar uma hora anterior à que escreveu, se o relógio dele for corrigido. */
  @Test
  void aClockThatWentBackStillWaitsAMinute() {
    Instant now = CREATED_AT.minusSeconds(3600);

    assertThat(checkOf(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING, now))
        .contains(new PaymentCheck(now.plusSeconds(60), false));
  }

  /**
   * A organização espera este momento para comprar de novo, então a duplicação não o ultrapassa.
   */
  @Test
  void anOpenPixIsAskedAboutAsSoonAsItCanBeGivenAsUnpaid() {
    Instant unpaidFrom = DEADLINE.plus(Payment.UNPAID_MARGIN);

    assertThat(next(PaymentStatus.AWAITING_PAYMENT, CREATED_AT.plusSeconds(20 * 60)))
        .isEqualTo(unpaidFrom);
    assertThat(next(PaymentStatus.AWAITING_PAYMENT, unpaidFrom.minusSeconds(1)))
        .isEqualTo(unpaidFrom);
    assertThat(next(PaymentStatus.AWAITING_PAYMENT, unpaidFrom))
        .as("already there and the provider did not answer: the wait goes on growing")
        .isEqualTo(unpaidFrom.plus(Duration.ofMinutes(32)));
  }

  /** Um Pix encerrado ainda pode ser pago até o prazo dele, e o provedor pode mostrá-lo depois. */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"DECLINED", "EXPIRED", "CANCELED"})
  void aPixThatEndedWithoutMoneyIsWatchedForADayAfterItsDeadline(PaymentStatus over) {
    Instant lastLook = DEADLINE.plus(Duration.ofHours(24));

    assertThat(checkOf(PaymentMethod.PIX, over, CREATED_AT.plusSeconds(300)))
        .contains(new PaymentCheck(CREATED_AT.plusSeconds(600), false));
    assertThat(checkOf(PaymentMethod.PIX, over, lastLook.minusSeconds(1)))
        .contains(new PaymentCheck(lastLook, false));
    assertThat(checkOf(PaymentMethod.PIX, over, lastLook))
        .as("an answer now is enough; without one it is asked about again, later")
        .contains(new PaymentCheck(lastLook.plus(Duration.between(CREATED_AT, lastLook)), true));
  }

  @Test
  void whatCannotChangeAnyMoreIsNotAskedAbout() {
    Instant now = CREATED_AT.plusSeconds(300);
    for (PaymentMethod method : PaymentMethod.values()) {
      assertThat(checkOf(method, PaymentStatus.CONFIRMED, now)).as("paid by " + method).isEmpty();
    }
    for (PaymentStatus over : List.of(PaymentStatus.DECLINED, PaymentStatus.CANCELED)) {
      assertThat(checkOf(PaymentMethod.CREDIT_CARD, over, now)).as("a card " + over).isEmpty();
      assertThat(
              PaymentCheck.after(
                  payment(PaymentMethod.PIX, over, Optional.empty()),
                  since(Optional.empty(), Optional.empty()),
                  now))
          .as("a Pix that nobody can be asked about")
          .isEmpty();
    }
  }

  /**
   * O pagamento terminou sem dinheiro, e uma pessoa localizou a cobrança depois (GOV-39). Seja qual
   * for o método: o que se vigia é a cobrança, e não o prazo de quem paga.
   */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aFinishedPaymentIsWatchedForADayFromTheMomentItsChargeWasLocated(PaymentMethod method) {
    Instant located = CREATED_AT.plus(Duration.ofDays(9));
    Instant lastLook = located.plus(Duration.ofHours(24));

    for (PaymentStatus over : statusesOf(method)) {
      if (!over.isTerminal() || over == PaymentStatus.CONFIRMED) {
        continue;
      }
      assertThat(located(method, over, located, located))
          .as("asked about again soon: the wait is the one of the question, not of the payment")
          .contains(new PaymentCheck(located.plusSeconds(60), false));
      assertThat(located(method, over, located, located.plus(Duration.ofHours(5))))
          .contains(new PaymentCheck(located.plus(Duration.ofHours(6)), false));
      assertThat(located(method, over, located, lastLook.minusSeconds(1)))
          .contains(new PaymentCheck(lastLook, false));
      assertThat(located(method, over, located, lastLook))
          .contains(new PaymentCheck(lastLook.plus(Duration.ofHours(24)), true));
    }
  }

  /** Depois de horas sem resposta, perguntava-se uma vez por hora; agora há algo novo. */
  @Test
  void anOpenPaymentIsAskedAboutSoonAgainWhenItsChargeIsLocated() {
    Instant located = CREATED_AT.plus(Duration.ofDays(9));

    assertThat(located(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING, located, located))
        .contains(new PaymentCheck(located.plusSeconds(60), false));
    assertThat(
            located(
                PaymentMethod.CREDIT_CARD,
                PaymentStatus.CREATED,
                located,
                located.plus(Duration.ofDays(2))))
        .as("nobody can buy meanwhile, so it is asked about for as long as it takes")
        .contains(new PaymentCheck(located.plus(Duration.ofHours(49)), false));
  }

  /**
   * O dinheiro foi visto no provedor depois do nosso último olhar, ou para um cartão que foi
   * recusado.
   */
  @Test
  void aPersonCanHaveAKnownChargeLookedAtAgain() {
    Instant asked = CREATED_AT.plus(Duration.ofDays(9));

    for (PaymentMethod method : PaymentMethod.values()) {
      for (PaymentStatus over : statusesOf(method)) {
        if (!over.isTerminal()) {
          continue;
        }
        Payment finished = payment(method, over, Optional.of(REFERENCE));

        assertThat(PaymentCheck.after(finished, sinceLocated(asked), asked))
            .as(method + " " + over)
            .isEqualTo(
                over == PaymentStatus.CONFIRMED
                    ? Optional.empty()
                    : Optional.of(new PaymentCheck(asked.plusSeconds(60), false)));
      }
    }
  }

  /** O provedor cancelou o Pix antes do prazo; um dinheiro a caminho ainda pode aparecer. */
  @Test
  void lookingAgainBeforeTheDeadlineDoesNotShortenTheWatch() {
    Payment canceled = payment(PaymentMethod.PIX, PaymentStatus.CANCELED, Optional.of(REFERENCE));
    Instant asked = CREATED_AT.plusSeconds(300);
    Instant lastLook = DEADLINE.plus(Duration.ofHours(24));

    assertThat(PaymentCheck.after(canceled, sinceLocated(asked), lastLook.minusSeconds(1)))
        .contains(new PaymentCheck(lastLook, false));
  }

  /**
   * O provedor disse que algo aconteceu com a cobrança (PAY-05). Pergunta-se por ela seja qual for
   * o pagamento, inclusive confirmado, e uma resposta basta.
   */
  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void aFinishedPaymentIsAskedAboutUntilTheProviderAnswersWhatItAnnounced(PaymentMethod method) {
    Instant announced = CREATED_AT.plus(Duration.ofDays(9));

    for (PaymentStatus over : statusesOf(method)) {
      if (!over.isTerminal()) {
        continue;
      }
      for (Optional<ProviderReference> known : List.of(Optional.of(REFERENCE), noReference())) {
        if (over == PaymentStatus.CONFIRMED && known.isEmpty()) {
          continue; // Dinheiro é sempre de uma cobrança: um pagamento assim não existe.
        }
        Payment finished = payment(method, over, known);
        PaymentCheck.Since since = since(Optional.empty(), Optional.of(announced));

        assertThat(PaymentCheck.after(finished, since, announced))
            .as(method + " " + over + " " + known)
            .contains(new PaymentCheck(announced.plusSeconds(60), true));
        assertThat(PaymentCheck.after(finished, since, announced.plus(Duration.ofHours(5))))
            .as("without an answer each wait is as long as the time already spent")
            .contains(new PaymentCheck(announced.plus(Duration.ofHours(10)), true));
      }
    }
  }

  /** A vigia por dinheiro atrasado é sobre o pagamento, e um anúncio não a substitui. */
  @Test
  void anAnnouncementDoesNotEndTheWatchOfAPixThatIsOver() {
    Payment expired = payment(PaymentMethod.PIX, PaymentStatus.EXPIRED, Optional.of(REFERENCE));
    Instant announced = DEADLINE.plus(Duration.ofHours(3));
    Instant lastLook = DEADLINE.plus(Duration.ofHours(24));
    PaymentCheck.Since since = since(Optional.empty(), Optional.of(announced));

    assertThat(PaymentCheck.after(expired, since, announced))
        .contains(new PaymentCheck(announced.plusSeconds(60), false));
    assertThat(PaymentCheck.after(expired, since, lastLook.minusSeconds(1)))
        .contains(new PaymentCheck(lastLook, false));
  }

  /**
   * Depois de horas, perguntava-se uma vez por hora; o que acabou de ser anunciado é respondido
   * logo.
   */
  @Test
  void anOpenPaymentIsAskedAboutSoonAgainWhenItsChargeIsAnnounced() {
    Payment open = payment(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING, noReference());
    Instant announced = CREATED_AT.plus(Duration.ofDays(9));

    assertThat(PaymentCheck.after(open, since(Optional.empty(), Optional.of(announced)), announced))
        .contains(new PaymentCheck(announced.plusSeconds(60), false));
  }

  /** Dos dois, o que foi dito por último é o que pode ser respondido logo. */
  @Test
  void theNewestReasonToAskIsTheOneThatCounts() {
    Payment open = payment(PaymentMethod.CREDIT_CARD, PaymentStatus.PROCESSING, noReference());
    Instant first = CREATED_AT.plus(Duration.ofHours(9));
    Instant last = first.plusSeconds(600);
    Instant now = last.plusSeconds(120);
    PaymentCheck soon = new PaymentCheck(now.plusSeconds(120), false);

    assertThat(PaymentCheck.after(open, since(Optional.of(first), Optional.of(last)), now))
        .contains(soon);
    assertThat(PaymentCheck.after(open, since(Optional.of(last), Optional.of(first)), now))
        .contains(soon);
  }

  private static Optional<ProviderReference> noReference() {
    return Optional.empty();
  }

  /** Um cartão nunca espera por quem paga, e nunca expira. */
  private static List<PaymentStatus> statusesOf(PaymentMethod method) {
    return Arrays.stream(PaymentStatus.values())
        .filter(status ->
            method.waitsForPayer()
                || status != PaymentStatus.AWAITING_PAYMENT && status != PaymentStatus.EXPIRED)
        .toList();
  }

  private static Optional<PaymentCheck> located(
      PaymentMethod method, PaymentStatus status, Instant located, Instant now) {
    return PaymentCheck.after(
        payment(method, status, Optional.empty()), sinceLocated(located), now);
  }

  private static Instant next(PaymentStatus status, Instant now) {
    return checkOf(PaymentMethod.PIX, status, now).orElseThrow().next();
  }

  private static Optional<PaymentCheck> checkOf(
      PaymentMethod method, PaymentStatus status, Instant now) {
    return PaymentCheck.after(
        payment(method, status, Optional.of(REFERENCE)),
        since(Optional.empty(), Optional.empty()),
        now);
  }

  private static PaymentCheck.Since sinceLocated(Instant located) {
    return since(Optional.of(located), Optional.empty());
  }

  private static PaymentCheck.Since since(Optional<Instant> located, Optional<Instant> announced) {
    return new PaymentCheck.Since(CREATED_AT, located, announced);
  }

  private static Payment payment(
      PaymentMethod method, PaymentStatus status, Optional<ProviderReference> reference) {
    return Payment.stored(
        new TenantId(UUID.randomUUID()),
        PaymentId.generate(),
        new IdentityId(UUID.randomUUID()),
        new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
        method,
        status,
        method.waitsForPayer() ? Optional.of(DEADLINE) : Optional.empty(),
        reference,
        status == PaymentStatus.CONFIRMED ? Optional.of(CREATED_AT) : Optional.empty());
  }
}
