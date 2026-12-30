package com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase;

import java.util.List;

/** Stand-in for the listing of the second routine, which names other organizations too. */
public interface FindExpiredPlansUseCase {

  List<String> execute();
}
