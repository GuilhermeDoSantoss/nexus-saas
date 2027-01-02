package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Uma página cortada das linhas que uma consulta por posição leu ({@code API-02}).
 *
 * <p>A consulta lê {@link PageRequest#rowsToRead()} linhas, uma a mais do que a página comporta, na
 * ordem total da lista. Se essa linha a mais veio, há outra página, e a posição de onde continuar é
 * a do último item mantido, nunca a da linha a mais: a consulta seguinte começa estritamente depois
 * dele, então nenhum item é pulado nem repetido enquanto a lista não muda.
 *
 * @param items a página, no máximo do tamanho pedido, na ordem da lista
 * @param hasNext se havia ao menos mais um item depois
 * @param <T> o tipo do item
 */
public record KeysetSlice<T>(List<T> items, boolean hasNext) {

  public KeysetSlice {
    items = List.copyOf(Objects.requireNonNull(items, "items"));
    if (hasNext && items.isEmpty()) {
      throw new IllegalArgumentException("An empty page cannot be followed by another");
    }
  }

  /**
   * Corta as linhas lidas para {@code page} na página e em haver ou não outra depois.
   *
   * @param read as linhas que a consulta devolveu, no máximo {@link PageRequest#rowsToRead()}
   */
  public static <T> KeysetSlice<T> of(List<T> read, PageRequest<?> page) {
    Objects.requireNonNull(read, "read");
    if (read.size() > page.rowsToRead()) {
      throw new IllegalArgumentException("The query read more rows than the page asked for");
    }
    boolean more = read.size() > page.size();
    return new KeysetSlice<>(more ? read.subList(0, page.size()) : read, more);
  }

  /** A posição de onde continuar, tirada do último item mantido; vazia na última página. */
  public <C> Optional<C> continueAfter(Function<? super T, C> position) {
    return hasNext ? Optional.of(position.apply(items.getLast())) : Optional.empty();
  }
}
