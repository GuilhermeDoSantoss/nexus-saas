package com.guilhermedosantoss.nexus.organizations.domain.organization;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * The display name of an organization, such as "Agência Lume Digital Ltda.".
 *
 * <p>Real company names carry accents, punctuation, digits and symbols ("Café & Cia", "3M do
 * Brasil"), so no character class is imposed: the rules only remove what cannot be a legitimate
 * name or would make two equal names compare as different.
 *
 * <ul>
 *   <li><b>Unicode NFC.</b> "é" typed as one code point or as "e" plus a combining accent becomes
 *       the same text; otherwise two visually equal names would be stored differently.
 *   <li><b>Whitespace.</b> Every run of Unicode whitespace (tabs, line breaks, no-break and wide
 *       spaces included) becomes one ASCII space, then leading and trailing spaces are removed, so
 *       the stored form is deterministic and two names that look equal are equal.
 *   <li><b>No control characters</b> (C0, DEL and C1). They are invisible, break logs and exports,
 *       and are never part of a name.
 *   <li><b>No bidirectional overrides or isolates</b> (U+202A to U+202E, U+2066 to U+2069). They
 *       reorder the text around them when displayed, so a name could read differently from what is
 *       stored: a spoofing vector once the name is shown to other people, in invitations for
 *       example.
 *   <li><b>Length 1 to 150 code points</b> after normalization. The Blueprint fixes no limit; 150
 *       leaves room for long legal names and still fits every screen and report line.
 * </ul>
 *
 * <p>The table {@code tenants} enforces the same rules in a {@code CHECK} constraint. Changing one
 * side without the other makes the database reject what the domain accepted (or the opposite);
 * {@code OrganizationConstraintParityIntegrationTest} fails when they diverge.
 *
 * @param value the normalized name
 */
public record OrganizationName(String value) {

  /** Upper bound in code points, mirrored by the {@code tenants_name_valid} constraint. */
  public static final int MAXIMUM_LENGTH = 150;

  // Mirrored character by character by the tenants_name_valid constraint.
  private static final Pattern FORBIDDEN =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS makes \s the Unicode White_Space property, not only ASCII whitespace.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  /**
   * Accepts only an already normalized value; use {@link #of(String)} for input.
   *
   * @throws InvalidOrganizationNameException if the value is not a normalized, valid name
   */
  public OrganizationName {
    if (value == null || !value.equals(normalize(value)) || !isValid(value)) {
      throw new InvalidOrganizationNameException();
    }
  }

  /**
   * Normalizes and validates a name supplied from outside.
   *
   * @throws InvalidOrganizationNameException if nothing valid remains after normalization
   */
  public static OrganizationName of(String text) {
    if (text == null) {
      throw new InvalidOrganizationNameException();
    }
    return new OrganizationName(normalize(text));
  }

  private static String normalize(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    return WHITESPACE_RUN.matcher(composed).replaceAll(" ").strip();
  }

  private static boolean isValid(String normalized) {
    int length = normalized.codePointCount(0, normalized.length());
    return length >= 1 && length <= MAXIMUM_LENGTH && !FORBIDDEN.matcher(normalized).find();
  }

  @Override
  public String toString() {
    return value;
  }
}
