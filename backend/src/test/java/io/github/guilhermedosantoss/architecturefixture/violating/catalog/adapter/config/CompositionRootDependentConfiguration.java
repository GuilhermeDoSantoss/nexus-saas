package io.github.guilhermedosantoss.architecturefixture.violating.catalog.adapter.config;

import io.github.guilhermedosantoss.architecturefixture.violating.bootstrap.CompositionRoot;

/** Violation: a module depending on the composition root. */
public record CompositionRootDependentConfiguration(CompositionRoot compositionRoot) {}
