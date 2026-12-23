package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationPageRequest;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.dto.ListInvitationsQuery;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.usecase.AcceptInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.CreateInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ListInvitationsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RevokeInvitationUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Validates, converts and delegates the invitation endpoints ({@code ACC-03}); decides nothing.
 *
 * <p>An invitation identifier that is not a canonical UUID answers {@code 404
 * invitation.not_found}, the same as an identifier of another organization: the path reveals
 * nothing either way.
 */
@RestController
class InvitationController implements InvitationAPI {

  private final CreateInvitationUseCase create;
  private final ListInvitationsUseCase list;
  private final RevokeInvitationUseCase revoke;
  private final AcceptInvitationUseCase accept;

  InvitationController(
      CreateInvitationUseCase create,
      ListInvitationsUseCase list,
      RevokeInvitationUseCase revoke,
      AcceptInvitationUseCase accept) {
    this.create = Objects.requireNonNull(create, "create");
    this.list = Objects.requireNonNull(list, "list");
    this.revoke = Objects.requireNonNull(revoke, "revoke");
    this.accept = Objects.requireNonNull(accept, "accept");
  }

  @Override
  public AcceptedInvitationResponse accept(
      AuthenticatedIdentity acceptor, ProviderEmail email, AcceptInvitationRequest request) {
    return AcceptedInvitationResponse.of(
        accept.execute(new AcceptInvitationCommand(acceptor, email, request.token())));
  }

  @Override
  public ResponseEntity<CreatedInvitationResponse> create(
      TenantAccess access, CreateInvitationRequest request) {
    IssuedInvitation issued =
        create.execute(
            new CreateInvitationCommand(
                access, InvitationEmail.of(request.email()), MembershipRole.parse(request.role())));
    URI location =
        URI.create(
            INVITATIONS_PATH.replace("{tenantId}", access.context().tenantId().toString())
                + "/"
                + issued.invitation().id());
    // The body holds a secret shown once: no cache, shared or private, may keep it.
    return ResponseEntity.created(location)
        .cacheControl(CacheControl.noStore())
        .body(CreatedInvitationResponse.of(issued));
  }

  @Override
  public InvitationPageResponse list(TenantAccess access, int limit, String cursor) {
    Optional<InvitationCursor> after =
        cursor == null ? Optional.empty() : Optional.of(InvitationCursorCodec.decode(cursor));
    return InvitationPageResponse.of(
        list.execute(new ListInvitationsQuery(access, new InvitationPageRequest(after, limit))));
  }

  @Override
  public void revoke(TenantAccess access, String invitationId) {
    revoke.execute(new RevokeInvitationCommand(access, parse(invitationId)));
  }

  private static UUID parse(String text) {
    try {
      UUID id = UUID.fromString(text);
      if (id.toString().equals(text)) {
        return id;
      }
    } catch (IllegalArgumentException notUuid) {
      // Same answer as an invitation that does not exist.
    }
    throw new InvitationNotFoundException();
  }
}
