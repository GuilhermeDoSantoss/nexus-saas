package io.github.guilhermedosantoss.architecturefixture.violating.billing.application.usecase;

import io.github.guilhermedosantoss.architecturefixture.violating.catalog.application.usecase.CatalogEntryPoint;

/** Half of a deliberate cycle between the two fixture modules. */
public record BillingEntryPoint(CatalogEntryPoint catalog) {}
