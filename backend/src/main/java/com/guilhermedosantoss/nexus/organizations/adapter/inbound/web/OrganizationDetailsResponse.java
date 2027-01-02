package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;

/**
 * Uma organização como um membro a lê: identificador, nome, slug, situação e o papel de quem chama.
 * A versão não está no corpo: viaja no cabeçalho {@code ETag}.
 */
public record OrganizationDetailsResponse(
    String id, String name, String slug, String status, String role) {

  static OrganizationDetailsResponse of(OrganizationDetails organization) {
    return new OrganizationDetailsResponse(
        organization.id().toString(),
        organization.name(),
        organization.slug(),
        organization.status().name(),
        organization.role().name());
  }
}
