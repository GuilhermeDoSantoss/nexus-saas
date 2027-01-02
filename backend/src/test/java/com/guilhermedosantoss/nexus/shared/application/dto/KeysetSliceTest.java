package com.guilhermedosantoss.nexus.shared.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Os limites de uma página e o corte de uma página por chave ({@code API-02}), sem consulta de
 * contagem.
 */
class KeysetSliceTest {

  private final PageRequest<Integer> threePerPage = PageRequest.first(3);

  @Test
  void anEmptyListIsOneEmptyLastPage() {
    KeysetSlice<Integer> slice = KeysetSlice.of(List.of(), threePerPage);

    assertThat(slice.items()).isEmpty();
    assertThat(slice.hasNext()).isFalse();
    assertThat(slice.continueAfter(item -> item)).isEmpty();
  }

  @Test
  void exactlyAPageIsTheLastPage() {
    KeysetSlice<Integer> slice = KeysetSlice.of(List.of(1, 2, 3), threePerPage);

    assertThat(slice.items()).containsExactly(1, 2, 3);
    assertThat(slice.continueAfter(item -> item)).isEmpty();
  }

  /** A linha a mais só sinaliza a próxima página; a posição é a do último item mantido. */
  @Test
  void oneRowMoreThanThePageMeansAnotherPageAfterTheLastKept() {
    KeysetSlice<Integer> slice = KeysetSlice.of(List.of(1, 2, 3, 4), threePerPage);

    assertThat(slice.items()).containsExactly(1, 2, 3);
    assertThat(slice.continueAfter(item -> "after-" + item)).contains("after-3");
  }

  @Test
  void aQueryReadingMoreThanAskedIsAProgrammingError() {
    assertThatThrownBy(() -> KeysetSlice.of(List.of(1, 2, 3, 4, 5), threePerPage))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theRowsToReadAreOneMoreThanThePage() {
    assertThat(threePerPage.rowsToRead()).isEqualTo(4);
    assertThat(PageRequest.first(PageRequest.MAX_SIZE).rowsToRead()).isEqualTo(101);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, PageRequest.MAX_SIZE + 1})
  void aPageOutsideTheBoundsIsRefused(int size) {
    assertThatThrownBy(() -> new PageRequest<>(Optional.empty(), size))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theDefaultAndMaximumAreThePublishedContract() {
    assertThat(PageRequest.DEFAULT_SIZE).isEqualTo(50);
    assertThat(PageRequest.MAX_SIZE).isEqualTo(100);
  }
}
