package io.github.guilhermedosantoss.architecturefixture.compliant.billing.application.port;

import io.github.guilhermedosantoss.architecturefixture.compliant.billing.domain.Invoice;

/** Outbound port implemented by the persistence adapter. */
public interface InvoiceRepository {

  void save(Invoice invoice);
}
