package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Creates a project in the organization the access was resolved for (PRJ-01).
 *
 * @param access the caller's resolved access; the organization and the creator are its own, never
 *     parameters a client can set
 * @param name the requested name, as received; validated and normalized by the domain
 * @param description the requested description, as received, or {@code null} for none
 */
public record CreateProjectCommand(TenantAccess access, String name, String description) {

  /** Rejects an incomplete command. */
  public CreateProjectCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(name, "name");
  }
}
