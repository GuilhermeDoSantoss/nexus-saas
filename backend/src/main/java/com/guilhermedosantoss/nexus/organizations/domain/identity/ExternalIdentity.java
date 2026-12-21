package com.guilhermedosantoss.nexus.organizations.domain.identity;

import java.util.Objects;

/**
 * The name an identity provider gives a principal: the OpenID Connect pair issuer ({@code iss}) and
 * subject ({@code sub}).
 *
 * <p>Why the pair and nothing else: the subject is unique only within its issuer, and it is the
 * only claim the provider promises never to reassign. An e-mail address changes, is reused and can
 * be claimed at another provider, so it never identifies anybody here; two accounts with the same
 * e-mail at two issuers are two identities, never merged automatically.
 *
 * <p>Invariant: the values are kept exactly as the validated token carries them. No trimming, case
 * folding or URL normalization: OpenID Connect compares issuers and subjects as exact strings, and
 * any normalization could map two different principals onto one identity. Values that no compliant
 * provider can produce (empty, blank, control characters, a subject longer than the 255 characters
 * the specification allows, an issuer that is not an http(s) URL) are rejected instead of being
 * repaired.
 *
 * <p>Where the values come from is not this type's concern but it is its precondition: they must be
 * read from a token whose signature, issuer, audience and expiration were already validated, never
 * from a header, parameter or body. An invalid value is therefore a programming error and is
 * reported as an {@link IllegalArgumentException}, like {@code IdentityId}.
 *
 * @param issuer the {@code iss} claim, an absolute http(s) URL
 * @param subject the {@code sub} claim, unique within the issuer
 */
public record ExternalIdentity(String issuer, String subject) {

  /** OpenID Connect Core 1.0, section 2: a subject never exceeds 255 ASCII characters. */
  public static final int MAX_SUBJECT_LENGTH = 255;

  /** Bound on the issuer, mirrored by the database constraint; real issuers are far shorter. */
  public static final int MAX_ISSUER_LENGTH = 2048;

  /**
   * Validates both values without changing them.
   *
   * @throws NullPointerException if a value is null
   * @throws IllegalArgumentException if a value cannot come from a compliant provider
   */
  public ExternalIdentity {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.length() > MAX_ISSUER_LENGTH
        || !(issuer.startsWith("https://") || issuer.startsWith("http://"))
        || issuer.length() <= issuer.indexOf("://") + 3
        || containsWhitespaceOrControl(issuer)) {
      throw new IllegalArgumentException("The issuer must be an absolute http(s) URL");
    }
    if (subject.isEmpty()
        || subject.length() > MAX_SUBJECT_LENGTH
        || containsWhitespaceOrControl(subject)) {
      throw new IllegalArgumentException(
          "The subject must have 1 to " + MAX_SUBJECT_LENGTH + " visible characters");
    }
  }

  private static boolean containsWhitespaceOrControl(String value) {
    return value
        .codePoints()
        .anyMatch(
            codePoint -> Character.isWhitespace(codePoint) || Character.isISOControl(codePoint));
  }

  /**
   * Deliberately does not print the subject: it identifies a person, and this value ends up in
   * exception messages and logs by accident far more often than on purpose.
   */
  @Override
  public String toString() {
    return "ExternalIdentity[issuer=" + issuer + ", subject=<redacted>]";
  }
}
