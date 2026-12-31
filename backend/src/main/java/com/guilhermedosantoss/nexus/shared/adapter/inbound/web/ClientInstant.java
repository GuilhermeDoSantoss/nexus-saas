package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * A hora que vem de quem chama: a posição de um cursor, em microssegundos (a precisão do banco), ou
 * o texto ISO-8601 de um filtro ({@code API-02}).
 *
 * <p><b>Por que existe uma faixa.</b> O Java lê anos que o PostgreSQL não representa. Sem o limite,
 * um cursor editado ou um filtro com o ano -9999 passaria pela borda e só falharia na consulta,
 * como {@code 500}, quando o erro é de quem chamou. A faixa aceita, do ano 1 ao 9999, cabe inteira
 * no {@code timestamptz} e contém toda hora que a plataforma grava.
 *
 * <p>Fora da faixa, ou fora do formato, o resultado é vazio: cada lista responde com o seu próprio
 * código de erro.
 */
public final class ClientInstant {

  private static final Instant FIRST = Instant.parse("0001-01-01T00:00:00Z");
  private static final Instant END = Instant.parse("+10000-01-01T00:00:00Z");

  private ClientInstant() {}

  /** O campo de um cursor: microssegundos desde 1970. */
  public static String toMicros(Instant instant) {
    return Long.toString(ChronoUnit.MICROS.between(Instant.EPOCH, instant));
  }

  /** A hora de um campo escrito por {@link #toMicros}, ou vazio quando não é uma hora aceita. */
  public static Optional<Instant> ofMicros(String text) {
    try {
      return accepted(Instant.EPOCH.plus(Long.parseLong(text), ChronoUnit.MICROS));
    } catch (NumberFormatException notANumber) {
      return Optional.empty();
    }
  }

  /** A hora de um texto ISO-8601, ou vazio quando não é uma hora aceita. */
  public static Optional<Instant> parse(String text) {
    try {
      return accepted(Instant.parse(text));
    } catch (DateTimeException notAnInstant) {
      return Optional.empty();
    }
  }

  private static Optional<Instant> accepted(Instant instant) {
    return instant.isBefore(FIRST) || !instant.isBefore(END)
        ? Optional.empty()
        : Optional.of(instant);
  }
}
