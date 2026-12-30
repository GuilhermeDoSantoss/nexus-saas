package com.guilhermedosantoss.architecturefixture.violating.entitlements.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase.FindExpiredPlansUseCase;
import java.util.List;

/** Violation: a request reads which organizations, of the whole platform, lost their paid plan. */
public final class ExpirationListingController {

  private final FindExpiredPlansUseCase findExpiredPlans;

  public ExpirationListingController(FindExpiredPlansUseCase findExpiredPlans) {
    this.findExpiredPlans = findExpiredPlans;
  }

  public List<String> list() {
    return findExpiredPlans.execute();
  }
}
