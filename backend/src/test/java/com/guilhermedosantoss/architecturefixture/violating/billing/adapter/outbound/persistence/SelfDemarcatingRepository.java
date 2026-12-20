package com.guilhermedosantoss.architecturefixture.violating.billing.adapter.outbound.persistence;

import org.springframework.transaction.support.TransactionTemplate;

/** Violation: a repository of a business module opening its own transaction. */
public final class SelfDemarcatingRepository {

  private final TransactionTemplate transactions;

  public SelfDemarcatingRepository(TransactionTemplate transactions) {
    this.transactions = transactions;
  }

  public void save() {
    transactions.executeWithoutResult(status -> {});
  }
}
