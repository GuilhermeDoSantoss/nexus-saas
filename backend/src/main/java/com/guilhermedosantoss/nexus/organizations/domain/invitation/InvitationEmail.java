package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import java.util.Locale;

/**
 * The intended recipient of an invitation ({@code ACC-03}), normalized once so that creation, the
 * duplicate check, the listing and the acceptance ({@code ACC-04}, {@code GOV-30}) all compare the
 * same value.
 *
 * <p>Normalization: surrounding whitespace trimmed, the whole address in lower case (the identity
 * provider stores addresses in lower case, so the comparison at acceptance stays exact). No
 * provider-specific rewriting (dots or plus aliases are kept): two such addresses may belong to two
 * people. Validation is deliberately structural (one {@code @}, a dotted domain, no whitespace or
 * control characters, at most 254 characters with a local part of at most 64); whether the address
 * exists is never checked, and nothing reveals whether it belongs to someone on the platform.
 *
 * <p>The {@code invitations_email_valid} constraint mirrors these rules.
 */
public record InvitationEmail(String value) {

  /** Shortest address accepted ({@code a@b.co}). Public: the API contract publishes it. */
  public static final int MINIMUM_LENGTH = 6;

  /** Longest address accepted (RFC 5321 path limit). Public: the API contract publishes it. */
  public static final int MAXIMUM_LENGTH = 254;

  private static final int MAXIMUM_LOCAL_PART = 64;

  /**
   * Accepts only an already normalized, valid address; use {@link #of(String)} for input.
   *
   * @throws InvalidInvitationEmailException if the value is not normalized or not valid
   */
  public InvitationEmail {
    if (value == null
        || value.length() < MINIMUM_LENGTH
        || value.length() > MAXIMUM_LENGTH
        || !value.equals(value.strip().toLowerCase(Locale.ROOT))
        || !hasAddressShape(value)) {
      throw new InvalidInvitationEmailException();
    }
  }

  /**
   * One {@code @} after a local part of 1 to 64 characters, no whitespace or control character
   * anywhere, and a domain with a dot that is neither its first nor its last character. The same
   * rule as the former expression {@code [^@\s\p{Cntrl}]{1,64}@[^@\s\p{Cntrl}]+\.[^@\s\p{Cntrl}]+}
   * and as the {@code invitations_email_valid} constraint, checked in one linear pass: that
   * expression could split the domain at any of its dots and backtrack polynomially on input such
   * as {@code !@!.!.!.…}, and the address now also comes from the identity provider ({@code
   * ACC-04}).
   */
  private static boolean hasAddressShape(String value) {
    int at = value.indexOf('@');
    if (at < 1 || at > MAXIMUM_LOCAL_PART || at != value.lastIndexOf('@')) {
      return false;
    }
    for (int index = 0; index < value.length(); index++) {
      char character = value.charAt(index);
      // \s and \p{Cntrl} together are exactly U+0000 to U+0020 and U+007F.
      if (character <= ' ' || character == '\u007f') {
        return false;
      }
    }
    String domain = value.substring(at + 1);
    int firstInnerDot = domain.indexOf('.', 1);
    return firstInnerDot > 0 && firstInnerDot < domain.length() - 1;
  }

  /** Normalizes and validates an address supplied by the inviter. */
  public static InvitationEmail of(String text) {
    if (text == null) {
      throw new InvalidInvitationEmailException();
    }
    return new InvitationEmail(text.strip().toLowerCase(Locale.ROOT));
  }

  /** An address is personal data: it never goes to logs or exception messages through this type. */
  @Override
  public String toString() {
    return "InvitationEmail[<redacted>]";
  }
}
