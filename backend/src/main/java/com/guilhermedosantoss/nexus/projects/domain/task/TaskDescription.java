package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;
import java.util.Optional;

/**
 * A descrição opcional de uma tarefa: várias linhas, normalizada para NFC com quebras LF, de 1 a
 * {@value #MAXIMUM_LENGTH} code points, com o LF como único caractere de controle mantido. É a
 * mesma regra da descrição de um projeto ({@link BoundedText}); a constraint {@code
 * tasks_description_valid} a repete.
 *
 * @param value a descrição normalizada
 */
public record TaskDescription(String value) {

  /** Limite superior em code points, repetido pela constraint {@code tasks_description_valid}. */
  public static final int MAXIMUM_LENGTH = 2000;

  /**
   * Só aceita um valor válido e já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidTaskDescriptionException se não é
   */
  public TaskDescription {
    if (value == null
        || !value.equals(BoundedText.normalizeLines(value))
        || !BoundedText.isValidLines(value, MAXIMUM_LENGTH)) {
      throw new InvalidTaskDescriptionException();
    }
  }

  /**
   * A descrição vinda de fora, ou vazio quando está ausente ou em branco.
   *
   * @throws InvalidTaskDescriptionException se o que resta viola a regra
   */
  public static Optional<TaskDescription> of(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String normalized = BoundedText.normalizeLines(text);
    return normalized.isEmpty() ? Optional.empty() : Optional.of(new TaskDescription(normalized));
  }
}
