package com.guilhermedosantoss.architecturefixture.violating.entitlements.application.usecase;

/** Faz as vezes da segunda rotina da plataforma, para nenhuma regra olhar só para a primeira. */
public interface RecordPlanExpirationUseCase {

  void execute(String tenantId);
}
