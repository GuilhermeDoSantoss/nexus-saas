package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;
import java.util.Optional;

/**
 * Optional free-text description of a project: Unicode NFC, line breaks kept as line feeds, no
 * other control or text direction characters, no surrounding whitespace, 1 to {@value
 * #MAXIMUM_LENGTH} characters. Mirrored by the {@code projects_description_valid} constraint.
 *
 * <p>Absent and blank are the same thing: no description, stored as {@code NULL}. Unlike a name,
 * whitespace inside is kept as written, because a description is prose with paragraphs.
 *
 * @param value the normalized description
 */
public record ProjectDescription(String value) {

  /** Upper bound in code points, mirrored by the {@code projects_description_valid} constraint. */
  public static final int MAXIMUM_LENGTH = 2000;

  /**
   * Accepts only an already normalized, valid value; use {@link #of(String)} for input.
   *
   * @throws InvalidProjectDescriptionException if it is not
   */
  public ProjectDescription {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidProjectDescriptionException();
    }
  }

  /**
   * The description supplied from outside, or empty when it is absent or blank.
   *
   * @throws InvalidProjectDescriptionException if what remains breaks the rule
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
