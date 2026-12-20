package com.guilhermedosantoss.architecturefixture.violating.catalog.adapter.config;

import com.guilhermedosantoss.architecturefixture.violating.bootstrap.CompositionRoot;

/** Violation: a module depending on the composition root. */
public record CompositionRootDependentConfiguration(CompositionRoot compositionRoot) {}
