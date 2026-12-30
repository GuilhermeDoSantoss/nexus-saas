package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Quando o provedor é consultado de novo sobre um pagamento, decidido no momento em que está sendo
 * consultado ({@code PAY-06}). Nada vem depois de um pagamento sobre o qual nada mais se pode
 * descobrir.
 *
 * <p><b>A espera cresce com a idade da pergunta.</b> A próxima vem depois de tanto tempo quanto há
 * o que perguntar: com um minuto, dois, quatro, oito. Para quase todo pagamento isso é desde que
 * ele foi criado. Para aquele cuja cobrança uma pessoa localizou depois, ou o provedor anunciou, é
 * desde então ({@link Since}). A maioria dos resultados chega nos primeiros minutos, e o que
 * esperou horas não será decidido no próximo segundo.
 *
 * <p><b>Ela para de crescer em uma hora.</b> Enquanto não há desfecho o número de tentativas não
 * tem limite, porque desistir deixaria a organização sem poder comprar e ninguém mais perguntando;
 * o alerta chama uma pessoa muito antes disso. O alerta das consultas que falham também conta com
 * este limite: ele olha algumas horas para trás, e duas falhas de um mesmo pagamento precisam caber
 * ali.
 *
 * <p><b>Dois momentos não são deixados ao acaso</b>, e encurtam a espera que passaria por cima
 * deles:
 *
 * <ul>
 *   <li>quando um Pix aberto pode ser dado como não pago ({@link Payment#unpaidFrom}), que é quando
 *       a organização fica livre para comprar de novo;
 *   <li>a última olhada em um Pix que terminou sem dinheiro. O código dele pode ter sido pago
 *       depois de encerrado aqui, e perguntar é o único jeito de achar esse dinheiro ({@link
 *       DivergenceReason#LATE_PAYMENT}). Um cartão não tem código assim: recusado ou cancelado,
 *       ninguém mais pode pagá-lo.
 * </ul>
 *
 * <p><b>Um pagamento encerrado cuja cobrança uma pessoa localizou</b> é observado do mesmo jeito,
 * contado daquele momento: a resposta que teria dito qual era a cobrança se perdeu, ou o dinheiro
 * foi visto no provedor depois da nossa última olhada ({@code GOV-39}).
 *
 * <p><b>Uma cobrança que o provedor anunciou</b> ({@code PAY-05}) é consultada até haver uma
 * resposta, qualquer que seja o estado do pagamento, inclusive confirmado: o provedor não teria
 * falado à toa. Uma resposta basta. Aquilo de que o pagamento precisa além disso não muda com o
 * anúncio, ou cada cartão recusado seria observado por um dia. Até a resposta chegar, ele também
 * pode impedir que um Pix seja dado como não pago ({@link #mayBringMoney}).
 *
 * <p><b>Quando a última olhada não tem resposta</b>, pergunta-se de novo pelo pagamento até haver
 * uma, e cada espera é então tão longa quanto o tempo já gasto: um dia, dois, quatro. Nada se perde
 * com um provedor que estava fora, e uma cobrança que ele não conhece, digitada errada, custa quase
 * nada.
 *
 * @param next quando perguntar de novo. Vale mesmo que esta pergunta nunca seja respondida, porque
 *     é gravado antes de perguntar
 * @param last se uma resposta obtida agora não deixa mais nada a descobrir, e {@code next} só serve
 *     para quando não há nenhuma
 */
public record PaymentCheck(Instant next, boolean last) {

  /** A espera mais curta, também para um pagamento que acabou de ser criado. */
  static final Duration SHORTEST_WAIT = Duration.ofMinutes(1);

  /** A espera mais longa até a última olhada. */
  static final Duration LONGEST_WAIT = Duration.ofHours(1);

  /**
   * Por quanto tempo depois do prazo um Pix que terminou sem dinheiro ainda é observado. Um código
   * deixa de poder ser pago no prazo, então este é o tempo para o provedor mostrar um dinheiro que
   * já estava a caminho, e não para alguém pagar. Uma cobrança localizada por uma pessoa tem o
   * mesmo tempo a partir do momento em que foi localizada, para um provedor que esteja fora de
   * alcance bem nessa hora.
   */
  static final Duration LATE_MONEY_WATCH = Duration.ofHours(24);

  /**
   * Desde quando há o que perguntar sobre um pagamento, no relógio do banco.
   *
   * @param createdAt quando o pagamento foi criado
   * @param locatedAt quando uma pessoa disse pela última vez que a cobrança do pagamento deve ser
   *     olhada
   * @param announcedAt quando o provedor anunciou pela última vez algo sobre uma cobrança do
   *     pagamento sem ter respondido por ela desde então
   */
  public record Since(
      Instant createdAt, Optional<Instant> locatedAt, Optional<Instant> announcedAt) {

    public Since {
      Objects.requireNonNull(createdAt, "createdAt");
      Objects.requireNonNull(locatedAt, "locatedAt");
      Objects.requireNonNull(announcedAt, "announcedAt");
    }

    /** O motivo mais novo: o que se soube por último é o que pode ser decidido em breve. */
    private Instant latest() {
      return latestOf(Stream.of(Optional.of(createdAt), locatedAt, announcedAt)).orElseThrow();
    }
  }

  public PaymentCheck {
    Objects.requireNonNull(next, "next");
  }

  /**
   * O que vem depois da pergunta que está sendo feita em {@code now}.
   *
   * @param payment o pagamento como está agora
   * @param since os motivos para perguntar, no mesmo relógio de {@code now}
   * @return vazio quando não há nada a descobrir, e o provedor nem é consultado agora
   */
  public static Optional<PaymentCheck> after(Payment payment, Since since, Instant now) {
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(since, "since");
    Objects.requireNonNull(now, "now");
    Duration age = longer(Duration.between(since.latest(), now), SHORTEST_WAIT);
    Instant next = now.plus(shorter(age, LONGEST_WAIT));
    if (!payment.status().isTerminal()) {
      return Optional.of(new PaymentCheck(notPassing(payment.unpaidFrom(), now, next), false));
    }
    PaymentCheck untilAnswered = new PaymentCheck(now.plus(age), true);
    return watchedFrom(payment, since.locatedAt())
        .map(start -> start.plus(LATE_MONEY_WATCH))
        .map(lastLook ->
            now.isBefore(lastLook)
                ? new PaymentCheck(notPassing(Optional.of(lastLook), now, next), false)
                : untilAnswered)
        .or(() -> since.announcedAt().map(announced -> untilAnswered));
  }

  /**
   * Se o dinheiro de um Pix que não conhece a própria cobrança ainda pode estar em uma que o
   * provedor anunciou em {@code announcedAt} e pela qual não respondeu. Ela tem o mesmo tempo de
   * qualquer outro dinheiro atrasado. Depois disso o Pix termina como qualquer outro não pago,
   * porque uma pessoa não consegue encerrá-lo e a organização não pode comprar nesse meio-tempo; a
   * cobrança continua sendo consultada, e o que ela trouxer é dinheiro atrasado.
   */
  public static boolean mayBringMoney(Instant announcedAt, Instant now) {
    return now.isBefore(announcedAt.plus(LATE_MONEY_WATCH));
  }

  /**
   * A partir de quando se observa o dinheiro de um pagamento que terminou sem ele; vazio quando não
   * pode mais aparecer, ou quando não há cobrança por que perguntar. Entre o prazo de quem paga e o
   * que uma pessoa disse, vale o que vier depois: olhar de novo nunca encurta a observação. Um
   * pagamento confirmado não é observado: o que ainda poderia acontecer com ele, um estorno, não é
   * automatizado (ADR-012), e só se pergunta por isso quando o próprio provedor anuncia algo.
   */
  private static Optional<Instant> watchedFrom(Payment finished, Optional<Instant> located) {
    if (finished.status() == PaymentStatus.CONFIRMED) {
      return Optional.empty();
    }
    Optional<Instant> deadline =
        finished.providerReference().flatMap(charge -> finished.expiresAt());
    return latestOf(Stream.of(deadline, located));
  }

  private static Optional<Instant> latestOf(Stream<Optional<Instant>> moments) {
    return moments.flatMap(Optional::stream).max(Comparator.naturalOrder());
  }

  /** {@code next}, ou {@code moment} quando este ainda está à frente e vem antes. */
  private static Instant notPassing(Optional<Instant> moment, Instant now, Instant next) {
    return moment.filter(ahead -> ahead.isAfter(now) && ahead.isBefore(next)).orElse(next);
  }

  private static Duration longer(Duration one, Duration other) {
    return one.compareTo(other) >= 0 ? one : other;
  }

  private static Duration shorter(Duration one, Duration other) {
    return one.compareTo(other) <= 0 ? one : other;
  }
}
