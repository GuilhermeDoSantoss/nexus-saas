package io.github.guilhermedosantoss.architecturefixture.violating.shared.application.usecase;

import io.github.guilhermedosantoss.architecturefixture.violating.billing.application.usecase.BillingEntryPoint;

/** Deliberate violation: the shared kernel knows a business module. */
public interface BusinessAwareContract {

  BillingEntryPoint billing();
}
