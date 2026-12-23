package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import java.util.Objects;

/**
 * A just created invitation and its token, the only object that ever carries the token after
 * creation. It exists to be turned into the creation response and is then dropped; it is never
 * stored, logged or cached, and {@link #toString()} never prints the token.
 *
 * @param invitation the stored invitation
 * @param token the secret to give the recipient, shown once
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
