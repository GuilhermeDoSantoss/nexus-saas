package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The organizations of the person of the session, in slug order; empty before the person creates or
 * joins one.
 *
 * @param items one entry per active membership
 */
public record MyOrganizationsResponse(List<Item> items) {

  /** One organization: identifier, name, slug, status and the person's role there. */
  /** One organization of the person, with the person's role in it. */
  @Schema(name = "MyOrganization")
  public record Item(String id, String name, String slug, String status, String role) {}

  static MyOrganizationsResponse of(List<MyOrganization> organizations) {
    return new MyOrganizationsResponse(
        organizations.stream()
            .map(organization ->
                new Item(
                    organization.id().toString(),
                    organization.name(),
                    organization.slug(),
                    organization.status().name(),
                    organization.role().name()))
            .toList());
  }
}
