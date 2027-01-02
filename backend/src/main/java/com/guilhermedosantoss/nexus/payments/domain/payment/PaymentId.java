package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Identificador de um pagamento, gerado pelo servidor como um UUID aleatório da versão 4, e nunca
 * recebido de um cliente. É também a referência nossa que o provedor recebe com a cobrança, então
 * não diz nada da organização, da pessoa ou do plano.
 *
 * @param value o UUID
 */
public record PaymentId(UUID value) {

  public PaymentId {
    Objects.requireNonNull(value, "value");
    if (value.version() != 4) {
      throw new IllegalArgumentException("A payment identifier is a UUID version 4");
    }
  }

  /**
   * O identificador que {@code text} nomeia, quando é um que esta API poderia ter emitido: um UUID
   * da versão 4 na forma canônica, em minúsculas. Qualquer outra coisa não nomeia pagamento nenhum,
   * então quem chama responde como a um pagamento que não existe, e não como a uma requisição
   * malformada.
   */
  public static Optional<PaymentId> parse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    try {
      UUID value = UUID.fromString(text);
      // UUID.fromString aceita grupos encurtados e maiúsculas; só a forma canônica é nossa. Outra
      // versão é recusada pelo construtor, como em qualquer outro lugar.
      return value.toString().equals(text) ? Optional.of(new PaymentId(value)) : Optional.empty();
    } catch (IllegalArgumentException notOurs) {
      return Optional.empty();
    }
  }

  /** Um identificador aleatório novo. */
  public static PaymentId generate() {
    return new PaymentId(UUID.randomUUID());
  }

  @Override
  public String toString() {
    return value.toString();
  }
}
