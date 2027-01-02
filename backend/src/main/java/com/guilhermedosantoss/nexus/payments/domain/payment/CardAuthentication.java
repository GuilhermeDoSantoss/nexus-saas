package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A autenticação 3DS do portador de um cartão, feita no navegador com o banco dele ({@code
 * PAY-09}). É o provedor que a guarda; daqui só se cita o identificador dela na cobrança.
 *
 * <p><b>Ter uma autenticação não é estar autenticado.</b> O banco pode encerrar o processo sem
 * reconhecer o portador, e a cobrança segue mesmo assim, sem a garantia dele contra fraude. Quem
 * decide é o provedor, ao cobrar: o que o navegador disser sobre o resultado não é usado.
 *
 * <p>O identificador não é um dado pessoal nem paga nada sozinho. Mesmo assim segue só para o
 * provedor, não é gravado, e {@link #toString()} não o revela (ADR-007, seção 10).
 *
 * @param id como o provedor o entregou à página
 */
public record CardAuthentication(String id) {

  /** O maior identificador, que é também o único tamanho que ele tem. */
  public static final int LONGEST_ID = 40;

  private static final Pattern FORM =
      Pattern.compile("3DS_\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");

  public CardAuthentication {
    if (!FORM.matcher(Objects.requireNonNull(id, "id")).matches()) {
      // Nada é repetido: pode ser qualquer coisa que alguém mandou neste campo.
      throw new IllegalArgumentException("Not the identifier of a card authentication");
    }
  }

  /** A autenticação que a página enviou; vazio quando o texto não é o identificador de uma. */
  public static Optional<CardAuthentication> parse(String id) {
    return FORM.matcher(Objects.requireNonNull(id, "id")).matches()
        ? Optional.of(new CardAuthentication(id))
        : Optional.empty();
  }

  @Override
  public String toString() {
    return "CardAuthentication[redacted]";
  }
}
