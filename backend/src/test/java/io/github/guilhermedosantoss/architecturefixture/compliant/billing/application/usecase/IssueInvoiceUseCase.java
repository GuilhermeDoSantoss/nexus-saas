package io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase;

import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.dto.IssueInvoiceInput;

/** Inbound port published to other modules. */
public interface IssueInvoiceUseCase {

  void execute(IssueInvoiceInput input);
}
