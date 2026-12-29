package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.shared.application.usecase.NullaryUseCase;
import java.util.List;

/**
 * Which payments, of any organization, are due to be asked about at the provider ({@code PAY-06}).
 *
 * <p>A few at a time, the longest wait first. It only finds them: {@link ReconcilePaymentUseCase}
 * takes each one, and is what decides whether it is still due.
 *
 * <p>For the platform's own routine. It answers across organizations, so no request reaches it.
 */
public interface FindDuePaymentsUseCase extends NullaryUseCase<List<DuePayment>> {}
