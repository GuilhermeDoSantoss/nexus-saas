package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Revoga os convites pendentes que um membro emitiu e não pode mais conceder, na transação que
 * tirou a autoridade dele ({@code GOV-33}, alternativa A, aprovada em 2026-12-23).
 *
 * <p><b>Por que aqui, e não na aceitação.</b> A aceitação já recusa um convite cujo emissor não tem
 * a autoridade (ADR-017), mas essa recusa é desfeita com todo o resto, então o convite voltaria a
 * valer no dia em que o emissor recuperasse o papel. Revogar no momento da perda torna a decisão
 * permanente: {@code REVOKED} é final, e um papel recuperado precisa de um novo convite.
 *
 * <p><b>Quem chama, e quando.</b> As duas operações que podem tirar autoridade, mudar o papel de um
 * membro e remover um membro ({@code ACC-02}), depois de gravar a nova membership e dentro da mesma
 * transação de tenant. O lock delas nas linhas de membership (quem age, o emissor e todo OWNER
 * ativo) ainda vale, e toda outra operação sobre convites (criação, revogação, aceitação) pega
 * antes as mesmas linhas de OWNER, então nenhuma se intercala: a ordem é memberships, depois
 * convites, a aprovada.
 *
 * <p><b>O que muda.</b> Só convites pendentes deste emissor nesta organização, ainda válidos, cujo
 * papel está fora do que ele pode conceder agora ({@link InvitationAuthority}, a mesma regra da
 * criação). Uma promoção que mantém todo papel concedível não toca nem lê nada. Convites vencidos
 * mantêm o significado deles; aceitos e revogados são histórico.
 *
 * <p><b>Auditoria.</b> Um evento {@code invitation.revoked_on_authority_loss} por convite de fato
 * revogado, atribuído a quem mudou a membership, gravados num comando só; o identificador de
 * correlação da requisição os liga ao evento da membership. Nada é gravado quando nada mudou. Uma
 * falha em qualquer ponto desfaz também a mudança da membership.
 */
public final class IssuedInvitationRevocation {

  private final InvitationAuthority authority;
  private final InvitationRepository invitations;
  private final RecordAuditEventsUseCase audit;
  private final Clock clock;

  public IssuedInvitationRevocation(
      PermissionGuard guard,
      InvitationRepository invitations,
      RecordAuditEventsUseCase audit,
      Clock clock) {
    this.authority = new InvitationAuthority(guard);
    this.invitations = Objects.requireNonNull(invitations, "invitations");
    this.audit = Objects.requireNonNull(audit, "audit");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /**
   * Depois de uma mudança de papel: revoga o que o membro não pode mais conceder. Quando o papel
   * novo concede tudo o que o anterior concedia (uma promoção, ou uma mudança entre papéis que não
   * concedem nada), nada pode ter deixado de ser concedível, então nada é lido nem gravado.
   *
   * @param previousRole o papel que o membro tinha antes da mudança
   * @return os convites revogados, em ordem crescente
   */
  List<UUID> afterRoleChange(
      TenantContext context, Membership issuer, MembershipRole previousRole) {
    Objects.requireNonNull(previousRole, "previousRole");
    if (authority.grantableBy(issuer).containsAll(authority.grantableByRole(previousRole))) {
      return List.of();
    }
    return afterAuthorityChange(context, issuer);
  }

  /**
   * Revoga o que {@code issuer}, como está agora, não pode mais conceder. É usado diretamente
   * depois de uma remoção, em que nada continua concedível.
   *
   * @param context o contexto da transação: a identidade dele é quem mudou a membership
   * @param issuer a membership como acabou de ser gravada (papel novo, ou revogada)
   * @return os convites revogados, em ordem crescente
   */
  List<UUID> afterAuthorityChange(TenantContext context, Membership issuer) {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(issuer, "issuer");
    Set<MembershipRole> grantable = authority.grantableBy(issuer);
    if (grantable.equals(EnumSet.allOf(MembershipRole.class))) {
      return List.of();
    }
    List<UUID> revoked =
        invitations.revokePendingIssuedBy(
            context.tenantId(), issuer.identityId(), grantable, clock.instant());
    if (revoked.isEmpty()) {
      return revoked;
    }
    audit.execute(
        new AuditRecords(
            context,
            AuditAction.INVITATION_REVOKED_ON_AUTHORITY_LOSS,
            revoked.stream().map(UUID::toString).toList()));
    return revoked;
  }
}
