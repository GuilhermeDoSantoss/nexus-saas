package io.github.guilhermedosantoss.architecturefixture.violating.catalog.application.usecase;

import io.github.guilhermedosantoss.architecturefixture.violating.catalog.application.dto.CyclicProductInput;

/** Deliberate violation: closes a cycle between two packages of the same module. */
public interface CyclicProductUseCase {

  void publish(CyclicProductInput input);
}
