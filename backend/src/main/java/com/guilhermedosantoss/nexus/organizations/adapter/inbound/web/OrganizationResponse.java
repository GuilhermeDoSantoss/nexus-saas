package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.CreatedOrganization;

/**
 * An organization as the browser sees it after creating it: identifier, normalized name and slug.
 * The same body answers the first request and every replay of it.
 */
public record OrganizationResponse(String id, String name, String slug) {

  static OrganizationResponse of(CreatedOrganization created) {
    return new OrganizationResponse(created.id().toString(), created.name(), created.slug());
  }
}
