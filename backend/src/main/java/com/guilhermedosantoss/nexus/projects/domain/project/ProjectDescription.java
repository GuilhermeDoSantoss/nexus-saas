package com.guilhermedosantoss.nexus.projects.domain.project;

import java.text.Normalizer;
import java.util.Optional;
import java.util.regex.Pattern;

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

  // Every control character but the line feed, and the bidirectional formatting characters.
  private static final Pattern FORBIDDEN =
      Pattern.compile("[\\x00-\\x09\\x0B-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n?");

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

  // Windows and old Mac line endings become line feeds; then surrounding whitespace goes.
  private static String normalize(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return LINE_BREAK.matcher(composed).replaceAll("\n").strip();
  }

  private static boolean isValid(String normalized) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= MAXIMUM_LENGTH && !FORBIDDEN.matcher(normalized).find();
  }
}
