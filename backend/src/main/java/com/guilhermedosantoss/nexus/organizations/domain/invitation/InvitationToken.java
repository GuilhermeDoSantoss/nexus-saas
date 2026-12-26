package com.guilhermedosantoss.nexus.organizations.domain.invitation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The secret that lets the recipient accept an invitation ({@code ACC-03}).
 *
 * <p>256 bits from {@link SecureRandom}, encoded as 43 URL-safe Base64 characters without padding.
 * Only its SHA-256 is ever stored ({@link #hash()}): a token this random needs no slow hash (those
 * exist for low-entropy passwords), and an exact hash is what lets acceptance find the invitation.
 * The token itself exists in memory between creation and the creation response, and nowhere else:
 * not in the database, logs, audit, metrics, exception messages or later responses. It cannot be
 * recovered; a lost token means revoking the invitation and inviting again.
 */
public final class InvitationToken {

  private static final int BYTES = 32;

  /** Shape of a token as it travels: 256 random bits, base64url without padding (43 characters). */
  public static final String SHAPE_PATTERN = "[A-Za-z0-9_-]{43}";

  private static final Pattern SHAPE = Pattern.compile(SHAPE_PATTERN);
  private static final SecureRandom RANDOM = new SecureRandom();

  private final String value;

  private InvitationToken(String value) {
    this.value = value;
  }

  /** A new, unpredictable token. */
  public static InvitationToken generate() {
    byte[] bytes = new byte[BYTES];
    RANDOM.nextBytes(bytes);
    return new InvitationToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
  }

  /**
   * The token a person presents to accept an invitation ({@code ACC-04}), if it has the shape of
   * one: exactly 43 URL-safe Base64 characters. Anything else is no token at all, and the caller
   * answers exactly as for a token no invitation carries.
   */
  public static Optional<InvitationToken> parse(String text) {
    return text != null && SHAPE.matcher(text).matches()
        ? Optional.of(new InvitationToken(text))
        : Optional.empty();
  }

  /** The text given once to the inviter, to be passed to the recipient. */
  public String value() {
    return value;
  }

  /** SHA-256 of the token text: the only form ever stored. */
  public byte[] hash() {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
    } catch (NoSuchAlgorithmException impossible) {
      // Every Java platform must provide SHA-256.
      throw new IllegalStateException(impossible);
    }
  }

  /** Never prints the secret. */
  @Override
  public String toString() {
    return "InvitationToken[<redacted>]";
  }
}
