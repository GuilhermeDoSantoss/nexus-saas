package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;

/**
 * O título de uma tarefa: uma linha, normalizada para NFC e com as sequências de espaços reduzidas,
 * de 1 a {@value #MAXIMUM_LENGTH} code points, sem caracteres de controle ou de direção de texto. É
 * a mesma regra do nome de um projeto ({@link BoundedText}); a constraint {@code tasks_title_valid}
 * a repete.
 *
 * @param value o título normalizado
 */
public record TaskTitle(String value) {

  /** Limite superior em code points, repetido pela constraint {@code tasks_title_valid}. */
  public static final int MAXIMUM_LENGTH = 150;

  /**
   * Só aceita um valor válido e já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidTaskTitleException se não é
   */
  public TaskTitle {
    if (value == null
        || !value.equals(BoundedText.normalizeOneLine(value))
        || !BoundedText.isValidOneLine(value, MAXIMUM_LENGTH)) {
      throw new InvalidTaskTitleException();
    }
  }

  /**
   * Normaliza e valida um título vindo de fora.
   *
   * @throws InvalidTaskTitleException se nada válido resta depois da normalização
   */
  public static TaskTitle of(String text) {
    if (text == null) {
      throw new InvalidTaskTitleException();
    }
    return new TaskTitle(BoundedText.normalizeOneLine(text));
  }
}
