package com.guilhermedosantoss.architecturefixture.compliant.catalog.application.usecase;

import com.guilhermedosantoss.architecturefixture.compliant.billing.application.dto.IssueInvoiceInput;
import com.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase.IssueInvoiceUseCase;

/** Chamada entre módulos pela API publicada (caso de uso e DTO) do outro módulo. */
public final class DefaultPublishProductUseCase implements PublishProductUseCase {

  private final IssueInvoiceUseCase issueInvoice;

  public DefaultPublishProductUseCase(IssueInvoiceUseCase issueInvoice) {
    this.issueInvoice = issueInvoice;
  }

  @Override
  public void execute(String productName) {
    issueInvoice.execute(new IssueInvoiceInput(productName));
  }
}
