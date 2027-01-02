package com.guilhermedosantoss.architecturefixture.violating.catalog.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase.BillingEntryPoint;

/** A outra metade do ciclo proposital entre os dois módulos de exemplo. */
public final class CatalogEntryPoint {

  private BillingEntryPoint billing;

  public BillingEntryPoint billing() {
    return billing;
  }

  public void attach(BillingEntryPoint billingEntryPoint) {
    this.billing = billingEntryPoint;
  }
}
