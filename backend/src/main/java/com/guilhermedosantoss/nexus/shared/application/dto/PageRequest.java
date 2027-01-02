package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;
import java.util.Optional;

/**
 * Um pedido de uma página de uma lista paginada por posição ({@code API-02}): de onde continuar e
 * quantos itens devolver.
 *
 * <p>O tipo da posição, {@code C}, é de cada lista, porque cada uma tem a própria ordem total (o
 * identificador da identidade para membros; o instante de criação e o identificador para convites);
 * este record só o transporta. Os limites são o contrato publicado de toda lista paginada de hoje:
 * de 1 a 100 itens, 50 quando o cliente não pede. Uma lista que precise de outros os recebe por
 * decisão, não por desvio.
 *
 * @param after a posição do último item da página anterior; vazia na primeira
 * @param size quantos itens a página pode ter
 * @param <C> o tipo da posição da lista
 */
public record PageRequest<C>(Optional<C> after, int size) {

  /** O tamanho da página quando o cliente não escolhe um. */
  public static final int DEFAULT_SIZE = 50;

  /** A maior página que um cliente pode pedir. */
  public static final int MAX_SIZE = 100;

  /**
   * @throws IllegalArgumentException se {@code size} estiver fora de 1 a {@link #MAX_SIZE}; os
   *     adaptadores HTTP validam o parâmetro antes, então isto protege os próprios casos de uso
   */
  public PageRequest {
    Objects.requireNonNull(after, "after");
    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException("A page holds 1 to " + MAX_SIZE + " items");
    }
  }

  /** A primeira página, de {@code size} itens. */
  public static <C> PageRequest<C> first(int size) {
    return new PageRequest<>(Optional.empty(), size);
  }

  /**
   * Quantas linhas ler para encher esta página e saber se há outra: uma a mais do que ela comporta,
   * então nenhuma consulta de contagem é necessária.
   */
  public int rowsToRead() {
    return size + 1;
  }
}
