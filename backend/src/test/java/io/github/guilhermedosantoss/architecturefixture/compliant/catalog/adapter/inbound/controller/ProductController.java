package io.github.guilhermedosantoss.architecturefixture.compliant.catalog.adapter.inbound.controller;

import io.github.guilhermedosantoss.architecturefixture.compliant.catalog.application.usecase.PublishProductUseCase;

/** Inbound adapter delegating to a use case. */
public final class ProductController {

  private final PublishProductUseCase publishProduct;

  public ProductController(PublishProductUseCase publishProduct) {
    this.publishProduct = publishProduct;
  }

  public void publish(String productName) {
    publishProduct.execute(productName);
  }
}
