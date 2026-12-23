package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;
import java.util.Optional;

/**
 * The e-mail address the identity provider asserts for the signed-in person, as read from the ID
 * token validated at sign-in and kept in the server-side session ({@code GOV-30}, {@code ACC-04}).
 *
 * <p>Used only to prove that the person accepting an invitation is its recipient. It is never
 * stored: not in {@code identities}, not in audit, not in logs. It is valid for the session that
 * carries it; a session opened before the provider started sending it has no address at all.
 *
 * @param address the {@code email} claim, if the token had one
 * @param verified the {@code email_verified} claim; {@code false} when the claim is absent
 */
public record ProviderEmail(Optional<String> address, boolean verified) {

  public ProviderEmail {
    Objects.requireNonNull(address, "address");
  }

  /** The address only if the provider asserted it and marked it verified. */
  public Optional<String> verifiedAddress() {
    return verified ? address : Optional.empty();
  }

  /** An address is personal data: never printed. */
  @Override
  public String toString() {
    return "ProviderEmail[address=<redacted>, verified=" + verified + "]";
  }
}
