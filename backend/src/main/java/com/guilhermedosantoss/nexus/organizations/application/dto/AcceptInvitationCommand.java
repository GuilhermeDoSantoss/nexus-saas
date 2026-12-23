package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import java.util.Objects;

/**
 * Accept the invitation behind {@code token} ({@code ACC-04}).
 *
 * <p>Everything but the token comes from the server: the person from the session, the e-mail from
 * the ID token the identity provider signed. Organization, role, identity and validity are read
 * from the invitation itself; the client cannot name any of them. {@link #toString()} never prints
 * the token.
 *
 * @param acceptor the signed-in person
 * @param email the address the identity provider asserts for that person
 * @param token the token as presented; may be malformed
 */
public record AcceptInvitationCommand(
    AuthenticatedIdentity acceptor, ProviderEmail email, String token) {

  public AcceptInvitationCommand {
    Objects.requireNonNull(acceptor, "acceptor");
    Objects.requireNonNull(email, "email");
    Objects.requireNonNull(token, "token");
  }

  @Override
  public String toString() {
    return "AcceptInvitationCommand[acceptor=" + acceptor.identityId() + ", token=<redacted>]";
  }
}
