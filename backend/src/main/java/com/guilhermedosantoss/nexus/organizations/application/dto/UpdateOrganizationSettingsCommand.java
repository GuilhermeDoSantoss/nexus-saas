package com.guilhermedosantoss.nexus.organizations.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import java.util.Objects;

/**
 * Changes the settings of the organization the access was resolved for: its display name, the only
 * setting ({@code ORG-03}, FR-ORG-06).
 *
 * @param access the caller's resolved access; the organization is its tenant, never a parameter
 * @param name the requested name, as received; validated and normalized by the domain
 * @param condition the precondition sent with the change, evaluated by the use case after its
 *     normal checks; the change applies only if the current version is one it accepts
 */
public record UpdateOrganizationSettingsCommand(
    TenantAccess access, String name, VersionCondition condition) {

  /** Rejects an incomplete command. */
  public UpdateOrganizationSettingsCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(condition, "condition");
  }
}
