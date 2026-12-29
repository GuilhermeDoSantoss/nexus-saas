package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

import java.util.List;

/** Stand-in for the use case that finds payments of any organization. */
public interface FindDuePaymentsUseCase {

  List<String> execute();
}
