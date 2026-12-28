package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A calendar day as the API receives it: {@code YYYY-MM-DD}, with a four-digit year from 1000 to
 * 9999 ({@code GOV-13}). One rule for the due date of a task and for the day a summary is asked
 * for.
 *
 * <p>{@code LocalDate.parse} alone also accepts the extended form with a signed year ({@code
 * +1000000-01-01}): such a day would be stored as is, and the largest ones fall outside
 * PostgreSQL's date range and would end in a {@code 500}. The pattern keeps every day an ordinary
 * one.
 *
 * <p>As the type of a request parameter it is built by {@link #valueOf}, which Spring MVC finds by
 * its name: text that is not a day answers {@code 400 request.invalid_parameter}, naming the
 * parameter and never repeating the value.
 */
public record CalendarDay(LocalDate value) {

  private static final Pattern FORM = Pattern.compile("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}");

  public CalendarDay {
    Objects.requireNonNull(value, "value");
  }

  /** The day {@code text} writes, or empty when it is not a day of the calendar in that form. */
  static Optional<LocalDate> parse(String text) {
    if (!FORM.matcher(text).matches()) {
      return Optional.empty();
    }
    try {
      return Optional.of(LocalDate.parse(text));
    } catch (DateTimeException notADay) {
      return Optional.empty();
    }
  }

  /**
   * The day of a request parameter.
   *
   * @throws IllegalArgumentException when {@code text} is not a day; the message leaves it out
   */
  public static CalendarDay valueOf(String text) {
    return parse(text)
        .map(CalendarDay::new)
        .orElseThrow(() -> new IllegalArgumentException("Not a calendar day (YYYY-MM-DD)"));
  }
}
