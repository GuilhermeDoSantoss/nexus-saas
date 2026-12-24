package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.util.Objects;

/**
 * Asks for the collaboration view of the organization the access was resolved for.
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param page which page
 */
public record ListCollaboratorsQuery(TenantAccess access, PageRequest<IdentityId> page) {

  /** Rejects an incomplete query. */
  public ListCollaboratorsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
