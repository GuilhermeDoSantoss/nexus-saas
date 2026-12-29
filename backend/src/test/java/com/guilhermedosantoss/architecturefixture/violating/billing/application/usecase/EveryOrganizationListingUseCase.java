package com.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase.FindDuePaymentsUseCase;
import java.util.List;

/** Violation: another module learns about payments of every organization. */
public final class EveryOrganizationListingUseCase {

  private final FindDuePaymentsUseCase findDuePayments;

  public EveryOrganizationListingUseCase(FindDuePaymentsUseCase findDuePayments) {
    this.findDuePayments = findDuePayments;
  }

  public List<String> execute() {
    return findDuePayments.execute();
  }
}
