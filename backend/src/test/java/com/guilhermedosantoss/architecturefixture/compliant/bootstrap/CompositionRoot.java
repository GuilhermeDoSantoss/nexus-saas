package com.guilhermedosantoss.architecturefixture.compliant.bootstrap;

import com.guilhermedosantoss.architecturefixture.compliant.catalog.application.usecase.PublishProductUseCase;

/** The composition root may reference what modules publish. */
public record CompositionRoot(PublishProductUseCase publishProduct) {}
