package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Registers the global identity of an authenticated principal on its first access, and resolves it
 * on every later one ({@code IAM-04}).
 *
 * <p>The problem it solves: a person who works for an agency and for a consultancy must be one
 * identity with two memberships, not two accounts. The identity is keyed by the issuer and subject
 * of the identity provider, never by e-mail, so it survives a change of address and is never merged
 * with another provider's account.
 *
 * <p>What it does not do: it grants nothing. A registered identity has no organization, role or
 * permission; those come from memberships ({@code ORG-02}, {@code ACC-02}) and are checked on every
 * tenant-scoped request ({@code ISO-06}). It does not authenticate either: the input must come from
 * a token Spring Security already validated (see {@link RegisterIdentityInput}).
 *
 * <p>Idempotent and safe under concurrency: see {@code IdentityRegistry}. The caller is the BFF
 * login of {@code IAM-02}: {@code IdentityRegisteringOidcUserService} in {@code access} calls it
 * when a browser session is established.
 */
public interface RegisterIdentityUseCase
    extends UseCase<RegisterIdentityInput, RegisteredIdentity> {

  /**
   * Returns the identity of the principal, creating it on its first access.
   *
   * @throws UntrustedIdentityIssuerException if the issuer is not a configured identity provider;
   *     nothing is registered
   * @throws IllegalArgumentException if the values cannot come from a compliant provider; nothing
   *     is registered
   */
  @Override
  RegisteredIdentity execute(RegisterIdentityInput input);
}
