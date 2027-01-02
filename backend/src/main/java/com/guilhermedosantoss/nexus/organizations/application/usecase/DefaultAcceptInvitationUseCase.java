package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.AcceptedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.LockedMemberships;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationStatusLock;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvalidInvitationEmailException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationAlreadyMemberException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationInviterNotAuthorizedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationRecipientUnverifiedException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantJoining;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Aceita um convite como o destinatário verificado dele ({@code ACC-04}, FR-ACC-05, FR-ACC-06).
 *
 * <p><b>Antes de qualquer acesso ao banco.</b> A pessoa que entrou tem de ter um endereço que o
 * provedor de identidade verificou ({@code GOV-30}); sem isso, {@code 403
 * invitation.recipient_unverified}, seja qual for o token. Um valor que não tem o formato de um
 * token é respondido como um token desconhecido.
 *
 * <p><b>A entrada na organização.</b> {@link TenantJoining} encontra o único convite que tem o
 * SHA-256 do token e abre uma transação na organização dele; sem token, não há organização. Dentro
 * dela, nesta ordem:
 *
 * <ol>
 *   <li>O convite é lido para se saber o destinatário e quem convidou. Um destinatário diferente do
 *       endereço verificado de quem entrou é {@code 404 invitation.not_found}, a mesma resposta de
 *       um token desconhecido: ter o link de outra pessoa não revela nada.
 *   <li>Os locks, na ordem global aprovada: as memberships de quem convidou e de quem aceita (com
 *       os OWNERs ativos da organização, pelo comando da administração de membros de {@code
 *       ACC-02}, na ordem da identidade), depois o convite ({@code FOR UPDATE}), depois a situação
 *       da organização ({@code FOR SHARE}). Uma aceitação, revogação, novo convite, mudança de
 *       papel ou suspensão simultânea terminou antes, e é vista, ou espera por esta.
 *   <li>Sobre as linhas travadas: o convite tem de estar pendente e dentro da validade pelo relógio
 *       da aplicação; a organização, ativa; quem convidou ainda tem de ser um membro ativo cujo
 *       papel pode conceder o papel do convite (a recusa é o padrão: um convite leva a autoridade
 *       de quem convidou); e quem aceita não pode já ser um membro ativo.
 *   <li>A membership é criada com o papel do convite, ou uma revogada volta com ele (uma linha por
 *       pessoa e organização, modelo relacional, ponto 3); o convite passa a ACCEPTED com quem
 *       aceitou; {@code invitation.accepted} é auditado. Tudo na mesma transação: qualquer falha, a
 *       da auditoria incluída, não deixa nada.
 * </ol>
 *
 * <p>O papel é sempre o do convite. Depois da confirmação, a organização é alcançada como qualquer
 * outra, pelo resolvedor de acesso e pela membership recém-gravada.
 */
public final class DefaultAcceptInvitationUseCase implements AcceptInvitationUseCase {

  private final TenantJoining joining;
  private final MembershipRepository memberships;
  private final InvitationRepository invitations;
  private final OrganizationStatusLock organizations;
  private final InvitationAuthority authority;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;

  public DefaultAcceptInvitationUseCase(
      TenantJoining joining,
      MembershipRepository memberships,
      InvitationRepository invitations,
      OrganizationStatusLock organizations,
      PermissionGuard guard,
      RecordAuditEventUseCase audit,
      Clock clock) {
    this.joining = Objects.requireNonNull(joining, "joining");
    this.memberships = Objects.requireNonNull(memberships, "memberships");
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
    this.authority = new InvitationAuthority(guard);
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public AcceptedInvitation execute(AcceptInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    InvitationEmail recipient =
        command
            .email()
            .verifiedAddress()
            .flatMap(DefaultAcceptInvitationUseCase::asInvitationEmail)
            .orElseThrow(InvitationRecipientUnverifiedException::new);
    InvitationToken token =
        InvitationToken.parse(command.token()).orElseThrow(InvitationNotFoundException::new);
    return joining
        .inInvitedTenant(
            command.acceptor(),
            token.hash(),
            (context, invitationId) -> accept(context, invitationId, recipient))
        .orElseThrow(InvitationNotFoundException::new);
  }

  private AcceptedInvitation accept(TenantContext context, UUID invitationId, InvitationEmail to) {
    TenantId tenant = context.tenantId();
    IdentityId acceptor = context.identityId();
    Invitation seen =
        invitations.find(tenant, invitationId).orElseThrow(InvitationNotFoundException::new);
    if (!seen.email().equals(to)) {
      throw new InvitationNotFoundException();
    }

    LockedMemberships rows = memberships.lockForAdministration(tenant, seen.invitedBy(), acceptor);
    Invitation invitation =
        invitations.lock(tenant, invitationId).orElseThrow(InvitationNotFoundException::new);
    invitation.requireAcceptableAt(clock.instant());
    OrganizationStatus status =
        organizations.lockStatus(tenant).orElseThrow(TenantNotFoundException::new);
    if (status != OrganizationStatus.ACTIVE) {
      throw new TenantSuspendedException();
    }
    requireInviterMayStillGrant(rows, invitation);

    Optional<Membership> existing = rows.target();
    if (existing.isPresent()) {
      Membership membership = existing.get();
      if (membership.grantsAccess()) {
        throw new InvitationAlreadyMemberException();
      }
      membership.rejoin(invitation.role());
      memberships.update(membership);
    } else {
      memberships.add(Membership.grant(tenant, acceptor, invitation.role()));
    }
    invitations.markAccepted(tenant, invitationId, acceptor);
    audit.execute(
        new AuditRecord(context, AuditAction.INVITATION_ACCEPTED, invitationId.toString()));
    return new AcceptedInvitation(tenant, invitation.role());
  }

  /**
   * Quem convidou ainda tem de ser um membro ativo cujo papel pode conceder o papel do convite,
   * lido na linha travada ({@link InvitationAuthority}). Remover ou rebaixar quem convidou pela
   * administração de membros já revogou um convite assim ({@code GOV-33}), e ele falha antes, por
   * não estar pendente; esta conferência fica como defesa contra uma mudança que não tenha passado
   * por aqueles casos de uso.
   */
  private void requireInviterMayStillGrant(LockedMemberships rows, Invitation invitation) {
    Membership inviter = rows.actor().orElseThrow(InvitationInviterNotAuthorizedException::new);
    if (!authority.mayGrant(inviter, invitation.role())) {
      throw new InvitationInviterNotAuthorizedException();
    }
  }

  private static Optional<InvitationEmail> asInvitationEmail(String address) {
    try {
      return Optional.of(InvitationEmail.of(address));
    } catch (InvalidInvitationEmailException unusable) {
      return Optional.empty();
    }
  }
}
