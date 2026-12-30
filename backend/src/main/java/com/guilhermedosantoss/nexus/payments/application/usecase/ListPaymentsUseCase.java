package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * A page of the payment history of an organization, newest first, for its OWNER ({@code PAY-10},
 * FR-PAY-11). Every other role is refused: what the organization pays is the OWNER's alone ({@code
 * GOV-25}).
 */
public interface ListPaymentsUseCase
    extends UseCase<ListPaymentsQuery, KeysetSlice<PaymentHistoryEntry>> {}
