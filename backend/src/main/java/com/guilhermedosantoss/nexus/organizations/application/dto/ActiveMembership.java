package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * Uma membership ativa de um principal numa organização, lida antes de existir um contexto de
 * tenant.
 *
 * <p>Só memberships ativas são representadas: uma revogada ou inexistente não tem valor nenhum. A
 * situação da organização é devolvida, e não filtrada, porque uma organização suspensa é respondida
 * de modo diferente da falta de membership ({@code GOV-15}); decidir isso é trabalho de quem chama.
 *
 * @param identityId a identidade da plataforma a que o principal leva, lida no mesmo comando
 * @param tenantId a organização
 * @param role o papel da identidade nessa organização
 * @param organizationSuspended se a organização está suspensa
 */
public record ActiveMembership(
    IdentityId identityId, TenantId tenantId, TenantRole role, boolean organizationSuspended) {

  /**
   * Recusa uma membership incompleta.
   *
   * @throws NullPointerException se algum componente de referência for nulo
   */
  public ActiveMembership {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(role, "role");
  }
}
