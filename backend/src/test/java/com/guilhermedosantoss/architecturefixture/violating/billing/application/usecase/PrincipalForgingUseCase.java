package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.shared.application.dto.AuthenticatedIdentity;

/**
 * Violation: a business module building an authenticated principal from values it was handed (for
 * example a header), which would let it ask for any person's memberships.
 */
public final class PrincipalForgingUseCase {

  public AuthenticatedIdentity impersonate(String claimedSubject) {
    return new AuthenticatedIdentity("https://issuer.test.invalid", claimedSubject);
  }
}
