package io.github.guilhermedosantoss.architecturefixture.compliant.billing.adapter.config;

import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.port.InvoiceRepository;
import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase.DefaultIssueInvoiceUseCase;
import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase.IssueInvoiceUseCase;
import java.time.Clock;

/** Module wiring: instantiates the use case from its outbound ports. */
public final class BillingWiring {

  public IssueInvoiceUseCase issueInvoiceUseCase(InvoiceRepository invoices, Clock clock) {
    return new DefaultIssueInvoiceUseCase(invoices, clock);
  }
}
