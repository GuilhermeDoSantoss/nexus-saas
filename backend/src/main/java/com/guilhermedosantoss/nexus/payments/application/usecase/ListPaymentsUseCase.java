package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Uma página do histórico de pagamentos de uma organização, os mais novos primeiro, para o OWNER
 * dela ({@code PAY-10}, FR-PAY-11). Qualquer outro papel é recusado: o que a organização paga é só
 * do OWNER ({@code GOV-25}).
 */
public interface ListPaymentsUseCase
    extends UseCase<ListPaymentsQuery, KeysetSlice<PaymentHistoryEntry>> {}
