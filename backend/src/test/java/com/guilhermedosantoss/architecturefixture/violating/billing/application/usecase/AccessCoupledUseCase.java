package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.access.application.usecase.PermissionGate;

/**
 * Violation: a business module importing the access module directly instead of the shared contract.
 * Even through a published use case of {@code access}, the dependency points the wrong way.
 */
public final class AccessCoupledUseCase {

  private final PermissionGate gate;

  public AccessCoupledUseCase(PermissionGate gate) {
    this.gate = gate;
  }

  public boolean issue() {
    return gate.allows("billing.issue");
  }
}
