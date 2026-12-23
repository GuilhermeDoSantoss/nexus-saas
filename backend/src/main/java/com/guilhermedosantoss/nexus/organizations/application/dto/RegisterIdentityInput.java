package com.guilhermedosantoss.nexus.organizations.application.dto;

/**
 * Input of {@code RegisterIdentityUseCase}: the issuer and subject of an authenticated principal.
 *
 * <p>Plain strings on purpose: this record is the published contract other modules call (the BFF
 * login of {@code IAM-02}, in {@code access}), and they must not depend on this module's domain.
 * The use case validates the values into an {@code ExternalIdentity}.
 *
 * <p>The caller's obligation, which no type can enforce: both values are read from a token whose
 * signature, issuer, audience and expiration were already validated by Spring Security. A value
 * taken from a header, a route, a query parameter or a request body proves nothing and must never
 * reach this record.
 *
 * <p>The name is different in kind: it is shown to colleagues and never decides anything, so it is
 * accepted as sent and cleaned by the use case ({@code GOV-27}). It must still come from the same
 * validated token, never from the browser.
 *
 * @param issuer the {@code iss} claim of the validated token, unchanged
 * @param subject the {@code sub} claim of the validated token, unchanged
 * @param displayName the {@code name} claim of the same token, unchanged; null when absent
 */
public record RegisterIdentityInput(String issuer, String subject, String displayName) {

  /** A principal whose token carried no name. */
  public RegisterIdentityInput(String issuer, String subject) {
    this(issuer, subject, null);
  }

  /** The subject identifies a person; it stays out of logs and exception messages. */
  @Override
  public String toString() {
    return "RegisterIdentityInput[issuer="
        + issuer
        + ", subject=<redacted>, displayName=<redacted>]";
  }
}
