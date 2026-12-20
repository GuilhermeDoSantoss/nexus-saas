package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import org.postgresql.core.TransactionState;

/** Violation: a use case reading the transaction state from the PostgreSQL driver API. */
public final class DriverCoupledUseCase {

  private final TransactionState transactionState;

  public DriverCoupledUseCase(TransactionState transactionState) {
    this.transactionState = transactionState;
  }

  public TransactionState transactionState() {
    return transactionState;
  }
}
