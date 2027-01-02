package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * Uma organização como os membros a leem ({@code ORG-03}): a mesma projeção da lista, mais a versão
 * que uma mudança tem de nomear (concorrência otimista).
 *
 * @param id o identificador da organização
 * @param name o nome de exibição
 * @param slug o endereço único e imutável
 * @param status a situação da organização (sempre ativa quando lida por um acesso resolvido)
 * @param version a versão gravada, que a próxima mudança apresenta
 * @param role o papel de quem chama na organização, como resolvido para esta requisição
 */
public record OrganizationDetails(
    TenantId id,
    String name,
    String slug,
    OrganizationStatus status,
    long version,
    TenantRole role) {

  /** Recusa um resultado incompleto. */
  public OrganizationDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(role, "role");
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
  }
}
