package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.projects.domain.text.BoundedText;

/**
 * The title of a task: one line, normalized to NFC with whitespace runs collapsed, 1 to {@value
 * #MAXIMUM_LENGTH} code points, no control or text direction characters. The same rule as a project
 * name ({@link BoundedText}); mirrored by the {@code tasks_title_valid} constraint.
 *
 * @param value the normalized title
 */
public record TaskTitle(String value) {

  /** Upper bound in code points, mirrored by the {@code tasks_title_valid} constraint. */
  public static final int MAXIMUM_LENGTH = 150;

  /**
   * Accepts only an already normalized, valid value; use {@link #of(String)} for input.
   *
   * @throws InvalidTaskTitleException if it is not
   */
  public TaskTitle {
    if (value == null
        || !value.equals(BoundedText.normalizeOneLine(value))
        || !BoundedText.isValidOneLine(value, MAXIMUM_LENGTH)) {
      throw new InvalidTaskTitleException();
    }
  }

  /**
   * Normalizes and validates a title supplied from outside.
   *
   * @throws InvalidTaskTitleException if nothing valid remains after normalization
   */
  public static TaskTitle of(String text) {
    if (text == null) {
      throw new InvalidTaskTitleException();
    }
    return new TaskTitle(BoundedText.normalizeOneLine(text));
  }
}
