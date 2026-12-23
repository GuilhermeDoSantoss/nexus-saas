package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Changes the settings of the organization the access was resolved for: its display name, the only
 * setting ({@code ORG-03}, FR-ORG-06).
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param name the requested name, as received; validated and normalized by the domain
 * @param expectedVersion the version the caller read, from the {@code If-Match} precondition
 */
public record UpdateOrganizationSettingsCommand(
    TenantAccess access, String name, long expectedVersion) {

  /** Rejects an incomplete command. */
  public UpdateOrganizationSettingsCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(name, "name");
  }
}
