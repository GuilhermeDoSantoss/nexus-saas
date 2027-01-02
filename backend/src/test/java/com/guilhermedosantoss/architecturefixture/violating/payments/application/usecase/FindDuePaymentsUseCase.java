package com.guilhermedosantoss.architecturefixture.violating.payments.application.usecase;

import java.util.List;

/** Faz as vezes do caso de uso que encontra pagamentos de qualquer organização. */
public interface FindDuePaymentsUseCase {

  List<String> execute();
}
