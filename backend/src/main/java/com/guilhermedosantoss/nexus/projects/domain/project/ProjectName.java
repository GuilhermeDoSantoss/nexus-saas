package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;

/**
 * Display name of a project: Unicode NFC, one space between words, no control or text direction
 * characters, 1 to {@value #MAXIMUM_LENGTH} characters. The same rule as an organization name, and
 * mirrored character by character by the {@code projects_name_valid} constraint.
 *
 * <p>Names are not unique: no requirement asks for it, and two teams can legitimately run projects
 * with the same name. The name is customer input shown to other members; the interface escapes it
 * (FR-WEB-11), and the rule here only keeps invisible or misleading characters out.
 *
 * @param value the normalized name
 */
public record ProjectName(String value) {

  /** Upper bound in code points, mirrored by the {@code projects_name_valid} constraint. */
  public static final int MAXIMUM_LENGTH = 150;

  /**
   * Accepts only an already normalized, valid value; use {@link #of(String)} for input.
   *
   * @throws InvalidProjectNameException if it is not
   */
  public ProjectName {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidProjectNameException();
    }
  }

  /**
   * Normalizes and validates a name supplied from outside.
   *
   * @throws InvalidProjectNameException if nothing valid remains after normalization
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
