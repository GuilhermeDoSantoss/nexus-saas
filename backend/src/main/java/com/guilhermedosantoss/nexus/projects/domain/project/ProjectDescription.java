package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;
import java.util.Optional;

/**
 * A descrição de um projeto, em texto livre e opcional: Unicode NFC, com as quebras de linha
 * mantidas como LF, sem outros caracteres de controle ou de direção de texto, sem espaços nas
 * pontas, de 1 a {@value #MAXIMUM_LENGTH} caracteres. A constraint {@code
 * projects_description_valid} a repete.
 *
 * <p>Ausente e em branco são a mesma coisa: nenhuma descrição, gravada como {@code NULL}. Ao
 * contrário de um nome, os espaços de dentro são mantidos como escritos, porque uma descrição é um
 * texto com parágrafos.
 *
 * @param value a descrição normalizada
 */
public record ProjectDescription(String value) {

  /**
   * Limite superior em code points, repetido pela constraint {@code projects_description_valid}.
   */
  public static final int MAXIMUM_LENGTH = 2000;

  /**
   * Só aceita um valor válido e já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidProjectDescriptionException se não é
   */
  public ProjectDescription {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidProjectDescriptionException();
    }
  }

  /**
   * A descrição vinda de fora, ou vazio quando está ausente ou em branco.
   *
   * @throws InvalidProjectDescriptionException se o que resta viola a regra
   */
  public static Optional<ProjectDescription> of(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String normalized = normalize(text);
    return normalized.isEmpty()
        ? Optional.empty()
        : Optional.of(new ProjectDescription(normalized));
  }

  private static String normalize(String text) {
    return BoundedText.normalizeLines(text);
  }

  private static boolean isValid(String normalized) {
    return BoundedText.isValidLines(normalized, MAXIMUM_LENGTH);
  }
}
