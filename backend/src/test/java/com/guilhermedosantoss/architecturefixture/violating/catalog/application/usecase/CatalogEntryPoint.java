package com.guilhermedosantoss.architecturefixture.violating.catalog.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase.BillingEntryPoint;

/** Other half of the deliberate cycle between the two fixture modules. */
public final class CatalogEntryPoint {

  private BillingEntryPoint billing;

  public BillingEntryPoint billing() {
    return billing;
  }

  public void attach(BillingEntryPoint billingEntryPoint) {
    this.billing = billingEntryPoint;
  }
}
