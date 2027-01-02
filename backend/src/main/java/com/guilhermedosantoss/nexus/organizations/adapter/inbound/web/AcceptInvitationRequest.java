package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Corpo de uma aceitação: o token do link do convite, e mais nada ({@code ACC-04}). Organização,
 * papel e identidade nunca são aceitos do cliente. O limite de tamanho recusa uma entrada grande
 * demais antes de qualquer cálculo de hash; o {@link #toString()} nunca imprime o token.
 */
public record AcceptInvitationRequest(
    @Schema(example = "exemplo-de-token-de-uso-unico") @NotNull @Size(max = 128) String token) {

  @Override
  public String toString() {
    return "AcceptInvitationRequest[token=<redacted>]";
  }
}
