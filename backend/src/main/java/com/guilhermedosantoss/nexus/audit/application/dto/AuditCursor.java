package com.guilhermedosantoss.nexus.audit.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The position after the last event shown (API-02): its time and identifier. The trail is read
 * newest first with ties broken by identifier, so this pair is unique and stable even when several
 * events share one instant.
 */
public record AuditCursor(Instant occurredAt, UUID id) {

  public AuditCursor {
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(id, "id");
  }
}
