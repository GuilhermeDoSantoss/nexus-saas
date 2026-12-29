package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds one {@link AuditEvent} per resource, which validates each exactly as a single record is
 * validated, and hands them to the trail as one batch.
 */
public final class DefaultRecordAuditEventsUseCase implements RecordAuditEventsUseCase {

  private final AuditTrail trail;

  public DefaultRecordAuditEventsUseCase(AuditTrail trail) {
    this.trail = Objects.requireNonNull(trail, "trail");
  }

  @Override
  public void execute(AuditRecords records) {
    Objects.requireNonNull(records, "records");
    List<AuditEvent> events =
        records.resourceIds().stream()
            .map(resourceId ->
                new AuditEvent(
                    records.context().tenantId(),
                    UUID.randomUUID(),
                    Optional.of(records.context().identityId()),
                    records.action().code(),
                    records.resourceType(),
                    resourceId,
                    null,
                    null))
            .toList();
    if (!events.isEmpty()) {
      trail.appendAll(events);
    }
  }
}
