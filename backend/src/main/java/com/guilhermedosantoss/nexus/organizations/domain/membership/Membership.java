package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * A raiz do aggregate de uma membership: a identidade X pertence à organização Y com o papel Z
 * ({@code ORG-06}).
 *
 * <p><b>A identidade do aggregate.</b> O par ({@link TenantId}, {@link IdentityId}), exatamente a
 * chave primária da tabela (Blueprint). Não há um identificador próprio da membership: uma chave
 * substituta permitiria duas linhas da mesma pessoa na mesma organização, a menos que uma segunda
 * constraint proibisse, e toda referência a uma membership (convites, participantes de projeto,
 * auditoria) pode usar o par. A igualdade segue o par.
 *
 * <p><b>Invariantes.</b>
 *
 * <ul>
 *   <li>Exatamente uma organização e uma identidade, as duas obrigatórias; a identidade existe
 *       (chave estrangeira), e a organização é a da transação que grava a linha (Row-Level
 *       Security), então uma membership nunca pode apontar de uma organização para outra.
 *   <li>Uma membership nova está {@link MembershipStatus#ACTIVE}.
 *   <li>{@link #revoke()} leva uma membership ativa a revogada; revogar duas vezes é um conflito. A
 *       única volta aprovada é aceitar um novo convite ({@code ACC-04}), que chama {@link
 *       #rejoin(MembershipRole)} na mesma linha; este tipo não oferece outra.
 *   <li>Só uma membership ativa {@linkplain #grantsAccess() dá acesso}; o papel de uma revogada é
 *       histórico, e não autoridade.
 *   <li>{@link #changeRole(MembershipRole)} só vale para uma membership ativa: o papel de uma
 *       revogada é histórico e nunca muda.
 * </ul>
 *
 * <p><b>O que não está aqui, de propósito.</b> Quem pode revogar ou mudar um membro é a matriz de
 * permissões ({@code ACC-01}); que a organização mantenha um OWNER é {@link OwnerContinuity}, que
 * precisa das outras linhas de OWNER da organização, lidas sob lock ({@code ACC-02}); os convites
 * são {@code ACC-03}. A data da revogação é guardada pelo banco.
 */
public final class Membership {

  private final TenantId tenantId;
  private final IdentityId identityId;
  private MembershipRole role;
  private MembershipStatus status;

  private Membership(
      TenantId tenantId, IdentityId identityId, MembershipRole role, MembershipStatus status) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.identityId = Objects.requireNonNull(identityId, "identityId");
    this.role = Objects.requireNonNull(role, "role");
    this.status = Objects.requireNonNull(status, "status");
  }

  /** Uma membership nova e ativa de {@code identityId} em {@code tenantId} com {@code role}. */
  public static Membership grant(TenantId tenantId, IdentityId identityId, MembershipRole role) {
    return new Membership(tenantId, identityId, role, MembershipStatus.ACTIVE);
  }

  /**
   * Uma membership lida do banco, exatamente como gravada. Só os adaptadores de persistência o
   * chamam.
   */
  public static Membership restore(
      TenantId tenantId, IdentityId identityId, MembershipRole role, MembershipStatus status) {
    return new Membership(tenantId, identityId, role, status);
  }

  /**
   * Termina a membership: daqui em diante ela não concede nada na organização dela.
   *
   * @throws MembershipAlreadyRevokedException se já estava revogada
   */
  public void revoke() {
    if (status == MembershipStatus.REVOKED) {
      throw new MembershipAlreadyRevokedException();
    }
    status = MembershipStatus.REVOKED;
  }

  /**
   * Dá ao membro outro papel nesta organização.
   *
   * @return {@code false} quando o membro já tem {@code newRole}: nada muda, então não há o que
   *     gravar nem auditar
   * @throws MembershipAlreadyRevokedException se a membership está revogada
   * @throws NullPointerException se {@code newRole} é nulo
   */
  public boolean changeRole(MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (status == MembershipStatus.REVOKED) {
      throw new MembershipAlreadyRevokedException();
    }
    if (role == newRole) {
      return false;
    }
    role = newRole;
    return true;
  }

  /**
   * Traz de volta uma membership revogada com {@code role}: a volta de um antigo membro pela
   * aceitação de um novo convite ({@code ACC-04}; modelo relacional, ponto 3: uma linha por pessoa
   * e organização, reativada, nunca duplicada). O trigger {@code memberships_stamp_revocation}
   * limpa o fim da membership anterior.
   *
   * @throws IllegalStateException se a membership está ativa: um membro ativo não entra de novo na
   *     organização, e quem chama tem de recusar antes
   */
  public void rejoin(MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (status != MembershipStatus.REVOKED) {
      throw new IllegalStateException("Only a revoked membership can be rejoined");
    }
    role = newRole;
    status = MembershipStatus.ACTIVE;
  }

  /** {@code true} só para um OWNER ativo: o que {@link OwnerContinuity} conta. */
  public boolean isActiveOwner() {
    return status == MembershipStatus.ACTIVE && role == MembershipRole.OWNER;
  }

  /** {@code true} só para uma membership ativa: uma revogada não concede nada. */
  public boolean grantsAccess() {
    return status == MembershipStatus.ACTIVE;
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public IdentityId identityId() {
    return identityId;
  }

  public MembershipRole role() {
    return role;
  }

  public MembershipStatus status() {
    return status;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Membership that
        && tenantId.equals(that.tenantId)
        && identityId.equals(that.identityId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(tenantId, identityId);
  }

  @Override
  public String toString() {
    return "Membership[tenant="
        + tenantId
        + ", identity="
        + identityId
        + ", role="
        + role
        + ", status="
        + status
        + "]";
  }
}
