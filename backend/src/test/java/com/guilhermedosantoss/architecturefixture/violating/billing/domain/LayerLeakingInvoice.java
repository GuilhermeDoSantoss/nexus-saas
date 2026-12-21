package com.guilhermedosantoss.architecturefixture.violating.billing.domain;

import com.guilhermedosantoss.architecturefixture.violating.billing.adapter.outbound.persistence.InvoiceRow;

/** Violation: a domain type depending on a persistence adapter type. */
public record LayerLeakingInvoice(InvoiceRow row) {}
