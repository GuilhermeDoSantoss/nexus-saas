package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Uma página de convites como lida em {@code asOf}: a situação que se vê é a efetiva naquele
 * instante, então um convite pendente depois da validade aparece como vencido mesmo antes de alguma
 * operação registrar isso.
 *
 * @param invitations os convites da página, do mais recente ao mais antigo
 * @param asOf o instante do relógio da aplicação usado para calcular a situação efetiva
 * @param continueAfter onde a próxima página começa, se houver
 */
public record InvitationPage(
    List<Invitation> invitations, Instant asOf, Optional<InvitationCursor> continueAfter) {

  public InvitationPage {
    invitations = List.copyOf(Objects.requireNonNull(invitations, "invitations"));
    Objects.requireNonNull(asOf, "asOf");
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** A situação de {@code invitation} que quem lê deve ver. */
  public InvitationStatus statusOf(Invitation invitation) {
    return invitation.effectiveStatus(asOf);
  }
}
