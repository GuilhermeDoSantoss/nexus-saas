package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Collection;
import java.util.Map;

/**
 * Os nomes de exibição das pessoas de uma organização ({@code GOV-27}), lidos de uma vez para uma
 * página de membros.
 *
 * <p>Contrato: chamar dentro da transação de tenant de {@code tenantId}. Só as identidades que são
 * membros ativos dessa organização têm uma entrada; uma de outra organização, um membro removido ou
 * uma pessoa sem nome não têm. É uma chamada por página, nunca uma por pessoa. Os nomes são só para
 * mostrar e nunca decidem nada.
 */
public interface DisplayNameDirectory {

  /**
   * Os nomes de exibição das {@code identities} que são membros ativos da organização da transação
   * atual e têm um.
   */
  Map<IdentityId, String> namesOf(TenantId tenantId, Collection<IdentityId> identities);
}
