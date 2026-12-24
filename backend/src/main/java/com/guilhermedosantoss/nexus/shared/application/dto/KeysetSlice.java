package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * One page cut from the rows a keyset query read ({@code API-02}).
 *
 * <p>The query reads {@link PageRequest#rowsToRead()} rows, one more than the page holds, in the
 * list's total order. If that extra row came back, another page follows and the position to
 * continue after is the last item kept, never the extra row: the next query starts strictly after
 * it, so no item is skipped and none is repeated while the list does not change.
 *
 * @param items the page, at most the requested size, in the list's order
 * @param hasNext whether at least one more item followed
 * @param <T> the item type
 */
public record KeysetSlice<T>(List<T> items, boolean hasNext) {

  public KeysetSlice {
    items = List.copyOf(Objects.requireNonNull(items, "items"));
    if (hasNext && items.isEmpty()) {
      throw new IllegalArgumentException("An empty page cannot be followed by another");
    }
  }

  /**
   * Cuts the rows read for {@code page} into the page and whether another follows.
   *
   * @param read the rows the query returned, at most {@link PageRequest#rowsToRead()}
   */
  public static <T> KeysetSlice<T> of(List<T> read, PageRequest<?> page) {
    Objects.requireNonNull(read, "read");
    if (read.size() > page.rowsToRead()) {
      throw new IllegalArgumentException("The query read more rows than the page asked for");
    }
    boolean more = read.size() > page.size();
    return new KeysetSlice<>(more ? read.subList(0, page.size()) : read, more);
  }

  /** The position to continue after, taken from the last item kept; empty on the last page. */
  public <C> Optional<C> continueAfter(Function<? super T, C> position) {
    return hasNext ? Optional.of(position.apply(items.getLast())) : Optional.empty();
  }
}
