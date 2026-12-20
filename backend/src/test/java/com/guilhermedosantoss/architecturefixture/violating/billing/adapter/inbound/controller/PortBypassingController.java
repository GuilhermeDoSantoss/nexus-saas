package com.guilhermedosantoss.architecturefixture.violating.billing.adapter.inbound.controller;

import com.guilhermedosantoss.architecturefixture.violating.billing.application.port.InvoiceRepository;

/** Violation: an inbound adapter calling an outbound port instead of a use case. */
public final class PortBypassingController {

  private final InvoiceRepository invoices;

  public PortBypassingController(InvoiceRepository invoices) {
    this.invoices = invoices;
  }

  public int count() {
    return invoices.countInvoices();
  }
}
