package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.shared.application.usecase.NullaryUseCase;
import java.util.List;

/**
 * Quais pagamentos, de qualquer organização, estão na hora de ser perguntados ao provedor ({@code
 * PAY-06}).
 *
 * <p>Poucos por vez, o que espera há mais tempo primeiro. Ele só os acha: {@link
 * ReconcilePaymentUseCase} pega cada um, e é quem decide se ainda está na hora.
 *
 * <p>É para a rotina da própria plataforma. Responde por todas as organizações, então nenhuma
 * requisição chega a ele.
 */
public interface FindDuePaymentsUseCase extends NullaryUseCase<List<DuePayment>> {}
