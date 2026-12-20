package com.guilhermedosantoss.architecturefixture.violating.shared.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase.BillingEntryPoint;

/** Deliberate violation: the shared kernel knows a business module. */
public interface BusinessAwareContract {

  BillingEntryPoint billing();
}
