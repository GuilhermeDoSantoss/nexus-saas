package com.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.billing.application.dto.IssueInvoiceInput;

/** Inbound port published to other modules. */
public interface IssueInvoiceUseCase {

  void execute(IssueInvoiceInput input);
}
