package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Um dia do calendário como a API o recebe: {@code YYYY-MM-DD}, com um ano de quatro algarismos, de
 * 1000 a 9999 ({@code GOV-13}). É uma regra só para o prazo de uma tarefa e para o dia em que se
 * pede um resumo.
 *
 * <p>Sozinho, {@code LocalDate.parse} também aceita a forma estendida, com sinal no ano ({@code
 * +1000000-01-01}): um dia assim seria gravado como veio, e os maiores ficam fora do intervalo de
 * datas do PostgreSQL e terminariam num {@code 500}. O padrão mantém todo dia um dia comum.
 *
 * <p>Como tipo de um parâmetro da requisição, é montado por {@link #valueOf}, que o Spring MVC
 * encontra pelo nome: um texto que não é um dia responde {@code 400 request.invalid_parameter}, que
 * nomeia o parâmetro e nunca repete o valor.
 */
public record CalendarDay(LocalDate value) {

  private static final Pattern FORM = Pattern.compile("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}");

  public CalendarDay {
    Objects.requireNonNull(value, "value");
  }

  /**
   * O dia que {@code text} escreve, ou vazio quando ele não é um dia do calendário nesse formato.
   */
  static Optional<LocalDate> parse(String text) {
    if (!FORM.matcher(text).matches()) {
      return Optional.empty();
    }
    try {
      return Optional.of(LocalDate.parse(text));
    } catch (DateTimeException notADay) {
      return Optional.empty();
    }
  }

  /**
   * O dia de um parâmetro da requisição.
   *
   * @throws IllegalArgumentException quando {@code text} não é um dia; a mensagem não o traz
   */
  public static CalendarDay valueOf(String text) {
    return parse(text)
        .map(CalendarDay::new)
        .orElseThrow(() -> new IllegalArgumentException("Not a calendar day (YYYY-MM-DD)"));
  }
}
