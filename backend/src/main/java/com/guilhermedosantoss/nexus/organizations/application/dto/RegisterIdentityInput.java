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
 * @param issuer the {@code iss} claim of the validated token, unchanged
 * @param subject the {@code sub} claim of the validated token, unchanged
 */
public record RegisterIdentityInput(String issuer, String subject) {

  /** The subject identifies a person; it stays out of logs and exception messages. */
  @Override
  public String toString() {
    return "RegisterIdentityInput[issuer=" + issuer + ", subject=<redacted>]";
  }
}
