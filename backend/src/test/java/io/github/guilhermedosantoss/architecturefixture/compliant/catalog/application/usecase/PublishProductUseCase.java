package io.github.guilhermedosantoss.architecturefixture.compliant.catalog.application.usecase;

/** Inbound port of the second fixture module. */
public interface PublishProductUseCase {

  void execute(String productName);
}
