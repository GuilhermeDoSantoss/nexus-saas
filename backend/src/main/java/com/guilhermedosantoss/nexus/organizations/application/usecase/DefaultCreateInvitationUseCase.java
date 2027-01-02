package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.CreateInvitationCommand;
import com.guilhermedosantoss.nexus.organizations.application.dto.IssuedInvitation;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationToken;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Convida uma pessoa para uma organização com um papel ({@code ACC-03}).
 *
 * <p>A ordem, e o motivo dela:
 *
 * <ol>
 *   <li>A matriz decide com o papel do convite como fato, antes de qualquer acesso ao banco: um
 *       ADMIN nunca convida um OWNER; MANAGER, MEMBER e VIEWER nunca convidam.
 *   <li>O token é gerado, e o hash dele calculado, fora da transação (nenhum trabalho de CPU sob
 *       locks).
 *   <li>Numa transação da organização: a membership de quem convida é travada e lida de novo pelo
 *       comando da administração de membros ({@code ACC-02}), então quem foi rebaixado ou removido
 *       depois da resolução é recusado; um convite pendente e vencido para o mesmo endereço é
 *       marcado {@code EXPIRED}, o que libera o índice de um pendente por endereço; o convite é
 *       inserido (o índice recusa um segundo pendente, também sob concorrência); o evento de
 *       auditoria é inserido. Qualquer falha desfaz tudo.
 * </ol>
 *
 * <p>A ordem de locks, comum a toda operação de convites: memberships, depois convites. Nada aqui
 * cria uma membership: só a aceitação ({@code ACC-04}) cria.
 */
public final class DefaultCreateInvitationUseCase implements CreateInvitationUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final InvitationRepository invitations;
  private final RecordAuditEventUseCase audit;
  private final Clock clock;
  private final MemberAdministration administration;

  public DefaultCreateInvitationUseCase(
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
  public IssuedInvitation execute(CreateInvitationCommand command) {
    Objects.requireNonNull(command, "command");
    TenantAccess access = command.access();
    guard.require(
        access,
        Permission.INVITATION_CREATE,
        ResourceFacts.invitation(MemberRoles.toTenantRole(command.role())));
    InvitationToken token = InvitationToken.generate();
    byte[] tokenHash = token.hash();
    Invitation invitation =
        transactions.execute(
            access.context(),
            () -> {
              administration.lock(access, access.context().identityId());
              Instant now = clock.instant();
              invitations.expirePending(access.context().tenantId(), command.email(), now);
              Invitation issued =
                  Invitation.issue(
                      access.context().tenantId(),
                      command.email(),
                      command.role(),
                      access.context().identityId(),
                      now);
              invitations.add(issued, tokenHash);
              audit.execute(
                  new AuditRecord(
                      access.context(), AuditAction.INVITATION_CREATED, issued.id().toString()));
              return issued;
            });
    return new IssuedInvitation(invitation, token.value());
  }
}
