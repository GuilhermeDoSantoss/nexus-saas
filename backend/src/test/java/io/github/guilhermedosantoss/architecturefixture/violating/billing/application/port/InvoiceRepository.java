package io.github.guilhermedosantoss.architecturefixture.violating.billing.application.port;

/** Outbound port that a controller reaches directly on purpose. */
public interface InvoiceRepository {

  int countInvoices();
}
