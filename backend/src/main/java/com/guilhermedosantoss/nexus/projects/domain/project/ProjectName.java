package com.guilhermedosantoss.nexus.projects.domain.project;

import java.text.Normalizer;
import java.util.regex.Pattern;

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

  // Control characters, and the bidirectional formatting characters that can make text read
  // differently than it is stored. Mirrored by the constraint.
  private static final Pattern FORBIDDEN =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS makes \s the Unicode White_Space property, not only ASCII whitespace.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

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
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return WHITESPACE_RUN.matcher(composed).replaceAll(" ").strip();
  }

  private static boolean isValid(String normalized) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= MAXIMUM_LENGTH && !FORBIDDEN.matcher(normalized).find();
  }
}
