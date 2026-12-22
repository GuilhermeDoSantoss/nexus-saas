package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * The result of a creation, identical for the first execution and for every replay of it.
 *
 * <p>It is built from the organization identifier and the normalized name and slug of the request,
 * never by reading the organization back: a replay must not open the organization outside the
 * tenant resolver, and the fingerprint already proves the replay asked for the same name and slug.
 *
 * @param id the organization's identifier
 * @param name normalized name
 * @param slug normalized slug
 * @param replayed whether this is the answer to a repeated request (for logs only; the HTTP
 *     response is the same)
 */
public record CreatedOrganization(TenantId id, String name, String slug, boolean replayed) {

  public CreatedOrganization {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(slug, "slug");
  }
}
