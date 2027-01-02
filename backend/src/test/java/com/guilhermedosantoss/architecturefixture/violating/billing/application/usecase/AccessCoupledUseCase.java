package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.access.application.usecase.PermissionGate;

/**
 * Violação: um módulo de negócio que importa o módulo de acesso diretamente, em vez do contrato
 * comum. Mesmo por um caso de uso publicado por {@code access}, a dependência aponta para o lado
 * errado.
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
