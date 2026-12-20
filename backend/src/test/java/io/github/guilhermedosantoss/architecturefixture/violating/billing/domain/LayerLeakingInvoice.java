package io.github.guilhermedosantoss.architecturefixture.violating.billing.domain;

import io.github.guilhermedosantoss.architecturefixture.violating.billing.adapter.outbound.persistence.InvoiceRow;

/** Violation: a domain type depending on a persistence adapter type. */
public record LayerLeakingInvoice(InvoiceRow row) {}
