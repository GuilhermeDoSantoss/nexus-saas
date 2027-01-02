package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import org.postgresql.core.TransactionState;

/** Violação: um caso de uso que lê o estado da transação pela API do driver do PostgreSQL. */
public final class DriverCoupledUseCase {

  private final TransactionState transactionState;

  public DriverCoupledUseCase(TransactionState transactionState) {
    this.transactionState = transactionState;
  }

  public TransactionState transactionState() {
    return transactionState;
  }
}
