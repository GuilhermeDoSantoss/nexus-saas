package io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.usecase;

import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.dto.IssueInvoiceInput;
import io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.port.InvoiceRepository;
import io.github.guilhermedosantoss.architecturefixture.compliant.billing.domain.Invoice;
import java.time.Clock;

/** Use case depending only on its own domain and outbound port. */
public final class DefaultIssueInvoiceUseCase implements IssueInvoiceUseCase {

  private final InvoiceRepository invoices;
  private final Clock clock;

  public DefaultIssueInvoiceUseCase(InvoiceRepository invoices, Clock clock) {
    this.invoices = invoices;
    this.clock = clock;
  }

  @Override
  public void execute(IssueInvoiceInput input) {
    invoices.save(new Invoice(input.number(), clock.instant()));
  }
}
