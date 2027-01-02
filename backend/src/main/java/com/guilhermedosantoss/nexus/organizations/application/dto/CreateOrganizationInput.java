package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.util.Objects;

/**
 * Pedido para criar uma organização, como a borda HTTP o recebeu.
 *
 * <p>Quem cria é a identidade da sessão, resolvida por {@code access}; a chave, o nome e o slug são
 * texto bruto, validado e normalizado pelo caso de uso com os objetos de valor do domínio.
 */
public record CreateOrganizationInput(
    AuthenticatedIdentity creator, String idempotencyKey, String name, String slug) {

  public CreateOrganizationInput {
    Objects.requireNonNull(creator, "creator");
  }

  // Só quem cria: o nome e o slug são dados do cliente e ficam fora dos logs, a mesma regra de
  // Organization#toString; a chave de idempotência bruta também não é impressa.
  @Override
  public String toString() {
    return "CreateOrganizationInput[creator=" + creator + "]";
  }
}
