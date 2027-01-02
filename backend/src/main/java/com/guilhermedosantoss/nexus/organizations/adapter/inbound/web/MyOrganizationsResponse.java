package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.application.dto.MyOrganization;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * As organizações da pessoa da sessão, na ordem do slug; vazia antes de ela criar uma ou entrar em
 * uma.
 *
 * @param items um item por membership ativa
 */
public record MyOrganizationsResponse(List<Item> items) {

  /** Uma organização da pessoa: identificador, nome, slug, situação e o papel dela ali. */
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
