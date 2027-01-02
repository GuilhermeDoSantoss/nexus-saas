package com.guilhermedosantoss.architecturefixture.violating.entitlements.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase.FindExpiredPlansUseCase;
import java.util.List;

/** Violação: uma requisição lê quais organizações, da plataforma inteira, perderam o plano pago. */
public final class ExpirationListingController {

  private final FindExpiredPlansUseCase findExpiredPlans;

  public ExpirationListingController(FindExpiredPlansUseCase findExpiredPlans) {
    this.findExpiredPlans = findExpiredPlans;
  }

  public List<String> list() {
    return findExpiredPlans.execute();
  }
}
