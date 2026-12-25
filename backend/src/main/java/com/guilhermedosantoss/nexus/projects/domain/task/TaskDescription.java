package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;
import java.util.Optional;

/**
 * The optional description of a task: several lines, normalized to NFC with line feeds, 1 to
 * {@value #MAXIMUM_LENGTH} code points, the line feed being the only control character kept. The
 * same rule as a project description ({@link BoundedText}); mirrored by the {@code
 * tasks_description_valid} constraint.
 *
 * @param value the normalized description
 */
public record TaskDescription(String value) {

  /** Upper bound in code points, mirrored by the {@code tasks_description_valid} constraint. */
  public static final int MAXIMUM_LENGTH = 2000;

  /**
   * Accepts only an already normalized, valid value; use {@link #of(String)} for input.
   *
   * @throws InvalidTaskDescriptionException if it is not
   */
  public TaskDescription {
    if (value == null
        || !value.equals(BoundedText.normalizeLines(value))
        || !BoundedText.isValidLines(value, MAXIMUM_LENGTH)) {
      throw new InvalidTaskDescriptionException();
    }
  }

  /**
   * The description supplied from outside, or empty when it is absent or blank.
   *
   * @throws InvalidTaskDescriptionException if what remains breaks the rule
   */
  public static Optional<TaskDescription> of(String text) {
    if (text == null) {
      return Optional.empty();
    }
    String normalized = BoundedText.normalizeLines(text);
    return normalized.isEmpty() ? Optional.empty() : Optional.of(new TaskDescription(normalized));
  }
}
