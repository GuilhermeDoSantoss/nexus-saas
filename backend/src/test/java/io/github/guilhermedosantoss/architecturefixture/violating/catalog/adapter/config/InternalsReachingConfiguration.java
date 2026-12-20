package io.github.guilhermedosantoss.architecturefixture.violating.catalog.adapter.config;

import io.github.guilhermedosantoss.architecturefixture.violating.billing.domain.FrameworkCoupledInvoice;

/** Violation: one module using the domain of another module. */
public record InternalsReachingConfiguration(FrameworkCoupledInvoice invoice) {}
