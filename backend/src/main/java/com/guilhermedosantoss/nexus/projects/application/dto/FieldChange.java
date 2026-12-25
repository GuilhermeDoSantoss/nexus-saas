package com.guilhermedosantoss.nexus.projects.application.dto;

/**
 * One field of a partial update (PRJ-03): left as it is, or replaced by a value that may be {@code
 * null}. Two states a plain nullable field cannot tell apart: a field the client did not send must
 * keep its stored value, while a field sent as {@code null} asks for a value to be removed, which
 * is valid for an optional field (the description) and invalid for a required one (the name).
 *
 * @param requested whether the client sent the field
 * @param value the value sent, possibly {@code null}; meaningless when not requested
 * @param <T> the field's type
 */
public record FieldChange<T>(boolean requested, T value) {

  /** The field was not sent: keep the stored value. */
  public static <T> FieldChange<T> keep() {
    return new FieldChange<>(false, null);
  }

  /** The field was sent with {@code value}, possibly {@code null}. */
  public static <T> FieldChange<T> to(T value) {
    return new FieldChange<>(true, value);
  }
}
