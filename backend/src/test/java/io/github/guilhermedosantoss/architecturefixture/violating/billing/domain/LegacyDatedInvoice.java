package io.github.guilhermedosantoss.architecturefixture.violating.billing.domain;

import java.util.Date;

/** Violation: a domain type using java.util.Date. */
public record LegacyDatedInvoice(Date issuedAt) {}
