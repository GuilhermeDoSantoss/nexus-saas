package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;

/**
 * One organization as a member reads it: identifier, name, slug, status and the caller's role. The
 * version is not in the body: it travels as the {@code ETag} header.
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
