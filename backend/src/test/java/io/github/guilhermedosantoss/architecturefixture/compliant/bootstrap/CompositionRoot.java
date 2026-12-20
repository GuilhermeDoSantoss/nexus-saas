package io.github.guilhermedosantoss.architecturefixture.compliant.bootstrap;

import io.github.guilhermedosantoss.architecturefixture.compliant.catalog.application.usecase.PublishProductUseCase;

/** The composition root may reference what modules publish. */
public record CompositionRoot(PublishProductUseCase publishProduct) {}
