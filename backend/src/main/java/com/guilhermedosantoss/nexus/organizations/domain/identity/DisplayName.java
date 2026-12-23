package com.guilhermedosantoss.nexus.organizations.domain.identity;

import java.text.Normalizer;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The name colleagues see for a person ({@code GOV-27}): taken from the identity provider's {@code
 * name} claim at sign-in, cleaned, and kept only if something usable remains.
 *
 * <p>Never an identifier: not unique (two people may share a name), never compared to decide who
 * someone is, never used for authentication or authorization. The identity is always issuer and
 * subject; the internal reference is always the {@code IdentityId}.
 *
 * <p>Cleaning, in this order: Unicode NFC; every run of whitespace (tabs and line breaks included)
 * becomes one space; control characters and text direction characters are removed (they could
 * reorder or hide text where the name is shown); whitespace is collapsed again and the ends are
 * trimmed. Nothing left, or more than {@value #MAXIMUM_LENGTH} code points: no name. A name too
 * long is dropped rather than cut, because a truncated name could become a different, misleading
 * one. The {@code identities_display_name_valid} constraint mirrors these rules, so the database
 * refuses anything this class would not produce.
 *
 * <p>Displaying it remains the client's job: it is text and must be escaped as text wherever shown.
 */
public record DisplayName(String value) {

  /** Upper bound in code points, mirrored by the database constraint. */
  public static final int MAXIMUM_LENGTH = 150;

  // Removed, not rejected: C0 and C1 controls and the bidirectional embedding, override and
  // isolate characters. Mirrored by the database constraint.
  private static final Pattern REMOVED =
      Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u202A-\\u202E\\u2066-\\u2069]");

  // UNICODE_CHARACTER_CLASS makes \s the Unicode White_Space property, not only ASCII whitespace.
  private static final Pattern WHITESPACE_RUN =
      Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

  /**
   * Accepts only an already clean value; use {@link #fromClaim(String)} for input.
   *
   * @throws IllegalArgumentException if the value is not exactly what cleaning would produce
   */
  public DisplayName {
    if (value == null || value.isEmpty() || !value.equals(clean(value)) || tooLong(value)) {
      throw new IllegalArgumentException("Not a clean display name");
    }
  }

  /**
   * The display name carried by a claim, if any survives cleaning.
   *
   * @param claim the raw {@code name} claim of the validated ID token; may be null
   * @return the clean name, or empty when the claim is absent, blank or too long
   */
  public static Optional<DisplayName> fromClaim(String claim) {
    if (claim == null) {
      return Optional.empty();
    }
    String cleaned = clean(claim);
    if (cleaned.isEmpty() || tooLong(cleaned)) {
      return Optional.empty();
    }
    return Optional.of(new DisplayName(cleaned));
  }

  // Whitespace first, so a tab or a line break between two words becomes a space instead of being
  // removed as a control character and gluing the words; then the invisible characters go; then
  // whitespace again, because a removed character may leave two spaces side by side.
  private static String clean(String text) {
    String composed = Normalizer.normalize(text, Normalizer.Form.NFC);
    String spaced = WHITESPACE_RUN.matcher(composed).replaceAll(" ");
    String visible = REMOVED.matcher(spaced).replaceAll("");
    return WHITESPACE_RUN.matcher(visible).replaceAll(" ").strip();
  }

  private static boolean tooLong(String text) {
    return text.codePointCount(0, text.length()) > MAXIMUM_LENGTH;
  }

  @Override
  public String toString() {
    return value;
  }
}
