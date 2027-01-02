package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.MemberSummary;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * A lista, só de leitura, dos membros de uma organização ({@code ACC-02}), separada de {@link
 * MembershipRepository} porque entrega páginas para ler, nunca memberships para mudar.
 *
 * <p>É restrita à organização, como o repositório: todo método roda dentro de uma transação de
 * tenant da organização que nomeia, e o Row-Level Security mantém fora de alcance os membros de
 * qualquer outra. As páginas vêm na ordem da identidade, que a chave primária {@code (tenant_id,
 * identity_id)} entrega sem ordenar; uma página começa estritamente depois da identidade recebida,
 * então as páginas nunca se sobrepõem.
 */
public interface MemberDirectory {

  /**
   * Uma página das memberships da organização com a situação pedida, com os fatos que a visão
   * administrativa mostra.
   *
   * @param tenantId a organização; a transação tem de estar ligada a ela
   * @param status quais memberships
   * @param after só as identidades depois desta; vazio na primeira página
   * @param size o máximo de linhas a devolver, ao menos 1
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}
   */
  List<MemberSummary> members(
      TenantId tenantId, MembershipStatus status, Optional<IdentityId> after, int size);

  /**
   * Uma página das identidades com membership ativa na organização: o único fato que a visão de
   * colaboração pode mostrar.
   *
   * @param tenantId a organização; a transação tem de estar ligada a ela
   * @param after só as identidades depois desta; vazio na primeira página
   * @param size o máximo de linhas a devolver, ao menos 1
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}
   */
  List<IdentityId> activeMembers(TenantId tenantId, Optional<IdentityId> after, int size);

  /**
   * Quantas identidades têm membership ativa na organização, contadas pelo banco: o tamanho da
   * lista que {@link #activeMembers} percorre, sem ler as páginas dela ({@code WEB-05}).
   *
   * @param tenantId a organização; a transação tem de estar ligada a ela
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException se
   *     não há uma transação de tenant ativa para {@code tenantId}
   */
  long countActiveMembers(TenantId tenantId);
}
