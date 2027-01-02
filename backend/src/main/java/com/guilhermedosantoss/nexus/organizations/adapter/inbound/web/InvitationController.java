package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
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
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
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
 * Valida, converte e delega os endpoints de convites ({@code ACC-03}); não decide nada.
 *
 * <p>Um identificador de convite que não é um UUID canônico responde {@code 404
 * invitation.not_found}, igual a um de outra organização: nos dois casos, o caminho não revela
 * nada.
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
    // O corpo tem um segredo mostrado uma vez: nenhum cache, compartilhado ou privado, pode
    // guardá-lo.
    return ResponseEntity.created(location)
        .cacheControl(CacheControl.noStore())
        .body(CreatedInvitationResponse.of(issued));
  }

  @Override
  public InvitationPageResponse list(TenantAccess access, int limit, String cursor) {
    Optional<InvitationCursor> after =
        cursor == null ? Optional.empty() : Optional.of(InvitationCursorCodec.decode(cursor));
    return InvitationPageResponse.of(
        list.execute(new ListInvitationsQuery(access, new PageRequest<>(after, limit))));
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
      // A mesma resposta de um convite que não existe.
    }
    throw new InvitationNotFoundException();
  }
}
