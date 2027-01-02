package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;

/**
 * O nome de exibição de um projeto: Unicode NFC, um espaço entre as palavras, sem caracteres de
 * controle ou de direção de texto, de 1 a {@value #MAXIMUM_LENGTH} caracteres. É a mesma regra do
 * nome de uma organização, e a constraint {@code projects_name_valid} a repete caractere por
 * caractere.
 *
 * <p>Os nomes não são únicos: nenhum requisito pede isso, e duas equipes podem ter, legitimamente,
 * projetos com o mesmo nome. O nome é entrada do cliente mostrada a outros membros; a interface o
 * escapa (FR-WEB-11), e a regra daqui só deixa de fora caracteres invisíveis ou enganosos.
 *
 * @param value o nome normalizado
 */
public record ProjectName(String value) {

  /** Limite superior em code points, repetido pela constraint {@code projects_name_valid}. */
  public static final int MAXIMUM_LENGTH = 150;

  /**
   * Só aceita um valor válido e já normalizado; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidProjectNameException se não é
   */
  public ProjectName {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidProjectNameException();
    }
  }

  /**
   * Normaliza e valida um nome vindo de fora.
   *
   * @throws InvalidProjectNameException se nada válido resta depois da normalização
   */
  public static ProjectName of(String text) {
    if (text == null) {
      throw new InvalidProjectNameException();
    }
    return new ProjectName(normalize(text));
  }

  private static String normalize(String text) {
    return BoundedText.normalizeOneLine(text);
  }

  private static boolean isValid(String normalized) {
    return BoundedText.isValidOneLine(normalized, MAXIMUM_LENGTH);
  }
}
