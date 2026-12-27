package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.TrustedIdentityIssuers;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link RegisterIdentityUseCase}: validate, check the issuer, delegate to the registry.
 *
 * <p>Order matters: the values are validated and the issuer is checked before the registry is
 * touched, so an untrusted or malformed principal never reaches the database, not even as a failed
 * insert. The use case adds no rule of its own on uniqueness or concurrency: those are the
 * registry's contract, enforced by the database, because a check made here could always be raced.
 */
public final class DefaultRegisterIdentityUseCase implements RegisterIdentityUseCase {

  private final IdentityRegistry registry;
  private final TrustedIdentityIssuers trustedIssuers;

  public DefaultRegisterIdentityUseCase(
      IdentityRegistry registry, TrustedIdentityIssuers trustedIssuers) {
    this.registry = Objects.requireNonNull(registry, "registry");
    this.trustedIssuers = Objects.requireNonNull(trustedIssuers, "trustedIssuers");
  }

  @Override
  public RegisteredIdentity execute(RegisterIdentityInput input) {
    Objects.requireNonNull(input, "input");
    ExternalIdentity externalIdentity = new ExternalIdentity(input.issuer(), input.subject());
    if (!trustedIssuers.trusts(externalIdentity.issuer())) {
      throw new UntrustedIdentityIssuerException(externalIdentity.issuer());
    }
    RegisteredIdentity registered = registry.register(externalIdentity);
    // After the registration: the writer only updates an existing row. The name is cleaned here;
    // a claim with nothing usable clears the stored name (GOV-27).
    Optional<DisplayName> displayName = DisplayName.fromClaim(input.displayName());
    registry.recordDisplayName(externalIdentity, displayName);
    // Returned only after it was stored, so what the person sees as their own name in the session
    // is what colleagues see in the lists, never the raw claim.
    return registered.named(displayName.map(DisplayName::value));
  }
}
