package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;

/**
 * Uma organização como o navegador a vê depois de criá-la: identificador, nome normalizado e slug.
 * O mesmo corpo responde à primeira requisição e a toda repetição dela.
 */
public record OrganizationResponse(String id, String name, String slug) {

  static OrganizationResponse of(CreatedOrganization created) {
    return new OrganizationResponse(created.id().toString(), created.name(), created.slug());
  }
}
