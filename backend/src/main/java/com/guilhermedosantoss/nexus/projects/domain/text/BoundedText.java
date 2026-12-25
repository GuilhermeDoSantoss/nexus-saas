package com.guilhermedosantoss.nexus.projects.domain.text;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * The two text rules of the projects module, shared by projects and tasks so a name and a title, or
 * two descriptions, can never drift apart: one line (names, titles) and several lines
 * (descriptions). Each value object keeps its own bound and its own error; this class only
 * normalizes and checks.
 *
 * <p><b>What the rules refuse, and why.</b> Control characters and the bidirectional formatting
 * characters, which can make text read differently than it is stored; on one line, also every line
 * break. Text is composed to NFC so the same visible text is always stored the same way, and the
 * database constraints check NFC again.
 */
public final class BoundedText {

  // Control characters and bidirectional formatting characters.
  private static final Pattern FORBIDDEN_ON_ONE_LINE =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // The same, except the line feed.
  private static final Pattern FORBIDDEN_ON_LINES =
      Pattern.compile("[\\x00-\\x09\\x0B-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS makes \s the Unicode White_Space property, not only ASCII whitespace.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  private static final Pattern LINE_BREAK = Pattern.compile("\\r\\n?");

  private BoundedText() {}

  /** NFC, every run of whitespace as one space, no surrounding space. */
  public static String normalizeOneLine(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return WHITESPACE_RUN.matcher(composed).replaceAll(" ").strip();
  }

  /** NFC, Windows and old Mac line endings as line feeds, no surrounding whitespace. */
  public static String normalizeLines(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return LINE_BREAK.matcher(composed).replaceAll("\n").strip();
  }

  /**
   * Whether a normalized one-line value has 1 to {@code maximum} code points and nothing refused.
   */
  public static boolean isValidOneLine(String normalized, int maximum) {
    return withinBounds(normalized, maximum) && !FORBIDDEN_ON_ONE_LINE.matcher(normalized).find();
  }

  /**
   * Whether a normalized multi-line value has 1 to {@code maximum} code points and nothing refused.
   */
  public static boolean isValidLines(String normalized, int maximum) {
    return withinBounds(normalized, maximum) && !FORBIDDEN_ON_LINES.matcher(normalized).find();
  }

  private static boolean withinBounds(String normalized, int maximum) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= maximum;
  }
}
