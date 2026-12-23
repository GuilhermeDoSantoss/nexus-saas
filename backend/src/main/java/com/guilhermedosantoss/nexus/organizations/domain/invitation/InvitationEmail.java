package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The intended recipient of an invitation ({@code ACC-03}), normalized once so that creation, the
 * duplicate check, the listing and the future acceptance ({@code ACC-04}, {@code GOV-30}) all
 * compare the same value.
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

  private static final Pattern SHAPE =
      Pattern.compile("[^@\\s\\p{Cntrl}]{1,64}@[^@\\s\\p{Cntrl}]+\\.[^@\\s\\p{Cntrl}]+");

  /**
   * Accepts only an already normalized, valid address; use {@link #of(String)} for input.
   *
   * @throws InvalidInvitationEmailException if the value is not normalized or not valid
   */
  public InvitationEmail {
    if (value == null
        || value.length() < 6
        || value.length() > 254
        || !value.equals(value.strip().toLowerCase(Locale.ROOT))
        || !SHAPE.matcher(value).matches()) {
      throw new InvalidInvitationEmailException();
    }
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
