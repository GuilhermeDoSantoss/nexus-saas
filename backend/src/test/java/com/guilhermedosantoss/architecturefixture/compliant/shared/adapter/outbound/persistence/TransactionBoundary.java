package com.guilhermedosantoss.architecturefixture.compliant.shared.adapter.outbound.persistence;

import org.springframework.transaction.support.TransactionTemplate;

/** The one place allowed to demarcate transactions: the shared persistence adapter. */
public final class TransactionBoundary {

  private final TransactionTemplate transactions;

  public TransactionBoundary(TransactionTemplate transactions) {
    this.transactions = transactions;
  }

  public void run(Runnable work) {
    transactions.executeWithoutResult(status -> work.run());
  }
}
