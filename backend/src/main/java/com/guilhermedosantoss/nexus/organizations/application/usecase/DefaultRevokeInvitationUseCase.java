package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RevokeInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationNotFoundException;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.util.Objects;

/**
 * Revoga um convite pendente ({@code ACC-03}).
 *
 * <p>Um papel que nunca revoga é recusado antes de qualquer acesso ao banco. Depois, numa transação
 * da organização: quem age é travado e validado de novo ({@code ACC-02}); o convite é lido com
 * {@code FOR UPDATE}, então uma revogação ou aceitação simultânea ({@code ACC-04}) espera e então
 * vê um estado final; a matriz decide com o papel do convite como fato (um ADMIN nunca revoga um
 * convite de OWNER, embora possa listá-lo, GOV-29); só um convite pendente e ainda dentro da
 * validade passa a {@code REVOKED}; o evento de auditoria é inserido na mesma transação.
 *
 * <p>Um convite de outra organização não é encontrado: o Row-Level Security o esconde.
 */
public final class DefaultRevokeInvitationUseCase implements RevokeInvitationUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final InvitationRepository invitations;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;
  private final MemberAdministration administration;

  public DefaultRevokeInvitationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      MembershipRepository memberships,
      InvitationRepository invitations,
      RecordAuditEventUseCase audit,
      Clock clock) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.administration = new MemberAdministration(guard, memberships);
  }

  @Override
  public void execute(RevokeInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    administration.requireRoleMayEverAct(access, Permission.INVITATION_REVOKE);
    transactions.run(
        access.context(),
        () -> {
          administration.lock(access, access.context().identityId());
          Invitation invitation =
              invitations
                  .lock(access.context().tenantId(), command.invitationId())
                  .orElseThrow(InvitationNotFoundException::new);
          guard.require(
              access,
              Permission.INVITATION_REVOKE,
              ResourceFacts.invitation(MemberRoles.toTenantRole(invitation.role())));
          invitation.requireRevocableAt(clock.instant());
          invitations.changeStatus(
              access.context().tenantId(), invitation.id(), InvitationStatus.REVOKED);
          audit.execute(
              new AuditRecord(
                  access.context(), AuditAction.INVITATION_REVOKED, invitation.id().toString()));
        });
  }
}
