package com.guilhermedosantoss.nexus.audit.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What the audit trail query narrows to (AUD-03, decision D6): an exact action, an exact resource
 * type, an exact resource identifier and a period {@code [from, to)}. Every filter is optional and
 * they combine with AND. Values are compared exactly, never as patterns, so a filter cannot be
 * turned into a scan of free text. The shapes are those the trail itself accepts ({@code
 * AuditEvent}); the HTTP edge refuses anything else before it reaches here.
 *
 * @param action e.g. {@code membership.role_changed}
 * @param resourceType e.g. {@code membership}
 * @param resourceId the identifier of one resource, as recorded
 * @param from the first instant included
 * @param to the first instant excluded; after {@code from} when both are present
 */
public record AuditFilter(
    Optional<String> action,
    Optional<String> resourceType,
    Optional<String> resourceId,
    Optional<Instant> from,
    Optional<Instant> to) {

  public AuditFilter {
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(resourceType, "resourceType");
    Objects.requireNonNull(resourceId, "resourceId");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    if (from.isPresent() && to.isPresent() && !to.get().isAfter(from.get())) {
      throw new IllegalArgumentException("The end of the period must come after its start");
    }
  }

  /** No filter: the whole trail of the organization. */
  public static AuditFilter none() {
    return new AuditFilter(
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
  }
}
