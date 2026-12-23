package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of invitations as read at {@code asOf}: the status a reader sees is the effective one at
 * that instant, so a pending invitation past its validity is shown as expired even before any
 * operation records it.
 *
 * @param invitations the invitations of the page, newest first
 * @param asOf the instant of the application clock used to compute the effective status
 * @param continueAfter where the next page starts, if there is one
 */
public record InvitationPage(
    List<Invitation> invitations, Instant asOf, Optional<InvitationCursor> continueAfter) {

  public InvitationPage {
    invitations = List.copyOf(Objects.requireNonNull(invitations, "invitations"));
    Objects.requireNonNull(asOf, "asOf");
    Objects.requireNonNull(continueAfter, "continueAfter");
  }

  /** The status of {@code invitation} a reader should see. */
  public InvitationStatus statusOf(Invitation invitation) {
    return invitation.effectiveStatus(asOf);
  }
}
