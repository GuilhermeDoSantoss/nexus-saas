package com.guilhermedosantoss.architecturefixture.violating.catalog.application.dto;

import com.guilhermedosantoss.architecturefixture.violating.catalog.application.usecase.CyclicProductUseCase;

/** Deliberate violation: a transport record that points back at the use case consuming it. */
public record CyclicProductInput(String name, CyclicProductUseCase origin) {}
