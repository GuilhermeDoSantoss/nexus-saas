package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;
import java.util.Set;

/**
 * A regra de que uma organização nunca fica sem um OWNER ativo ({@code ACC-02}, invariante I1 da
 * matriz de controle de acesso, {@code GOV-25} C).
 *
 * <p><b>O que decide.</b> Se uma mudança em um membro deixaria a organização sem OWNER ativo:
 * remover um OWNER ativo, ou dar a ele outro papel, é recusado quando ele é o único. Promoções,
 * mudanças entre os outros papéis e mudanças numa membership revogada nunca diminuem os OWNERs e
 * sempre passam.
 *
 * <p><b>Por que só é correta sob um lock.</b> A resposta vale tanto quanto o conjunto de OWNERs que
 * recebe. Contados por duas transações simultâneas sem coordenação, dois OWNERs poderiam ver um ao
 * outro e sair os dois. Quem chama tem, portanto, de montá-la com as linhas de OWNER ativo que
 * travou na mesma transação ({@code MembershipRepository#lockForAdministration}) e manter o lock
 * até confirmar: toda outra mudança que poderia tirar um desses OWNERs então espera e lê o
 * resultado confirmado quando retoma. Montada com qualquer outra leitura, não prova nada.
 *
 * <p>Domínio puro: sem banco, sem relógio, sem framework.
 */
public final class OwnerContinuity {

  private final Set<IdentityId> activeOwners;

  private OwnerContinuity(Set<IdentityId> activeOwners) {
    this.activeOwners = Set.copyOf(Objects.requireNonNull(activeOwners, "activeOwners"));
  }

  /**
   * A regra sobre os OWNERs ativos de uma organização, como travados pela transação de quem chama.
   *
   * @param activeOwners as identidades com uma membership ativa de OWNER, lidas sob lock
   */
  public static OwnerContinuity of(Set<IdentityId> activeOwners) {
    return new OwnerContinuity(activeOwners);
  }

  /**
   * Recusa uma mudança de papel que não deixaria nenhum OWNER ativo.
   *
   * @param member o membro cujo papel muda, como travado
   * @param newRole o papel que ele receberia
   * @throws LastOwnerException se {@code member} é o único OWNER ativo e {@code newRole} não é
   *     OWNER
   */
  public void requireAnOwnerAfterRoleChange(Membership member, MembershipRole newRole) {
    Objects.requireNonNull(newRole, "newRole");
    if (newRole != MembershipRole.OWNER) {
      requireAnotherOwner(member);
    }
  }

  /**
   * Recusa uma remoção que não deixaria nenhum OWNER ativo.
   *
   * @param member o membro a remover, como travado
   * @throws LastOwnerException se {@code member} é o único OWNER ativo
   */
  public void requireAnOwnerAfterRemoval(Membership member) {
    requireAnotherOwner(member);
  }

  private void requireAnotherOwner(Membership member) {
    Objects.requireNonNull(member, "member");
    if (!member.isActiveOwner()) {
      return;
    }
    // O membro é um OWNER ativo: algum OWNER ativo além dele tem de restar. Contar os outros, e não
    // o tamanho do conjunto, mantém a resposta certa mesmo que quem chama passe um conjunto sem o
    // membro.
    boolean anotherOwner =
        activeOwners.stream().anyMatch(owner -> !owner.equals(member.identityId()));
    if (!anotherOwner) {
      throw new LastOwnerException();
    }
  }
}
