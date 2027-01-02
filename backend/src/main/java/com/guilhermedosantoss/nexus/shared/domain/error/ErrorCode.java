package com.guilhermedosantoss.nexus.shared.domain.error;

import java.io.Serializable;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Identificador estável e legível por máquina de uma falha, escrito como {@code
 * <contexto>.<motivo>} (por exemplo, {@code projects.quota_exceeded}).
 *
 * <p>O código faz parte do contrato público da API: clientes decidem por ele, painéis agrupam por
 * ele e o suporte o procura nos logs. Depois de publicado, um código nunca é renomeado nem
 * reaproveitado com outro significado; situação nova recebe código novo. O texto para pessoas pode
 * ser reescrito, o código não.
 *
 * <p>O formato é restrito a ASCII minúsculo para o valor atravessar JSON, coletores de log e
 * rótulos de métrica sem escape. Um código inválido é erro de programação, acusado na construção.
 *
 * @param value o identificador, por exemplo {@code organizations.slug_already_taken}
 */
public record ErrorCode(String value) implements Serializable {

  /** Limite superior que mantém o código utilizável como rótulo de métrica e como campo de log. */
  private static final int MAX_LENGTH = 80;

  /**
   * Dois ou mais segmentos separados por ponto, em snake case minúsculo, cada um começando por
   * letra.
   */
  private static final Pattern FORMAT =
      Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*(\\.[a-z][a-z0-9]*(_[a-z0-9]+)*)+");

  /**
   * Confere o formato.
   *
   * @throws NullPointerException se {@code value} for nulo
   * @throws IllegalArgumentException se {@code value} não seguir o formato documentado
   */
  public ErrorCode {
    Objects.requireNonNull(value, "value");
    if (value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
      throw new IllegalArgumentException(
          "An error code must look like 'context.reason' in lowercase snake case, got: " + value);
    }
  }

  /** Fábrica que se lê melhor do que o construtor onde uma constante é declarada. */
  public static ErrorCode of(String value) {
    return new ErrorCode(value);
  }

  @Override
  public String toString() {
    return value;
  }
}
