package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.membership.Membership;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Trava uma membership contra mudança até o fim da transação atual ({@code PRJ-01}). É separada de
 * {@link MembershipRepository} porque só a conferência de papel dentro da transação precisa dela.
 */
public interface MembershipLock {
  /**
   * Trava a membership contra mudanças até o fim da transação atual e a lê. É um lock
   * compartilhado: outros locks compartilhados passam; uma mudança de papel ou uma revogação (a
   * administração de membros, que trava para atualização) espera por esta transação, e esta espera
   * por uma mudança já em andamento e então lê o resultado confirmado dela.
   *
   * <p>Tem de rodar dentro da transação de tenant de escrita de {@code tenantId}. A espera é
   * limitada como a da administração de membros; passado o limite, a chamada falha com um erro
   * passageiro.
   *
   * @return a membership como travada, seja qual for a situação dela, ou vazio se não há nenhuma
   */
  Optional<Membership> lockAgainstChange(TenantId tenantId, IdentityId identityId);

  /**
   * Trava várias memberships contra mudanças, como {@link #lockAgainstChange}, num comando só e na
   * ordem da identidade ({@code PRJ-05}).
   *
   * @return as memberships encontradas, seja qual for a situação delas; uma identidade sem
   *     membership fica de fora
   */
  List<Membership> lockAllAgainstChange(TenantId tenantId, Set<IdentityId> identityIds);
}
