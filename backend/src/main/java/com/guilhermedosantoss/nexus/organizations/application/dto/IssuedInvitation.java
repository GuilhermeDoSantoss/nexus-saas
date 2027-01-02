package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import java.util.Objects;

/**
 * Um convite recém-criado e o token dele, o único objeto que leva o token depois da criação. Existe
 * para virar a resposta da criação e é então descartado; nunca é gravado, registrado em log ou
 * guardado em cache, e o {@link #toString()} nunca imprime o token.
 *
 * @param invitation o convite gravado
 * @param token o segredo a entregar ao destinatário, mostrado uma vez
 */
public record IssuedInvitation(Invitation invitation, String token) {

  public IssuedInvitation {
    Objects.requireNonNull(invitation, "invitation");
    Objects.requireNonNull(token, "token");
  }

  @Override
  public String toString() {
    return "IssuedInvitation[id=" + invitation.id() + ", token=<redacted>]";
  }
}
