package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.time.Instant;
import java.util.Objects;

/**
 * One member assigned to a project, as the participant list shows it (PRJ-05): who, and since when.
 * Names and roles belong to {@code organizations}; a client joins them from the member list.
 *
 * @param identityId the assigned member
 * @param assignedAt when the assignment was recorded, at the database's time
 */
public record ProjectMember(IdentityId identityId, Instant assignedAt) {

  public ProjectMember {
    Objects.requireNonNull(identityId, "identityId");
    Objects.requireNonNull(assignedAt, "assignedAt");
  }
}
