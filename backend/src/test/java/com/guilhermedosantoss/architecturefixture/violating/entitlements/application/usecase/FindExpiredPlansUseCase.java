package com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase;

import java.util.List;

/** Faz as vezes da listagem da segunda rotina, que também nomeia outras organizações. */
public interface FindExpiredPlansUseCase {

  List<String> execute();
}
