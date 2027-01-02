package com.guilhermedosantoss.nexus.projects.application.dto;

import java.util.Objects;
import java.util.function.Function;

/**
 * Um campo de uma mudança parcial (PRJ-03): deixado como está, ou substituído por um valor que pode
 * ser {@code null}. São dois estados que um campo anulável comum não distingue: um campo que o
 * cliente não enviou tem de manter o valor gravado, enquanto um campo enviado como {@code null}
 * pede a retirada do valor, o que é válido num campo opcional (a descrição) e inválido num
 * obrigatório (o nome).
 *
 * @param requested se o cliente enviou o campo
 * @param value o valor enviado, possivelmente {@code null}; sem significado quando não foi pedido
 * @param <T> o tipo do campo
 */
public record FieldChange<T>(boolean requested, T value) {

  /** O campo não foi enviado: manter o valor gravado. */
  public static <T> FieldChange<T> keep() {
    return new FieldChange<>(false, null);
  }

  /** O campo foi enviado com {@code value}, possivelmente {@code null}. */
  public static <T> FieldChange<T> to(T value) {
    return new FieldChange<>(true, value);
  }

  /**
   * A mesma mudança com o valor convertido: um campo não enviado continua não enviado, um {@code
   * null} continua {@code null}, e qualquer outro valor passa por {@code mapper}, que pode
   * recusá-lo lançando uma exceção.
   */
  public <R> FieldChange<R> map(Function<? super T, ? extends R> mapper) {
    Objects.requireNonNull(mapper, "mapper");
    if (!requested) {
      return keep();
    }
    return to(value == null ? null : mapper.apply(value));
  }
}
