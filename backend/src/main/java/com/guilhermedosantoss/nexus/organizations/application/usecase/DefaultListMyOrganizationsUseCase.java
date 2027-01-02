package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationsOfPrincipalLookup;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import java.util.List;
import java.util.Objects;

/**
 * O {@link ListMyOrganizationsUseCase} padrão: uma chamada à consulta restrita com o emissor e o
 * subject que a entrada validou. Não há transação de tenant, porque nenhuma organização foi
 * escolhida ainda; não há matriz de permissões, porque não se age sobre nenhuma organização: a
 * própria consulta só devolve as memberships deste principal.
 */
public final class DefaultListMyOrganizationsUseCase implements ListMyOrganizationsUseCase {

  private final OrganizationsOfPrincipalLookup lookup;

  public DefaultListMyOrganizationsUseCase(OrganizationsOfPrincipalLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  @Override
  public List<MyOrganization> execute(AuthenticatedIdentity person) {
    Objects.requireNonNull(person, "person");
    return List.copyOf(lookup.organizationsOf(person.issuer(), person.subject()));
  }
}
