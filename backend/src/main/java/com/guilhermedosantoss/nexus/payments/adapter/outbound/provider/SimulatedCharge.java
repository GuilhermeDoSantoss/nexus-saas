package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Uma cobrança do provedor simulado, escrita inteira na própria referência: como ela termina,
 * quanto é, de qual pagamento e até quando.
 *
 * <p>Por que não há uma lista de cobranças em memória: o pagamento vive mais que o processo, e
 * depois de um reinício a lista teria esquecido as cobranças que os pagamentos em aberto esperam.
 * Escrita na referência, a cobrança é a mesma para toda instância e para sempre, e pedir duas vezes
 * para o mesmo pagamento dá a mesma cobrança sem nenhum lock.
 *
 * <p>A forma é {@code SIM-<fim>-<centavos>-<validade em segundos>-<pagamento sem hífens>}, com no
 * máximo 64 caracteres, que é o que uma referência pode ter. Um cartão não tem validade e escreve
 * zero.
 *
 * @param ending como ela termina, para quem perguntar depois
 * @param payment o pagamento nosso que ela cobra
 * @param amount quanto ela cobra
 * @param deadline até quando pode ser paga; vazio para um cartão
 */
record SimulatedCharge(Ending ending, PaymentId payment, Money amount, Optional<Instant> deadline) {

  /**
   * Como uma cobrança do provedor simulado termina. Quatro letras cada um: a referência é curta.
   */
  enum Ending {
    /** Aparece como paga desde a primeira vez que alguém pergunta. */
    PAID,
    /** Recusada. */
    DENY,
    /** Ninguém a paga. */
    OPEN,
    /** Cancelada no provedor. */
    VOID,
    /** Num status que esta plataforma não conhece. */
    ODDS
  }

  private static final Pattern REFERENCE =
      Pattern.compile("SIM-([A-Z]{4})-([1-9][0-9]{0,6})-([0-9]{1,10})-([0-9a-f]{32})");

  static SimulatedCharge of(Payment payment, Ending ending) {
    return new SimulatedCharge(
        ending,
        payment.id(),
        payment.terms().price(),
        // Segundos inteiros, como o contrato de verdade escreve uma validade.
        payment.expiresAt().map(instant -> Instant.ofEpochSecond(instant.getEpochSecond())));
  }

  ProviderReference reference() {
    return new ProviderReference(
        "SIM-%s-%d-%d-%s"
            .formatted(
                ending,
                amount.cents(),
                deadline.map(Instant::getEpochSecond).orElse(0L),
                payment.toString().replace("-", "")));
  }

  /** A cobrança que a referência nomeia, ou vazio quando ela não é deste provedor. */
  static Optional<SimulatedCharge> parse(ProviderReference reference) {
    Matcher parts = REFERENCE.matcher(reference.value());
    if (!parts.matches()) {
      return Optional.empty();
    }
    String payment = parts.group(4);
    long deadline = Long.parseLong(parts.group(3));
    try {
      return Optional.of(
          new SimulatedCharge(
              Ending.valueOf(parts.group(1)),
              new PaymentId(
                  new UUID(
                      Long.parseUnsignedLong(payment, 0, 16, 16),
                      Long.parseUnsignedLong(payment, 16, 32, 16))),
              Money.brl(Long.parseLong(parts.group(2))),
              deadline == 0 ? Optional.empty() : Optional.of(Instant.ofEpochSecond(deadline))));
    } catch (IllegalArgumentException notOurs) {
      // Um fim que não existe, ou um identificador que nenhum pagamento poderia ter.
      return Optional.empty();
    }
  }
}
