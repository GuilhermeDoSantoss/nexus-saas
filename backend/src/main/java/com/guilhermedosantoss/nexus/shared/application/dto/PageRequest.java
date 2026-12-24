package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;
import java.util.Optional;

/**
 * A request for one page of a keyset-paginated list ({@code API-02}): where to continue and how
 * many items to return.
 *
 * <p>The position type {@code C} belongs to each list, because each list has its own total order
 * (an identity identifier for members, creation instant and identifier for invitations); this
 * record only carries it. The bounds are the published contract of every paginated list today: 1 to
 * 100 items, 50 when the client does not ask. A list that needs other bounds gets them by a
 * decision, not by drift.
 *
 * @param after the position of the last item of the previous page; empty for the first page
 * @param size how many items the page may hold
 * @param <C> the list's position type
 */
public record PageRequest<C>(Optional<C> after, int size) {

  /** The size of a page when the client does not choose one. */
  public static final int DEFAULT_SIZE = 50;

  /** The largest page a client may ask for. */
  public static final int MAX_SIZE = 100;

  /**
   * @throws IllegalArgumentException if {@code size} is outside 1 to {@link #MAX_SIZE}; the HTTP
   *     adapters validate the parameter first, so this guards the use cases themselves
   */
  public PageRequest {
    Objects.requireNonNull(after, "after");
    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException("A page holds 1 to " + MAX_SIZE + " items");
    }
  }

  /** The first page, of {@code size} items. */
  public static <C> PageRequest<C> first(int size) {
    return new PageRequest<>(Optional.empty(), size);
  }

  /**
   * How many rows to read to fill this page and learn whether another one follows: one more than
   * the page holds, so no count query is ever needed.
   */
  public int rowsToRead() {
    return size + 1;
  }
}
