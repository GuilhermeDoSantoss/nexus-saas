package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationCursor;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.Invitation;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationEmail;
import com.guilhermedosantoss.nexus.organizations.domain.invitation.InvitationStatus;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Um repositório de convites para testes unitários da administração de membros: registra cada
 * pedido de revogação ({@code GOV-33}) e responde com os identificadores que lhe mandaram devolver.
 * Toda outra operação está fora do que esses testes exercitam e falha às claras se for alcançada.
 */
final class RecordingInvitationRepository implements InvitationRepository {

  /**
   * Uma chamada a {@link #revokePendingIssuedBy}: de quem são os convites e o que continua podendo
   * ser concedido.
   */
  record Revocation(TenantId tenant, IdentityId issuer, Set<MembershipRole> stillGrantable) {}

  private final List<Revocation> revocations = new ArrayList<>();
  private List<UUID> answer = List.of();

  List<Revocation> revocations() {
    return revocations;
  }

  void answerWith(List<UUID> revoked) {
    this.answer = List.copyOf(revoked);
  }

  @Override
  public List<UUID> revokePendingIssuedBy(
      TenantId tenantId, IdentityId issuer, Set<MembershipRole> stillGrantable, Instant now) {
    revocations.add(
        new Revocation(
            tenantId,
            issuer,
            stillGrantable.isEmpty()
                ? EnumSet.noneOf(MembershipRole.class)
                : EnumSet.copyOf(stillGrantable)));
    return answer;
  }

  @Override
  public int expirePending(TenantId tenantId, InvitationEmail email, Instant now) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void add(Invitation invitation, byte[] tokenHash) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Invitation> lock(TenantId tenantId, UUID invitationId) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Optional<Invitation> find(TenantId tenantId, UUID invitationId) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void markAccepted(TenantId tenantId, UUID invitationId, IdentityId acceptor) {
    throw new UnsupportedOperationException();
  }

  @Override
  public void changeStatus(TenantId tenantId, UUID invitationId, InvitationStatus status) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<Invitation> page(TenantId tenantId, Optional<InvitationCursor> after, int limit) {
    throw new UnsupportedOperationException();
  }
}
