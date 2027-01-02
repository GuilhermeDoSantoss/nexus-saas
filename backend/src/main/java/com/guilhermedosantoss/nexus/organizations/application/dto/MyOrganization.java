package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * Uma organização da lista da pessoa ({@code ORG-03}, UC-ORG-02): o que a lista e o seletor de
 * organizações mostram, e nada mais.
 *
 * <p>A situação é devolvida, e não filtrada: uma organização suspensa continua na lista para a
 * pessoa entender por que não pode abri-la ({@code GOV-15}). O papel é só o da pessoa naquela
 * organização; sozinho, não autoriza nada, porque toda requisição à organização é resolvida de novo
 * pelo servidor.
 *
 * @param id o identificador da organização, usado em toda rota restrita a ela
 * @param name o nome de exibição
 * @param slug o endereço único e imutável
 * @param status ativa ou suspensa
 * @param role o papel da pessoa ali
 */
public record MyOrganization(
    TenantId id, String name, String slug, OrganizationStatus status, TenantRole role) {

  /** Recusa uma linha incompleta. */
  public MyOrganization {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(role, "role");
  }
}
